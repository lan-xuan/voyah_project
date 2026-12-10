"""按各平台配置账号的权限提供只读 HTTP 接口。"""
import logging
from collections.abc import Callable, Iterator
from contextlib import ExitStack
from dataclasses import dataclass
from pathlib import Path as ConfigPath
from time import monotonic
from typing import Annotated

from anyio import CancelScope
from fastapi import APIRouter, Depends, FastAPI, Path, Query, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, StreamingResponse
from fastapi.routing import APIRoute
from pydantic import BaseModel, Field
from starlette.types import Receive, Scope, Send

from .config import connection_from_config, ecm_from_config, load_config, story_type_ids_from_env
from .confluence import ConfluenceClient, ExportFormat, Page, PageLink, Space
from .download_links import download_source, file_id_from_ecm_link, parse_detail_url, parse_download_url
from .ecm import EcmClient, EcmFile, EcmFolder, EcmTeam, download_chunks
from .http import ReaderError, attachment_headers
from .jira import JiraClient, Project, Story, StorySummary

log = logging.getLogger(__name__)
PAGE_ID_PATTERN = r"^[0-9]+$"
Start = Annotated[int, Query(ge=0, le=2147483647, description="分页起点，从 0 开始")]
Limit = Annotated[int, Query(ge=1, le=100, description="每页条数")]
EcmPage = Annotated[int, Query(ge=1, le=2147483647, description="页码，从 1 开始")]
EcmFolderId = Annotated[int, Path(ge=1, le=2147483647, description="ECM 文件夹 ID")]
EcmFileId = Annotated[int, Path(ge=1, le=9223372036854775807, description="ECM 文件 ID")]
Config = tuple[ConfigPath, dict]


class ReaderRoute(APIRoute):
    """为独立服务和宿主路由统一处理错误、日志和缓存策略。"""

    def get_route_handler(self):
        handler = super().get_route_handler()

        async def handle(request: Request):
            started = monotonic()
            error_code = "-"
            try:
                response = await handler(request)
            except RequestValidationError:
                error_code = "invalid_parameter"
                message = ("请检查下载链接和导出格式" if "文件下载" in self.tags
                           else "资源标识、详情链接或分页参数格式不正确")
                response = JSONResponse({"code": error_code, "message": message}, status_code=422)
            except ReaderError as exc:
                error_code = exc.code or "upstream_error"
                status = exc.status or 502
                message = str(exc)
                if status == 401:
                    status = 502
                    error_code = "upstream_authentication_failed"
                    if "ECM" in self.tags or getattr(request.state, "download_source", None) == "ecm":
                        message += "，请检查 ECM 集成登录密钥、登录名和 IP 地址"
                    else:
                        message += "；请检查服务端配置中的账号密码及上游是否允许 REST Basic 认证"
                response = JSONResponse({"code": error_code, "message": message}, status_code=status)
            response.headers["Cache-Control"] = "no-store"
            source = getattr(request.state, "download_source", None)
            log.info("只读接口 路径=%s 状态=%s 原因=%s 耗时=%.0f毫秒%s",
                     self.path, response.status_code, error_code, (monotonic() - started) * 1000,
                     f" 平台={source}" if source else "")
            return response

        return handle


def _download_config() -> Config:
    try:
        return load_config()
    except ReaderError as exc:
        raise ReaderError(str(exc), status=503, code="configuration_error") from None


def _new_client(client_type: type[JiraClient] | type[ConfluenceClient], source: str, config: Config | None = None):
    try:
        path, settings = config if config is not None else load_config()
        return client_type(connection_from_config(source, path, settings))
    except ReaderError as exc:
        raise ReaderError(str(exc), status=503, code="configuration_error") from None


def jira_client():
    with _new_client(JiraClient, "jira") as client:
        client.require_user()
        yield client


def confluence_client():
    with _new_client(ConfluenceClient, "confluence") as client:
        client.require_user()
        yield client


def _new_ecm_client(config: Config | None = None) -> EcmClient:
    try:
        path, settings = config if config is not None else load_config()
        return EcmClient(ecm_from_config(path, settings))
    except ReaderError as exc:
        raise ReaderError(str(exc), status=503, code="configuration_error") from None


