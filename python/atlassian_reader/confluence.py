"""Confluence Server / Data Center 的空间、页面树和正文读取。"""

import logging
import re
from collections.abc import Iterable, Iterator
from contextlib import contextmanager
from dataclasses import dataclass, field
from itertools import chain
from typing import Literal
from urllib.parse import quote, unquote, unquote_plus, urljoin

import httpx

from .download_links import parse_download_url, scoped_path
from .http import AtlassianClient, ReaderError, attachment_headers, object_list, object_value, resource_id

log = logging.getLogger(__name__)
ExportFormat = Literal["word", "pdf"]


@dataclass(frozen=True, slots=True)
class Space:
    key: str
    name: str


@dataclass(frozen=True, slots=True)
class PageSummary:
    id: str
    title: str
    ancestor_ids: tuple[str, ...]


@dataclass(frozen=True, slots=True)
class PageLink:
    id: str
    title: str


@dataclass(frozen=True, slots=True)
class Page:
    id: str
    title: str
    storage: str | None
    rendered: str | None


@dataclass(slots=True)
class PageNode:
    page: PageSummary
    children: list["PageNode"] = field(default_factory=list)


def build_page_tree(pages: Iterable[PageSummary]) -> list[PageNode]:
    """按祖先 ID 关联可见页面，保留父页缺失的节点。"""
    nodes = {page.id: PageNode(page) for page in pages}
    roots = []
    for node in nodes.values():
        page = node.page
        if page.ancestor_ids and page.ancestor_ids[-1] not in nodes:
            log.warning("直接父页面不可见或不在列表中 页面ID=%r 父页面ID=%r",
                        page.id, page.ancestor_ids[-1])
        parent = next((nodes[ancestor_id] for ancestor_id in reversed(page.ancestor_ids)
                       if ancestor_id != page.id and ancestor_id in nodes), None)
        if parent is None:
            roots.append(node)
        else:
            parent.children.append(node)
    log.info("Confluence 页面树 页面数=%s 顶层节点数=%s", len(nodes), len(roots))
    return roots


