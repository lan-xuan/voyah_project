"""读取 ECM 团队、目录、文件及单文件下载流。"""

import logging
import re
from collections.abc import Iterator
from contextlib import ExitStack, contextmanager
from contextvars import ContextVar
from dataclasses import dataclass, field
from itertools import count
from secrets import randbelow

import httpx

from .config import EcmConfig, parse_ecm_url
from .http import AtlassianClient, ReaderError, object_list, object_value, resource_id

_ECM_TRANSPORT = ContextVar("ecm_transport", default=False)
_ENTERPRISE_ROOT_ID = 1
_FOLDER_PAGE_SIZE = 100
_FILE_PAGE_SIZE = 99


def _transport_log_allowed(_record: logging.LogRecord) -> bool:
    return not _ECM_TRANSPORT.get()


@contextmanager
def _private_transport_logs():
    state = _ECM_TRANSPORT.set(True)
    try:
        yield
    finally:
        _ECM_TRANSPORT.reset(state)


@dataclass(frozen=True, slots=True)
class EcmTeam:
    team_id: str
    name: str | None
    folder_id: int


@dataclass(slots=True)
class EcmFolder:
    folder_id: int
    name: str | None
    parent_folder_id: int | None
    children: list["EcmFolder"] = field(default_factory=list)


@dataclass(frozen=True, slots=True)
class EcmFile:
    file_id: str
    name: str | None
    parent_folder_id: int


