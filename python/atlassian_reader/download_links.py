"""解析指定平台的下载链接并校验部署路径。"""

import re
from typing import Literal
from urllib.parse import unquote, urlsplit

import httpx

from .config import parse_ecm_url
from .http import AtlassianClient, ReaderError

DownloadSource = Literal["confluence", "ecm"]


def parse_download_url(value: str) -> httpx.URL:
    value = value.strip()
    try:
        if "\\" in value or any(char.isspace() or ord(char) < 32 or ord(char) == 127 for char in value):
            raise ValueError
        url = httpx.URL(value)
        if (not url.is_absolute_url or url.scheme not in {"http", "https"} or not url.host
                or "@" in urlsplit(value).netloc or (url.port is not None and not 1 <= url.port <= 65535)):
            raise ValueError
        return url.copy_with(fragment=None)
    except (ValueError, httpx.InvalidURL):
        raise ReaderError("请提供完整的 HTTP 或 HTTPS 文件链接", status=422, code="invalid_url") from None


def scoped_path(url: httpx.URL, base: httpx.URL) -> str | None:
    """返回去掉部署前缀的编码路径，仅接受同源、同部署路径。"""
    if AtlassianClient._origin(url) != AtlassianClient._origin(base):
        return None
    context = base.raw_path.partition(b"?")[0].decode("ascii").rstrip("/")
    path = url.raw_path.partition(b"?")[0].decode("ascii")
    if context and path != context and not path.startswith(context + "/"):
        return None
    for part in path.split("/"):
        decoded = unquote(part)
        if (decoded in {".", ".."} or re.search(r"[/\\\x00-\x1f\x7f]", decoded)
                or re.search(r"%(?:2e|2f|5c|25)", decoded, re.IGNORECASE)):
            return None
    return path[len(context):] or "/"


def parse_detail_url(value: str, base_url: str) -> httpx.URL:
    """详情链接只用于定位配置站点内的资源，不向任意地址发送认证请求。"""
    try:
        url = parse_download_url(value)
    except ReaderError:
        raise ReaderError("请提供完整的 HTTP 或 HTTPS 详情链接", status=422, code="invalid_url") from None
    if scoped_path(url, httpx.URL(base_url)) is None:
        raise ReaderError("链接与配置的平台站点或部署路径不匹配", status=422, code="unsupported_source")
    return url


def download_source(url: httpx.URL, settings: dict) -> DownloadSource:
    matches = []
    configured = False
    for source in ("confluence", "ecm"):
        row = settings.get(source)
        if not isinstance(row, dict):
            continue
        try:
            base = parse_ecm_url(row.get("base_url"), allow_http=True)
        except (ValueError, httpx.InvalidURL):
            continue
        configured = True
        if scoped_path(url, base) is not None:
            matches.append(source)
    if not configured or len(matches) > 1:
        raise ReaderError("请检查 Confluence 和 ECM 的下载来源配置", status=503, code="configuration_error")
    if not matches:
        raise ReaderError("链接与配置的 Confluence 或 ECM 站点不匹配", status=422, code="unsupported_source")
    return matches[0]


def file_id_from_ecm_link(url: httpx.URL) -> int:
    ids = []
    for key, value in url.params.multi_items():
        key = key.casefold()
        if key in {"ver_id", "fileverid", "fileversionid", "versionid", "version", "folderids"}:
            raise ReaderError("请提供 ECM 单个文件的链接", status=422, code="invalid_url")
        if key in {"fileid", "fileids"}:
            ids.append(value)
    if len(ids) == 1 and re.fullmatch(r"[0-9]{1,19}", ids[0]):
        file_id = int(ids[0])
        if 1 <= file_id <= 2**63 - 1:
            return file_id
    raise ReaderError("ECM 链接需要一个有效的文件 ID", status=422, code="invalid_url")
