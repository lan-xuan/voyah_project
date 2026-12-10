"""从本地配置文件读取账号并演示一条只读链路。"""

import argparse
import logging
import random
import re
import sys
from collections.abc import Callable, Iterable
from pathlib import Path
from typing import TypeVar

from . import ConfluenceClient, ConnectionConfig, JiraClient, PageNode, ReaderError, build_page_tree

from .config import SOURCES, connection_from_config, load_config, story_type_ids_from_env

log = logging.getLogger(__name__)
TERMINAL_CONTROL = re.compile(r"[\x00-\x08\x0b-\x1f\x7f-\x9f]")
Item = TypeVar("Item")


def show(value: str) -> None:
    print(TERMINAL_CONTROL.sub("", value.replace("\r\n", "\n")), flush=True)


def select_candidates(
    items: Iterable[Item], key: Callable[[Item], str], selected: str | None, label: str
) -> list[Item]:
    candidates = list(items)
    if selected is not None:
        candidates = [item for item in candidates if key(item) == selected]
        if not candidates:
            raise ReaderError(f"指定的{label}不在当前账号的可见列表中")
    else:
        if not candidates:
            raise ReaderError(f"没有可见的{label}")
        random.shuffle(candidates)
    return candidates


def run_jira(args: argparse.Namespace, config: ConnectionConfig) -> None:
    with JiraClient(config) as client:
        client.require_user()
        projects = client.list_projects()
        show(f"Jira 项目（{len(projects)}）")
        for project in projects:
            show(f"  {project.key}  {project.name}")

        ids = story_type_ids_from_env()
        project_key = args.project or (args.issue.rsplit("-", 1)[0].upper() if args.issue else None)
        candidates = select_candidates(projects, lambda item: item.key, project_key, "项目")
        ids = ids if ids is not None else client.story_type_ids()
        for project in candidates:
            stories = list(client.iter_stories(project.key, ids))
            if not stories:
                log.info("项目中没有匹配的故事 项目=%r", project.key)
                continue
            if args.issue:
                issue_key = args.issue.upper()
                chosen = next((item for item in stories if item.key == issue_key), None)
            else:
                chosen = random.choice(stories)
            if chosen is None:
                raise ReaderError("指定问题不在项目的可见故事列表中，请检查问题 Key 和故事类型")
            show(f"\n项目 {project.key} 下的故事（{len(stories)}）")
            for story in stories:
                show(f"  {story.key}  [{story.status or '-'}] {story.summary}")

            detail = client.get_story(chosen.key)
            show(f"\n故事 {detail.key}  {detail.summary}")
            show(detail.rendered_description or detail.description or "（没有描述）")
            show(f"\n附件（{len(detail.attachments)}）")
            failures = 0
            for attachment in detail.attachments:
                show(f"  [{attachment.id}] {attachment.filename}  "
                     f"{attachment.media_type or '-'}  {attachment.size if attachment.size is not None else '-'} 字节")
                if args.download_dir is not None:
                    try:
                        saved = client.download_attachment(attachment, args.download_dir)
                        show(f"    已保存到 {saved}")
                    except ReaderError as exc:
                        failures += 1
                        log.error("附件ID=%r %s", attachment.id, exc)
            if failures:
                raise ReaderError(f"有 {failures} 个 Jira 附件下载失败")
            return
        raise ReaderError("可见候选项目中没有匹配的 Jira 故事，请检查故事类型和浏览权限")


def show_page_tree(nodes: list[PageNode], selected_id: str) -> str:
    stack = [(node, 1, ()) for node in reversed(nodes)]
    selected_path = ""
    while stack:
        node, depth, parents = stack.pop()
        titles = (*parents, node.page.title)
        show(f"{'  ' * depth}{node.page.title} [{node.page.id}]")
        if node.page.id == selected_id:
            selected_path = " / ".join(titles)
        stack.extend((child, depth + 1, titles) for child in reversed(node.children))
    return selected_path


def run_confluence(args: argparse.Namespace, config: ConnectionConfig) -> None:
    with ConfluenceClient(config) as client:
        client.require_user()
        spaces = client.list_spaces()
        show(f"Confluence 空间（{len(spaces)}）")
        for space in spaces:
            show(f"  {space.key}  {space.name}")

        for space in select_candidates(spaces, lambda item: item.key, args.space, "空间"):
            pages = list(client.iter_pages(space.key))
            if not pages:
                log.info("空间中没有可见页面 空间=%r", space.key)
                continue
            if args.page:
                chosen = next((page for page in pages if page.id == args.page), None)
                if chosen is None:
                    log.info("指定页面不在该空间内 空间=%r 页面ID=%r", space.key, args.page)
                    continue
            else:
                chosen = random.choice(pages)
            show(f"\n空间 {space.key} 的页面树（{len(pages)} 页）")
            path = show_page_tree(build_page_tree(pages), chosen.id)
            detail = client.get_page(chosen.id)
            show(f"\n文章 {detail.id}  {path or detail.title}")
            show(detail.rendered or detail.storage or "（没有正文）")
            return
        raise ReaderError("找不到可读的 Confluence 页面，请检查页面 ID、空间及查看权限")


def arguments(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="读取自建 Jira 故事或 Confluence 文章")
    parser.add_argument("--source", choices=SOURCES, help="固定平台，省略时从配置的平台中随机选取")
    parser.add_argument("--project", help="指定 Jira 项目 Key")
    parser.add_argument("--issue", help="指定 Jira 故事 Key")
    parser.add_argument("--download-dir", type=Path, help="下载 Jira 故事附件到指定目录")
    parser.add_argument("--space", help="指定 Confluence 空间 Key")
    parser.add_argument("--page", help="指定 Confluence 页面 ID，可与 --space 一起使用")
    args = parser.parse_args(argv)
    has_jira = bool(args.project or args.issue or args.download_dir)
    has_confluence = bool(args.space or args.page)
    if (has_jira and has_confluence
            or args.source == "jira" and has_confluence
            or args.source == "confluence" and has_jira):
        parser.error("Jira 与 Confluence 的筛选参数不能混用")
    if has_jira:
        args.source = "jira"
    if has_confluence:
        args.source = "confluence"
    if args.project:
        args.project = args.project.upper()
    return args


def main(argv: list[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="backslashreplace")
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("httpcore").setLevel(logging.WARNING)
    args = arguments(argv)
    try:
        path, settings = load_config()
        sources = [name for name in SOURCES if name in settings]
        if args.source is None and not sources:
            raise ReaderError("配置文件至少需要包含 [jira] 或 [confluence]")
        source = args.source or random.choice(sources)
        config = connection_from_config(source, path, settings)
        log.info("开始只读联调 平台=%s", source)
        if source == "jira":
            run_jira(args, config)
        else:
            run_confluence(args, config)
        log.info("只读联调完成 平台=%s", source)
        return 0
    except ReaderError as exc:
        log.error("%s", exc)
        return 1
    except KeyboardInterrupt:
        log.warning("联调已中断")
        return 130


if __name__ == "__main__":
    raise SystemExit(main())