class EcmClient(AtlassianClient):
    def __init__(self, config: EcmConfig):
        super().__init__(config.connection)
        self._config = config
        self._download_origins = {self._origin(url) for url in config.download_origins}
        self._download_origins.add(self.origin)

        # ECM 通过查询参数传令牌。仅屏蔽当前 ECM 请求的底层传输日志。
        for name in ("httpx", "httpcore", "httpcore.connection", "httpcore.connection_pool",
                     "httpcore.http11", "httpcore.http2", "httpcore.proxy", "httpcore.socks"):
            logging.getLogger(name).addFilter(_transport_log_allowed)

    def _json_object(self, operation: str, method: str, path: str, **kwargs) -> dict:
        with _private_transport_logs(), self._response(operation, method, self.link(path), **kwargs) as response:
            if response.is_redirect:
                raise ReaderError(f"{operation}：上游返回重定向", code="upstream_redirect")
            # WebCore 等旧接口可能把 JSON 放在文本响应中。
            try:
                response.read()
                return object_value(response.json(), operation)
            except (ValueError, UnicodeError):
                raise ReaderError(f"{operation}：上游响应不是有效的 JSON") from None

    def login(self) -> str:
        operation = "ECM 集成登录"
        payload = self._json_object(
            operation, "POST", "/api/services/Org/UserLoginIntegrationByUserLoginName",
            json={"LoginName": self._config.login_name, "IPAddress": self._config.ip_address,
                  "IntegrationKey": self._config.integration_key},
        )
        token = _field(payload, "data")
        if not _success(_field(payload, "result")) or not isinstance(token, str) or not token.strip():
            raise ReaderError(f"{operation}失败，未取得用户令牌", status=401, code="authentication_failed")
        return token

    def list_teams(self, token: str, page: int, page_size: int) -> tuple[list[EcmTeam], int | None]:
        operation = "读取 ECM 团队列表"
        payload = self._json_object(
            operation, "GET", "/api/services/Team/GetTeamChildren",
            params={"token": token, "sortField": "team_createTime", "sortDesc": "true",
                    "pageNumber": page, "pageSize": page_size},
        )
        _check_result(payload, operation)
        total = _number(payload, "totalCount", operation)
        items = [
            EcmTeam(resource_id(item, "teamId", operation), _name(item, "teamName", operation),
                    _number(item, "folderId", operation, minimum=1))
            for item in _items(_field(payload, "teamList"), operation)
        ]
        if not items and (page - 1) * page_size < total:
            raise ReaderError(f"{operation}：分页未返回团队")
        return items, page + 1 if page * page_size < total else None

    def folder_tree(self, token: str, folder_id: int) -> EcmFolder:
        # 企业内容库使用虚拟根目录，根节点信息由调用方构造。
        root = (EcmFolder(folder_id, "企业内容库", 0) if folder_id == _ENTERPRISE_ROOT_ID
                else self._folder_info(token, folder_id))
        for _ in self._walk_folders(token, root):
            pass
        return root

    def _folder_info(self, token: str, folder_id: int) -> EcmFolder:
        operation = "读取 ECM 目录信息"
        payload = self._json_object(
            operation, "GET", "/api/services/Folder/GetFolderInfoById",
            params={"token": token, "folderId": folder_id},
        )
        if _field(payload, "result") in (801, "801"):
            raise ReaderError(f"{operation}：目录不存在或不可见", status=404, code="resource_not_found")
        _check_result(payload, operation)
        item = object_value(_field(payload, "data"), operation)
        root = EcmFolder(
            _number(item, "FolderId", operation, minimum=1),
            _name(item, "FolderName", operation),
            _parent_folder(item, operation),
        )
        if root.folder_id != folder_id:
            raise ReaderError(f"{operation}：返回的根目录与请求不一致")
        return root

    def _walk_folders(self, token: str, root: EcmFolder) -> Iterator[EcmFolder]:
        operation = "读取 ECM 目录树"
        pending = [root]
        seen = {root.folder_id}
        while pending:
            node = pending.pop()
            for child in self._folder_children(token, node.folder_id):
                if child.folder_id in seen:
                    raise ReaderError(f"{operation}：目录形成循环或分页返回重复节点")
                seen.add(child.folder_id)
                node.children.append(child)
            pending.extend(reversed(node.children))
            yield node

    def _folder_children(self, token: str, folder_id: int) -> Iterator[EcmFolder]:
        operation = "读取 ECM 目录树"
        for page in count(1):
            args_xml = f"<GetListArgs><PageNum>{page}</PageNum><PageSize>{_FOLDER_PAGE_SIZE}</PageSize></GetListArgs>"
            payload = self._json_object(
                operation, "POST", "/WebCore",
                params={"module": "WebClient", "fun": "GetFolderChildren", "token": token},
                data={"noCalcPerm": "true", "isPerson": "false", "argsXml": args_xml, "fid": folder_id},
            )
            _check_result(payload, operation)
            doc_list = object_value(_field(payload, "docListInfo"), operation)
            children = _items(_field(doc_list, "FoldersInfo"), operation)
            for item in children:
                parent = _parent_folder(item, operation)
                if parent is not None and parent != folder_id:
                    raise ReaderError(f"{operation}：返回的子目录与父目录不匹配")
                yield EcmFolder(_number(item, "id", operation, minimum=1),
                                _name(item, "name", operation), folder_id)
            if len(children) < _FOLDER_PAGE_SIZE:
                return

    def list_files(self, token: str, folder_id: int) -> list[EcmFile]:
        root = EcmFolder(folder_id, None, None)
        files: dict[str, EcmFile] = {}
        for folder in self._walk_folders(token, root):
            for item in self._folder_files(token, folder.folder_id):
                files.setdefault(item.file_id, item)
        return list(files.values())

    def _folder_files(self, token: str, folder_id: int) -> Iterator[EcmFile]:
        operation = "读取 ECM 目录下的文件"
        total = 0
        seen = set()
        for page in count(1):
            payload = self._json_object(
                operation, "GET", "/api/services/File/GetChildFilePageListByFolderId",
                params={"token": token, "folderId": folder_id, "pageIndex": page, "pageSize": _FILE_PAGE_SIZE},
            )
            _check_result(payload, operation, field="Result")
            if page == 1:
                total = _number(payload, "TotalCount", operation)
            files = _items(_field(payload, "Files"), operation)
            for item in files:
                file_id = _number(item, "FileId", operation, minimum=1)
                if file_id in seen:
                    raise ReaderError(f"{operation}：分页返回重复文件")
                seen.add(file_id)
                yield EcmFile(str(file_id), _name(item, "FileName", operation),
                              _number(item, "ParentFolderId", operation))
            if len(seen) >= total:
                return
            if not files:
                raise ReaderError(f"{operation}：分页未返回新的文件")

    @contextmanager
    def open_download(self, token: str, file_id: int) -> Iterator[httpx.Response]:
        operation = "获取 ECM 文件下载信息"
        payload = self._json_object(
            operation, "GET", "/downLoad/DownLoadCheck",
            params={"token": token, "fileIds": str(file_id), "r": str(randbelow(2000))},
        )
        _check_result(payload, operation, field="nResult")
        region_hash = _field(payload, "RegionHash")
        if not isinstance(region_hash, str) or not region_hash.strip():
            raise ReaderError(f"{operation}：响应缺少下载凭证")
        url = self._download_url(payload)

        operation = "下载 ECM 文件"
        with ExitStack() as resources:
            with _private_transport_logs():
                response = resources.enter_context(self._response(
                    operation, "GET", url, accept="*/*", headers={"Accept-Encoding": "identity"},
                    params={"regionHash": region_hash, "fileIds": str(file_id), "token": token,
                            "r": str(randbelow(2000))},
                ))
            if response.is_redirect:
                raise ReaderError(f"{operation}：上游返回重定向", code="upstream_redirect")
            if response.status_code != 200:
                raise ReaderError(f"{operation}：上游未返回完整文件")
            if "nResult" in response.headers:
                _check_result({"nResult": response.headers["nResult"]}, operation, field="nResult")
            content_type = response.headers.get("Content-Type", "").partition(";")[0].strip().lower()
            if not response.headers.get("Content-Disposition") and (
                content_type in {"text/html", "application/xhtml+xml", "application/json", "text/json"}
                or content_type.endswith("+json")
            ):
                raise ReaderError(f"{operation}：上游未返回附件")
            yield response

    def _download_url(self, payload: dict) -> str:
        region_url = _field(payload, "RegionUrl")
        if region_url is None or region_url == "":
            return self.link("/downLoad/index")
        try:
            region = parse_ecm_url(region_url, allow_http=self._config.allow_http)
            if self._origin(region) not in self._download_origins:
                raise ValueError
        except (ValueError, httpx.InvalidURL):
            raise ReaderError("ECM 分区域下载地址无效或未列入配置", code="ecm_download_origin") from None
        return str(region).rstrip("/") + "/downLoad/index"


