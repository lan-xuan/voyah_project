"""从本地 TOML 文件读取各平台的认证和连接配置。"""

import os
import re
import tomllib
from dataclasses import dataclass, field
from ipaddress import ip_address
from math import isfinite
from pathlib import Path

import httpx

from .http import ConnectionConfig, ReaderError

CONFIG_NAME = "atlassian.local.toml"
SOURCES = ("jira", "confluence")


@dataclass(frozen=True, slots=True)
class EcmConfig:
    connection: ConnectionConfig
    login_name: str
    ip_address: str
    integration_key: str = field(repr=False)
    allow_http: bool = False
    download_origins: tuple[httpx.URL, ...] = ()


def load_config() -> tuple[Path, dict]:
    path = Path(os.getenv("ATLASSIAN_CONFIG_FILE") or CONFIG_NAME).expanduser().absolute()
    try:
        with path.open("rb") as stream:
            return path, tomllib.load(stream)
    except FileNotFoundError:
        raise ReaderError(f"配置文件不存在：{path}；请参考 atlassian.example.toml 创建") from None
    except (tomllib.TOMLDecodeError, UnicodeError):
        raise ReaderError(f"配置文件格式错误：{path}；请检查 TOML 语法和 UTF-8 编码") from None
    except OSError:
        raise ReaderError(f"无法读取配置文件：{path}") from None


def connection_from_config(source: str, path: Path, settings: dict) -> ConnectionConfig:
    row = settings.get(source)
    if not isinstance(row, dict):
        raise ReaderError(f"配置文件需要包含 [{source}] 配置段")

    base_url = row.get("base_url")
    username, password = row.get("username"), row.get("password")
    allow_http = row.get("allow_http", False)
    if type(allow_http) is not bool:
        raise ReaderError(f"[{source}] 的 allow_http 必须是 true 或 false")
    # 内网测试环境需显式允许 HTTP，其他环境继续使用 HTTPS。
    schemes = ("https://", "http://") if allow_http else ("https://",)
    if not isinstance(base_url, str) or not base_url.strip().lower().startswith(schemes):
        raise ReaderError(f"[{source}] 的 base_url 必须是 HTTPS 地址，使用内网 HTTP 时需启用 allow_http")
    if not isinstance(username, str) or not username.strip() or ":" in username:
        raise ReaderError(f"请填写 [{source}] 的有效 username")
    if not isinstance(password, str) or not password:
        raise ReaderError(f"请填写 [{source}] 的 password")
    return ConnectionConfig(
        base_url=base_url.strip(), auth="basic", username=username.strip(), secret=password,
        **_connection_options(source, path, row),
    )


def _connection_options(source: str, path: Path, row: dict) -> dict:
    trust_env = row.get("trust_env", True)
    if type(trust_env) is not bool:
        raise ReaderError(f"[{source}] 的 trust_env 必须是 true 或 false")
    ca_file = row.get("ca_file", "")
    if not isinstance(ca_file, str):
        raise ReaderError(f"[{source}] 的 ca_file 必须是文件路径")
    timeouts = {}
    for key, default in (("connect_timeout", 5), ("read_timeout", 30)):
        value = row.get(key, default)
        try:
            timeout = float(value) if type(value) in {int, float} else 0
        except OverflowError:
            timeout = 0
        if not isfinite(timeout) or timeout <= 0:
            raise ReaderError(f"[{source}] 的 {key} 必须是大于 0 的有限秒数")
        timeouts[key] = timeout

    return {
        "ca_file": str(path.parent / ca_file) if ca_file else None,
        "trust_env": trust_env,
        **timeouts,
    }


def parse_ecm_url(value: object, *, allow_http: bool, origin_only: bool = False) -> httpx.URL:
    if not isinstance(value, str):
        raise ValueError
    value = value.strip()
    if not value or any(char.isspace() for char in value) or any(char in value for char in "\\?#"):
        raise ValueError

    url = httpx.URL(value)
    schemes = {"https", "http"} if allow_http else {"https"}
    if (not url.is_absolute_url or url.scheme not in schemes or url.userinfo
            or (url.port is not None and not 1 <= url.port <= 65535)
            or (origin_only and url.path != "/")):
        raise ValueError
    return url


def ecm_from_config(path: Path, settings: dict) -> EcmConfig:
    row = settings.get("ecm")
    if not isinstance(row, dict):
        raise ReaderError("配置文件需要包含 [ecm] 配置段")

    allow_http = row.get("allow_http", False)
    if type(allow_http) is not bool:
        raise ReaderError("[ecm] 的 allow_http 必须是 true 或 false")
    try:
        base_url = parse_ecm_url(row.get("base_url"), allow_http=allow_http)
    except (ValueError, httpx.InvalidURL):
        raise ReaderError("[ecm] 的 base_url 必须是有效的 HTTPS 地址，使用内网 HTTP 时需启用 allow_http") from None

    login_name = row.get("login_name")
    if not isinstance(login_name, str) or not login_name.strip():
        raise ReaderError("请填写 [ecm] 的 login_name")
    login_address = row.get("ip_address", "127.0.0.1")
    try:
        if not isinstance(login_address, str):
            raise ValueError
        login_address = str(ip_address(login_address.strip()))
    except ValueError:
        raise ReaderError("请填写 [ecm] 的有效 ip_address") from None
    integration_key = (os.getenv("ECM_INTEGRATION_KEY") or "").strip()
    if not integration_key:
        raise ReaderError("请设置 ECM_INTEGRATION_KEY 环境变量")

    origins = row.get("download_origins", [])
    if not isinstance(origins, list):
        raise ReaderError("[ecm] 的 download_origins 必须是地址列表")
    try:
        download_origins = tuple(
            parse_ecm_url(item, allow_http=allow_http, origin_only=True) for item in origins
        )
    except (ValueError, httpx.InvalidURL):
        raise ReaderError("[ecm] 的 download_origins 必须只包含协议、主机和可选端口") from None

    connection = ConnectionConfig(base_url=str(base_url), **_connection_options("ecm", path, row))
    return EcmConfig(
        connection=connection, login_name=login_name.strip(), ip_address=login_address,
        integration_key=integration_key, allow_http=allow_http, download_origins=download_origins,
    )


def story_type_ids_from_env() -> tuple[str, ...] | None:
    raw = os.getenv("JIRA_STORY_TYPE_IDS", "").strip()
    if not raw:
        return None
    ids = tuple(item.strip() for item in raw.split(","))
    if any(not re.fullmatch(r"[0-9]+", item) for item in ids):
        raise ReaderError("JIRA_STORY_TYPE_IDS 必须是逗号分隔的数字")
    return ids