class ConfluenceClient(AtlassianClient):
    def require_user(self) -> None:
        operation = "验证 Confluence 配置账号身份"
        data, _ = self.json(operation, "GET", self.link("/rest/api/user/current"))
        user = object_value(data, operation)
        if user.get("type") in {"anonymous", "unknown"} or not any(
            isinstance(user.get(key), str) and user[key].strip() for key in ("username", "userKey")
        ):
            raise ReaderError("Confluence 未识别到登录用户", status=401, code="authentication_failed")

    def list_page_level(
        self, space_key: str, parent_id: str | None = None, *, start: int = 0, limit: int = 50,
    ) -> tuple[list[PageLink], int | None]:
        """仅读取空间根页或一个已验证父页的直接子页。"""
        operation = "读取 Confluence 页面目录"
        params = {"start": start, "limit": limit}
        if parent_id is None:
            path = f"/rest/api/space/{quote(space_key, safe='')}/content/page"
            params["depth"] = "root"
        else:
            parent_path = f"/rest/api/content/{quote(parent_id, safe='')}"
            parent_data, _ = self.json("验证 Confluence 父页面", "GET", self.link(parent_path),
                                       params={"expand": "space"})
            parent = object_value(parent_data, operation)
            if parent.get("type") != "page" or resource_id(
                object_value(parent.get("space"), operation), "key", operation,
            ).casefold() != space_key.casefold():
                raise ReaderError("指定父页面不属于该空间", status=404, code="resource_not_found")
            path = parent_path + "/child/page"
        data, current = self.json(operation, "GET", self.link(path), params=params)
        page = object_value(data, operation)
        rows = object_list(page.get("results"), operation)
        if page.get("start", start) != start or len(rows) > limit:
            raise ReaderError(f"{operation}：服务端返回了无效的分页信息")
        next_link = object_value(page.get("_links") or {}, operation).get("next")
        next_start = None
        if next_link:
            if not isinstance(next_link, str) or not rows:
                raise ReaderError(f"{operation}：服务端返回了无效分页链接")
            try:
                next_url = httpx.URL(self.link(next_link, current))
                next_start = int(next_url.params.get("start", ""))
                if next_start <= start:
                    raise ValueError
            except (ValueError, ReaderError):
                raise ReaderError(f"{operation}：服务端返回了无效分页起点") from None
        items = [PageLink(resource_id(row, "id", operation), row.get("title") or "") for row in rows]
        log.info("%s 空间=%r 父页面=%r 起点=%s 本页数量=%s 下一页=%r",
                 operation, space_key, parent_id, start, len(items), next_start)
        return items, next_start

    def _iter_pages(self, path: str, operation: str, params: dict, id_field: str) -> Iterator[dict]:
        url = self.link(path)
        visited: set[str] = set()
        seen: set[str] = set()
        while True:
            query = {"start": 0, "limit": 50, **params} if not visited else None
            data, current = self.json(operation, "GET", url, params=query)
            if current in visited:
                raise ReaderError(f"{operation}：服务端返回了重复分页链接")
            visited.add(current)
            page = object_value(data, operation)
            results = object_list(page.get("results"), operation)
            log.info("%s 页码=%s 起点=%r 本页数量=%s",
                     operation, len(visited), page.get("start"), len(results))
            for row in results:
                item_id = resource_id(row, id_field, operation)
                if item_id not in seen:
                    seen.add(item_id)
                    yield row

            next_link = object_value(page.get("_links") or {}, operation).get("next")
            if not next_link:
                return
            if not isinstance(next_link, str):
                raise ReaderError(f"{operation}：服务端返回了无效分页链接")
            try:
                next_url = httpx.URL(self.link(next_link, current))
                url = str(next_url.copy_merge_params(params))
                if url in visited:
                    raise ReaderError("服务端返回了重复分页链接")
            except ReaderError as exc:
                raise ReaderError(f"{operation}：{exc}") from None

    def list_spaces(self) -> list[Space]:
        operation = "读取 Confluence 空间列表"
        spaces = [
            Space(resource_id(row, "key", operation), row.get("name") or "")
            for row in self._iter_pages("/rest/api/space", operation, {}, "key")
        ]
        log.info("%s 数量=%s", operation, len(spaces))
        return spaces

    def iter_pages(self, space_key: str) -> Iterator[PageSummary]:
        operation = "读取 Confluence 空间页面"
        log.info("%s 空间=%r", operation, space_key)
        for row in self._iter_pages(
            "/rest/api/content", operation,
            {"spaceKey": space_key, "type": "page", "expand": "ancestors"}, "id",
        ):
            yield PageSummary(
                resource_id(row, "id", operation), row.get("title") or "",
                tuple(resource_id(ancestor, "id", operation) for ancestor in
                      object_list(row.get("ancestors") or [], operation)),
            )

    def get_page(self, page_id: str, *, page_only: bool = False) -> Page:
        operation = "读取 Confluence 正文"
        data, _ = self.json(operation, "GET", self.link(f"/rest/api/content/{quote(page_id, safe='')}"),
                            params={"expand": "body.storage,body.view"})
        row = object_value(data, operation)
        if page_only and row.get("type") != "page":
            raise ReaderError("指定内容不是页面", status=404, code="resource_not_found")
        body = object_value(row.get("body") or {}, operation)
        storage = object_value(body.get("storage") or {}, operation).get("value")
        rendered = object_value(body.get("view") or {}, operation).get("value")
        page = Page(resource_id(row, "id", operation), row.get("title") or "", storage, rendered)
        log.info("%s 页面ID=%r 有存储正文=%s 有渲染正文=%s",
                 operation, page.id, bool(page.storage), bool(page.rendered))
        return page

    def page_id_from_link(self, url: httpx.URL) -> str:
        base = httpx.URL(self.base_url)
        redirected = False
        for _ in range(5):
            path = scoped_path(url, base) or ""
            if path in {"/pages/viewpage.action", "/viewpage.action"}:
                ids = url.params.get_list("pageId")
                if len(ids) == 1 and re.fullmatch(r"[1-9][0-9]{0,31}", ids[0]):
                    return ids[0]
                break

            display = re.fullmatch(r"/display/([^/]+)/([^/]+)/?", path)
            if display:
                space_key, title = unquote(display[1]), unquote_plus(display[2])
                if space_key and title.strip():
                    return self._page_id_by_title(space_key, title)
                break

            short_link = bool(re.fullmatch(r"/x/[A-Za-z0-9_+-]{1,64}/?", path))
            identifiers = url.params.get_list("urlIdentifier")
            tiny_redirect = (path == "/pages/tinyurl.action" and len(identifiers) == 1
                             and re.fullmatch(r"[A-Za-z0-9_+-]{1,64}", identifiers[0]))
            # 部分版本的短链接先跳到 tinyurl.action，再跳到实际页面。
            if not short_link and not tiny_redirect:
                break
            with self._response("解析 Confluence 页面短链接", "GET", str(url)) as response:
                if not response.is_redirect:
                    raise ReaderError("Confluence 短链接未返回页面位置", code="upstream_redirect")
                url, _ = self._export_redirect(response, base)
                redirected = True

        if redirected:
            raise ReaderError("Confluence 短链接未指向可识别的页面", code="upstream_redirect")
        raise ReaderError("请提供可定位到单个页面的 Confluence 链接", status=422, code="invalid_url")

    def _page_id_by_title(self, space_key: str, title: str) -> str:
        operation = "按标题查找 Confluence 页面"
        data, _ = self.json(
            operation, "GET", self.base_url + "/rest/api/content",
            params={"spaceKey": space_key, "title": title, "type": "page", "status": "current", "limit": 2},
        )
        pages = object_list(object_value(data, operation).get("results"), operation)
        if not pages:
            raise ReaderError("Confluence 页面不存在或当前账号不可见", status=404, code="resource_not_found")
        if len(pages) != 1:
            raise ReaderError("该链接对应多个 Confluence 页面，请使用带页面 ID 的链接",
                              status=422, code="invalid_url")
        page_id = resource_id(pages[0], "id", operation)
        if not re.fullmatch(r"[1-9][0-9]{0,31}", page_id):
            raise ReaderError(f"{operation}：上游返回了无效页面 ID")
        return page_id

    def _export_redirect(self, response: httpx.Response, base: httpx.URL) -> tuple[httpx.URL, str]:
        location = response.headers.get("Location")
        if location:
            try:
                target = parse_download_url(urljoin(str(response.request.url), location))
            except (ValueError, ReaderError):
                pass
            else:
                path = scoped_path(target, base)
                if path is not None:
                    if re.search(r"/(?:login(?:\.[^/]+)?|saml|sso)(?:/|$)", unquote(path), re.IGNORECASE):
                        raise ReaderError("Confluence 请求跳转到登录页", status=401, code="authentication_failed")
                    return target, path
        raise ReaderError("Confluence 返回了无效或跨站点的跳转地址", code="upstream_redirect")

    @contextmanager
    def open_page_export(
        self, page_id: str, export_format: ExportFormat,
    ) -> Iterator[tuple[Iterator[bytes], dict[str, str], str]]:
        operation = "读取待导出的 Confluence 页面信息"
        data, _ = self.json(operation, "GET", self.base_url + f"/rest/api/content/{page_id}",
                            params={"status": "current"})
        page = object_value(data, operation)
        if page.get("type") != "page" or page.get("status") != "current":
            raise ReaderError("Confluence 已发布页面不存在或当前账号不可见",
                              status=404, code="resource_not_found")
        is_pdf = export_format == "pdf"
        extension, media_type = ("pdf", "application/pdf") if is_pdf else ("doc", "application/msword")
        export_path = "/spaces/flyingpdf/pdfpageexport.action" if is_pdf else "/exportword"
        fallback = f"confluence-{page_id}.{extension}"
        title = page.get("title")
        filename = f"{title}.{extension}" if isinstance(title, str) and title.strip() else fallback

        base = httpx.URL(self.base_url)
        url = self.base_url + export_path
        params = {"pageId": page_id}
        headers = {"Accept-Encoding": "identity"}
        if is_pdf:
            headers["X-Atlassian-Token"] = "no-check"
        operation = "导出 Confluence 页面"
        for _ in range(5):
            with self._response(operation, "GET", url, accept="*/*", params=params, headers=headers) as response:
                if response.is_redirect:
                    target, path = self._export_redirect(response, base)
                    if not is_pdf or not path.startswith("/download/export/") or not path.lower().endswith(".pdf"):
                        raise ReaderError("Confluence 导出未跳转到允许的下载路径", code="upstream_redirect")
                    url, params = str(target), None
                    headers = {"Accept-Encoding": "identity"}
                    continue

                content_type = response.headers.get("Content-Type", "").partition(";")[0].strip().lower()
                disposition = response.headers.get("Content-Disposition", "").lower()
                valid_type = (content_type in {"application/pdf", "application/octet-stream"} if is_pdf else
                              content_type in {"application/msword", "application/vnd.ms-word"}
                              or (content_type in {"application/octet-stream", "multipart/related"}
                                  and disposition.startswith("attachment")
                                  and re.search(r"\.doc(?=[\"';\s]|$)", disposition)))
                if response.status_code != 200 or not valid_type:
                    raise ReaderError("Confluence 未返回所选格式的导出文件", code="upstream_invalid_export")
                chunks = response.iter_bytes(chunk_size=65536)
                first = next(chunks, b"")
                if not first or (is_pdf and not first.startswith(b"%PDF-")):
                    raise ReaderError("Confluence 导出文件为空或格式无效", code="upstream_invalid_export")
                yield _export_chunks(chain((first,), chunks)), attachment_headers(response, fallback, filename), media_type
                return
        raise ReaderError("Confluence PDF 下载跳转次数超过限制", code="upstream_redirect")


def _export_chunks(chunks: Iterator[bytes]) -> Iterator[bytes]:
    try:
        yield from chunks
    except (httpx.HTTPError, OSError):
        raise RuntimeError("下载 Confluence 导出文件时，上游传输中断") from None