def ecm_client():
    with _new_ecm_client() as client:
        yield client


def configured_story_types() -> tuple[str, ...] | None:
    try:
        return story_type_ids_from_env()
    except ReaderError as exc:
        raise ReaderError(str(exc), status=503, code="configuration_error") from None


@dataclass(frozen=True, slots=True)
class ProjectList:
    items: list[Project]


@dataclass(frozen=True, slots=True)
class StoryList:
    items: list[StorySummary]
    next_start: int | None


@dataclass(frozen=True, slots=True)
class SpaceList:
    items: list[Space]


@dataclass(frozen=True, slots=True)
class TreeLevel:
    space_key: str
    parent_id: str | None
    items: list[PageLink]
    next_start: int | None


@dataclass(frozen=True, slots=True)
class EcmTeamList:
    items: list[EcmTeam]
    next_page: int | None


@dataclass(frozen=True, slots=True)
class EcmFileList:
    items: list[EcmFile]


class FileDownloadRequest(BaseModel):
    url: str = Field(min_length=1, max_length=8192, description="Confluence 页面或 ECM 单文件链接")
    format: ExportFormat | None = Field(None, description="Confluence 导出格式，默认 Word")


class FileDownloadResponse(StreamingResponse):
    def __init__(
        self, chunks: Iterator[bytes], headers: dict[str, str], media_type: str, close: Callable[[], None],
    ):
        super().__init__(chunks, headers=headers, media_type=media_type)
        self._close = close

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        try:
            await super().__call__(scope, receive, send)
        finally:
            # 下载流与上游连接一起结束，客户端断开时也要执行清理。
            with CancelScope(shield=True):
                await run_in_threadpool(self._close)


Jira = Annotated[JiraClient, Depends(jira_client)]
Confluence = Annotated[ConfluenceClient, Depends(confluence_client)]
Ecm = Annotated[EcmClient, Depends(ecm_client)]
router = APIRouter(prefix="/api/v1", route_class=ReaderRoute)


@router.get("/jira/projects", tags=["Jira"], summary="查询可见项目")
def jira_projects(client: Jira) -> ProjectList:
    return ProjectList(client.list_projects())


@router.get("/jira/projects/{project_key}/stories", tags=["Jira"], summary="查询项目的故事")
def jira_stories(
    project_key: Annotated[str, Path(max_length=128, pattern=r"^[A-Za-z][A-Za-z0-9_]*$")],
    client: Jira, start: Start = 0, limit: Limit = 50,
) -> StoryList:
    key = client.get_project_key(project_key)
    items, next_start = client.search_stories(key, configured_story_types(), start=start, limit=limit)
    return StoryList(items, next_start)


@router.get("/jira/stories/by-url", tags=["Jira"], summary="按 Jira URL 查询问题详情（含故事、任务和功能问题）")
def jira_story_by_url(
    url: Annotated[str, Query(min_length=1, max_length=8192, description="Jira 单个问题的完整链接")],
    client: Jira,
) -> Story:
    target = parse_detail_url(url, client.base_url)
    return client.get_story(client.issue_id_from_link(target))


@router.get("/jira/stories/{issue_id_or_key}", tags=["Jira"], summary="按内部 ID 或 Key 查询问题详情（含故事、任务和功能问题）")
def jira_story(
    issue_id_or_key: Annotated[str, Path(max_length=128, pattern=r"^(?:[0-9]+|[A-Za-z][A-Za-z0-9_]*-[0-9]+)$")],
    client: Jira,
) -> Story:
    return client.get_story(issue_id_or_key)


@router.get("/confluence/spaces", tags=["Confluence"], summary="查询可见空间")
def confluence_spaces(client: Confluence) -> SpaceList:
    return SpaceList(client.list_spaces())


@router.get("/confluence/spaces/{space_key}/tree", tags=["Confluence"], summary="查询页面树的指定层")
def confluence_tree(
    space_key: Annotated[str, Path(max_length=255, pattern=r"^[A-Za-z0-9_~][A-Za-z0-9_.~@-]*$")],
    client: Confluence,
    parent_id: Annotated[str | None, Query(max_length=32, pattern=PAGE_ID_PATTERN)] = None,
    start: Start = 0, limit: Limit = 50,
) -> TreeLevel:
    items, next_start = client.list_page_level(space_key, parent_id, start=start, limit=limit)
    return TreeLevel(space_key, parent_id, items, next_start)


