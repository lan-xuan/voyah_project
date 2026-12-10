"""自建 Jira 和 Confluence 的连接、诊断和下载。"""

import logging
import re
import ssl
from contextlib import contextmanager
from dataclasses import dataclass, field
from email.message import Message
from email.utils import collapse_rfc2231_value
from pathlib import Path, PureWindowsPath
from time import monotonic
from urllib.parse import quote, unquote, urljoin

import httpx

log = logging.getLogger(__name__)


class ReaderError(RuntimeError):
    """可供调用方展示的读取错误及可选的 HTTP 错误信息。"""

    def __init__(self, message: str, *, status: int | None = None, code: str | None = None):
        super().__init__(message)
        self.status = status
        self.code = code


@dataclass(frozen=True, slots=True, kw_only=True)
class ConnectionConfig:
    base_url: str
    auth: str = "none"
    username: str | None = field(default=None, repr=False)
    secret: str | None = field(default=None, repr=False)
    ca_file: str | None = None
    trust_env: bool = True
    connect_timeout: float = 5
    read_timeout: float = 30


class AtlassianClient:
    def __init__(self, config: ConnectionConfig, *, http_client: httpx.Client | None = None):
        self.base_url = config.base_url.rstrip("/")
        try:
            base = httpx.URL(self.base_url)
            if (base.scheme not in {"http", "https"} or not base.host
                    or base.username or base.password or "?" in self.base_url or "#" in self.base_url):
                raise ValueError
            self.origin = self._origin(base)
        except (httpx.InvalidURL, ValueError):
            raise ReaderError("平台地址必须是无凭据、查询参数和片段的 HTTP(S) 地址") from None

        self.context = base.path.rstrip("/")
        self.auth = None
        self.headers: dict[str, str] = {}
        if config.auth == "basic" and config.username and config.secret:
            self.auth = httpx.BasicAuth(config.username, config.secret)
        elif config.auth == "bearer" and config.secret:
            if not config.secret.isascii() or any(char.isspace() for char in config.secret):
                raise ReaderError("PAT 必须是无空白的 ASCII 字符串")
            self.headers["Authorization"] = f"Bearer {config.secret}"
        elif config.auth != "none":
            raise ReaderError("认证方式或凭据未正确配置")

        self._owns_client = http_client is None
        try:
            self.http = http_client if http_client is not None else httpx.Client(
                verify=ssl.create_default_context(cafile=config.ca_file) if config.ca_file else True,
                timeout=httpx.Timeout(config.read_timeout, connect=config.connect_timeout),
                trust_env=config.trust_env,
            )
        except ImportError:
            raise ReaderError("无法加载代理支持，SOCKS 代理需要安装 httpx[socks]") from None
        except (OSError, ValueError) as exc:
            raise ReaderError(f"无法初始化 HTTP 连接（{type(exc).__name__}），请检查证书和代理配置") from None

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, traceback):
        self.close()

    def close(self) -> None:
        if self._owns_client:
            self.http.close()

    @staticmethod
    def _origin(url: httpx.URL) -> tuple[str, str, int]:
        return url.scheme, url.host, url.port or (443 if url.scheme == "https" else 80)

    def link(self, value: str, current_url: str | None = None) -> str:
        """解析分页和附件链接，只向配置的站点发送认证请求。"""
        try:
            if not value or "\\" in value or any(ord(char) < 32 for char in value):
                raise ValueError
            if value.startswith("?") and current_url:
                target = urljoin(current_url, value)
            elif value.startswith("/") and not value.startswith("//"):
                prefix_included = self.context and (
                    value == self.context or value.startswith(self.context + "/")
                )
                target = urljoin(self.base_url, value) if prefix_included else self.base_url + value
            else:
                target = urljoin(self.base_url + "/", value)
            url = httpx.URL(target)
            if self._origin(url) != self.origin or url.username or url.password:
                raise ValueError
            return str(url.copy_with(fragment=None))
        except (ValueError, httpx.InvalidURL):
            raise ReaderError("接口返回了无效链接或指向其他站点的链接") from None

    @contextmanager
    def _response(self, operation, method, url, *, accept="application/json", headers=None, **kwargs):
        path = httpx.URL(url).path
        start = monotonic()
        status = "-"
        try:
            with self.http.stream(
                method, url, headers={**self.headers, "Accept": accept, **(headers or {})},
                auth=self.auth, follow_redirects=False, **kwargs,
            ) as response:
                status = response.status_code
                if status in {401, 403} and response.headers.get("X-Seraph-LoginReason") in {
                    "AUTHENTICATION_DENIED", "AUTHENTICATION_FAILED",
                }:
                    raise ReaderError(f"{operation}：上游拒绝账号登录，请检查凭据、账号锁定或验证码",
                                      status=401, code="authentication_failed")
                if status == 401:
                    raise ReaderError(f"{operation}：认证失败（HTTP 401）",
                                      status=401, code="authentication_failed")
                if status == 403:
                    raise ReaderError(f"{operation}：权限不足（HTTP 403）",
                                      status=403, code="permission_denied")
                if status == 404:
                    raise ReaderError(f"{operation}：资源不存在或当前账号不可见（HTTP 404）",
                                      status=404, code="resource_not_found")
                if not response.is_success and not response.is_redirect:
                    raise ReaderError(f"{operation}：请求失败（HTTP {status}）")
                yield response
        except httpx.TimeoutException as exc:
            raise ReaderError(f"{operation}：网络超时（{type(exc).__name__}）",
                              status=504, code="upstream_timeout") from None
        except (httpx.RequestError, httpx.InvalidURL, UnicodeError) as exc:
            raise ReaderError(f"{operation}：连接或 HTTP 请求失败（{type(exc).__name__}）") from None
        finally:
            log.info("%s 方法=%s 路径=%r 状态=%s 耗时=%.0f毫秒",
                     operation, method, path, status, (monotonic() - start) * 1000)

    def json(self, operation: str, method: str, url: str, **kwargs):
        with self._response(operation, method, url, **kwargs) as response:
            if response.is_redirect:
                raise ReaderError(f"{operation}：接口返回重定向，请检查平台地址和登录配置",
                                  code="upstream_redirect")
            content_type = response.headers.get("Content-Type", "").split(";", 1)[0].strip().lower()
            if content_type in {"text/html", "application/xhtml+xml"}:
                raise ReaderError(f"{operation}：收到登录页或网关 HTML，请检查认证和访问地址",
                                  code="upstream_html")
            if content_type != "application/json" and not content_type.endswith("+json"):
                raise ReaderError(f"{operation}：响应类型不是 JSON")
            try:
                response.read()
                return response.json(), str(response.request.url)
            except (ValueError, UnicodeError):
                raise ReaderError(f"{operation}：无法解析 JSON 响应") from None

    def download(self, link: str, directory: Path, filename: str) -> Path:
        operation = "下载 Jira 附件"
        try:
            url = self.link(link)
            for _ in range(6):
                with self._response(operation, "GET", url, accept="*/*") as response:
                    if response.is_redirect:
                        location = response.headers.get("Location")
                        if not location:
                            raise ReaderError("附件重定向缺少目标地址")
                        url = self.link(urljoin(url, location))
                        path = httpx.URL(url).path.lower()
                        if re.search(r"/(?:login(?:[.][^/]*)?|saml|sso)(?:/|$)", path):
                            raise ReaderError("附件请求跳转到了登录页")
                        continue
                    content_type = response.headers.get("Content-Type", "").lower()
                    disposition = response.headers.get("Content-Disposition", "").lower()
                    if not disposition and content_type.startswith(("text/html", "application/xhtml+xml")):
                        raise ReaderError("收到登录页或网关 HTML，无法确认附件内容")
                    directory.mkdir(parents=True, exist_ok=True)
                    path_file, output = self._open_download(directory, filename)
                    try:
                        with output:
                            for chunk in response.iter_bytes():
                                output.write(chunk)
                        log.info("附件已保存 字节数=%s", path_file.stat().st_size)
                    except BaseException:
                        path_file.unlink(missing_ok=True)
                        raise
                    return path_file
            raise ReaderError("附件重定向次数超过限制")
        except ReaderError as exc:
            raise ReaderError(f"{operation}失败：{exc}") from None
        except (OSError, ValueError) as exc:
            raise ReaderError(f"{operation}失败（{type(exc).__name__}）") from None

    @staticmethod
    def _open_download(directory: Path, filename: str):
        name = safe_filename(filename, "attachment")
        suffix = Path(name).suffix
        stem = (name[:-len(suffix)] if suffix else name)[:100].rstrip(" .") or "attachment"
        suffix = suffix[:20].rstrip(" .")
        index = 0
        while True:
            path = directory / (f"{stem}_{index}{suffix}" if index else stem + suffix)
            try:
                return path, path.open("xb")
            except FileExistsError:
                index += 1