def _success(code: object) -> bool:
    return (type(code) is int and code == 0) or code == "0"


def _field(item: dict, key: str):
    return item.get(key, item.get(key[0].swapcase() + key[1:]))


def _check_result(payload: dict, operation: str, *, field: str = "result") -> None:
    code = _field(payload, field)
    if _field(payload, "errorCode") in (4, "4", "ErrorCode4"):
        raise ReaderError(f"{operation}：用户令牌无效", status=401, code="authentication_failed")
    if not _success(code):
        is_numeric = type(code) is int or isinstance(code, str) and re.fullmatch(r"-?[0-9]{1,10}", code)
        detail = f"（ECM 状态码 {code}）" if is_numeric else ""
        raise ReaderError(f"{operation}失败{detail}")


def _number(item: dict, field: str, operation: str, *, minimum: int = 0) -> int:
    value = _field(item, field)
    if isinstance(value, str) and re.fullmatch(r"-?[0-9]{1,19}", value):
        value = int(value)
    if type(value) is not int or not minimum <= value <= 2**63 - 1:
        raise ReaderError(f"{operation}：响应字段 {field} 无效")
    return value


def _name(item: dict, field: str, operation: str) -> str | None:
    value = _field(item, field)
    if value is not None and not isinstance(value, str):
        raise ReaderError(f"{operation}：响应字段 {field} 无效")
    return value


def _items(value: object, operation: str) -> list[dict]:
    return [] if value is None else object_list(value, operation)


def _parent_folder(item: dict, operation: str) -> int | None:
    if _field(item, "ParentFolderId") is None:
        return None
    return _number(item, "ParentFolderId", operation, minimum=-(2**31))


def download_chunks(response: httpx.Response) -> Iterator[bytes]:
    chunks = response.iter_bytes(chunk_size=65536)
    try:
        while True:
            with _private_transport_logs():
                chunk = next(chunks, None)
            if chunk is None:
                return
            yield chunk
    except (httpx.HTTPError, OSError):
        raise RuntimeError("下载 ECM 文件时，上游传输中断") from None