@router.get("/confluence/pages/by-url", tags=["Confluence"], summary="按 Confluence URL 查询页面详情")
def confluence_page_by_url(
    url: Annotated[str, Query(min_length=1, max_length=8192, description="Confluence 单个页面的完整链接")],
    client: Confluence,
) -> Page:
    target = parse_detail_url(url, client.base_url)
    return client.get_page(client.page_id_from_link(target), page_only=True)


@router.get("/confluence/pages/{page_id}", tags=["Confluence"], summary="按页面或目录节点 ID 查询页面详情")
def confluence_page(
    page_id: Annotated[str, Path(max_length=32, pattern=PAGE_ID_PATTERN)], client: Confluence,
) -> Page:
    return client.get_page(page_id, page_only=True)


@router.get("/ecm/teams", tags=["ECM"], summary="查询可见团队库")
def ecm_teams(client: Ecm, page: EcmPage = 1, page_size: Limit = 50) -> EcmTeamList:
    items, next_page = client.list_teams(client.login(), page, page_size)
    return EcmTeamList(items, next_page)


@router.get("/ecm/folders/{folder_id}/tree", tags=["ECM"], summary="查询完整目录树")
def ecm_tree(folder_id: EcmFolderId, client: Ecm) -> EcmFolder:
    return client.folder_tree(client.login(), folder_id)


@router.get("/ecm/folders/{folder_id}/files", tags=["ECM"], summary="递归查询目录下的文件")
def ecm_files(folder_id: EcmFolderId, client: Ecm) -> EcmFileList:
    return EcmFileList(client.list_files(client.login(), folder_id))


@router.get(
    "/ecm/files/{file_id}/download", tags=["ECM"], summary="下载单个文件",
    response_class=StreamingResponse,
    responses={200: {"content": {"application/octet-stream": {"schema": {"type": "string", "format": "binary"}}}}},
)
def ecm_file_download(file_id: EcmFileId) -> FileDownloadResponse:
    return _ecm_download(file_id)


def _ecm_download(file_id: int, config: Config | None = None) -> FileDownloadResponse:
    resources = ExitStack()
    try:
        client = resources.enter_context(_new_ecm_client(config))
        upstream = resources.enter_context(client.open_download(client.login(), file_id))
        return FileDownloadResponse(
            download_chunks(upstream), attachment_headers(upstream, f"file-{file_id}"),
            "application/octet-stream", resources.close,
        )
    except BaseException:
        resources.close()
        raise


@router.post(
    "/files/download", tags=["文件下载"], summary="根据链接下载原文件或导出页面",
    response_class=StreamingResponse,
    responses={200: {"content": {
        media: {"schema": {"type": "string", "format": "binary"}}
        for media in ("application/octet-stream", "application/msword", "application/pdf")
    }}},
)
def download_file_by_url(request: Request, body: FileDownloadRequest) -> FileDownloadResponse:
    url = parse_download_url(body.url)
    config = _download_config()
    source = download_source(url, config[1])
    request.state.download_source = source
    if source == "ecm":
        if body.format is not None:
            raise ReaderError("ECM 下载请求请省略 format 字段", status=422, code="invalid_parameter")
        return _ecm_download(file_id_from_ecm_link(url), config)

    resources = ExitStack()
    try:
        client = resources.enter_context(_new_client(ConfluenceClient, "confluence", config))
        client.require_user()
        page_id = client.page_id_from_link(url)
        chunks, headers, media_type = resources.enter_context(client.open_page_export(page_id, body.format or "word"))
        return FileDownloadResponse(chunks, headers, media_type, resources.close)
    except BaseException:
        resources.close()
        raise


def create_app() -> FastAPI:
    app = FastAPI(title="Jira / Confluence / ECM 只读接口")
    app.include_router(router)
    return app


if __name__ == "__main__":
    import uvicorn

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    uvicorn.run(create_app(), host="127.0.0.1", port=8000, access_log=False)