def safe_filename(filename: str, fallback: str) -> str:
    name = re.sub(r'[<>:"/\\|?*\x00-\x1f\x7f]', "_", filename).strip(" .") or fallback
    return f"_{name}" if PureWindowsPath(name).is_reserved() else name


def attachment_headers(response: httpx.Response, fallback: str, filename: str | None = None) -> dict[str, str]:
    if filename is None:
        disposition = Message()
        disposition["Content-Disposition"] = response.headers.get("Content-Disposition", "")
        filename = fallback
        for key, value in disposition.get_params(header="Content-Disposition") or []:
            if key == "filename":
                if isinstance(value, tuple):
                    filename = collapse_rfc2231_value(value, errors="replace")
                    break
                filename = unquote(value)
    filename = safe_filename(filename, fallback)
    headers = {
        "Content-Disposition": f"attachment; filename={fallback}; filename*=UTF-8''{quote(filename, safe='')}",
        "X-Content-Type-Options": "nosniff",
    }
    length = response.headers.get("Content-Length", "")
    if (response.headers.get("Content-Encoding", "identity").lower() == "identity"
            and re.fullmatch(r"[0-9]{1,19}", length)):
        headers["Content-Length"] = length
    return headers


def object_value(value, operation: str) -> dict:
    if not isinstance(value, dict):
        raise ReaderError(f"{operation}：接口未返回预期的 JSON 对象")
    return value


def object_list(value, operation: str) -> list[dict]:
    if not isinstance(value, list) or any(not isinstance(item, dict) for item in value):
        raise ReaderError(f"{operation}：接口未返回预期的 JSON 列表")
    return value


def resource_id(value, field: str, operation: str) -> str:
    raw = value.get(field)
    if (isinstance(raw, str) and raw.strip()) or type(raw) is int:
        return str(raw)
    raise ReaderError(f"{operation}：响应缺少资源标识 {field}")
