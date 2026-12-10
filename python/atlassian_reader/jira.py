"""Jira Server / Data Center 的项目、故事和附件读取。"""

import json
import logging
import re
from collections.abc import Iterable, Iterator
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import quote

import httpx

from .download_links import scoped_path
from .http import AtlassianClient, ReaderError, object_list, object_value, resource_id

log = logging.getLogger(__name__)
STORY_NAMES = {"story", "故事", "用户故事"}


@dataclass(frozen=True, slots=True)
class Project:
    key: str
    name: str


@dataclass(frozen=True, slots=True)
class StorySummary:
    key: str
    summary: str
    status: str
    id: str | None = None


@dataclass(frozen=True, slots=True)
class Attachment:
    id: str
    filename: str
    media_type: str | None
    size: int | None
    content_url: str | None


@dataclass(frozen=True, slots=True)
class Story:
    key: str
    summary: str
    description: str | None
    rendered_description: str | None
    attachments: tuple[Attachment, ...]
    id: str | None = None
    issue_type: str | None = None
    status: str | None = None
    priority: str | None = None
    fields: dict = field(default_factory=dict)
    field_names: dict[str, str] = field(default_factory=dict)


class JiraClient(AtlassianClient):
    def require_user(self) -> None:
        operation = "验证 Jira 配置账号身份"
        data, _ = self.json(operation, "GET", self.link("/rest/api/2/myself"))
        resource_id(object_value(data, operation), "name", operation)

    def get_project_key(self, project_key: str) -> str:
        operation = "验证 Jira 项目可见性"
        data, _ = self.json(operation, "GET",
                            self.link(f"/rest/api/2/project/{quote(project_key, safe='')}"))
        return resource_id(object_value(data, operation), "key", operation)

    def list_projects(self) -> list[Project]:
        operation = "读取 Jira 项目列表"
        data, _ = self.json(operation, "GET", self.link("/rest/api/2/project"))
        projects = [
            Project(resource_id(row, "key", operation), row.get("name") or "")
            for row in object_list(data, operation)
        ]
        log.info("%s 数量=%s", operation, len(projects))
        return projects

    def story_type_ids(self) -> tuple[str, ...]:
        operation = "识别 Jira 故事类型"
        data, _ = self.json(operation, "GET", self.link("/rest/api/2/issuetype"))
        ids = tuple(
            resource_id(row, "id", operation)
            for row in object_list(data, operation)
            if str(row.get("name") or "").strip().casefold() in STORY_NAMES
        )
        if not ids:
            log.warning("没有识别出 Jira 故事类型；如使用自定义类型，请配置 JIRA_STORY_TYPE_IDS")
        log.info("%s 类型ID=%r", operation, ids)
        return ids

    def search_stories(
        self, project_key: str, issue_type_ids: Iterable[str] | None = None,
        *, start: int = 0, limit: int = 50,
    ) -> tuple[list[StorySummary], int | None]:
        """读取故事列表的一页，以 Jira 返回的总数判断下一页。"""
        ids = self.story_type_ids() if issue_type_ids is None else tuple(issue_type_ids)
        if not ids:
            return [], None
        if any(not re.fullmatch(r"[0-9]+", value) for value in ids):
            raise ReaderError("Jira 故事类型 ID 必须是数字")
        project = json.dumps(project_key, ensure_ascii=False)
        jql = f"project = {project} AND issuetype IN ({', '.join(ids)}) ORDER BY key ASC"
        operation = "查询 Jira 故事列表"
        data, _ = self.json(operation, "POST", self.link("/rest/api/2/search"), json={
            "jql": jql, "startAt": start, "maxResults": limit, "fields": ["summary", "status"],
        })
        page = object_value(data, operation)
        rows = object_list(page.get("issues"), operation)
        items = []
        for row in rows:
            fields = object_value(row.get("fields"), operation)
            status = object_value(fields.get("status") or {}, operation)
            items.append(StorySummary(
                resource_id(row, "key", operation), fields.get("summary") or "",
                status.get("name") or "", resource_id(row, "id", operation),
            ))
        total = page.get("total")
        if (page.get("startAt", start) != start or type(total) is not int or total < 0
                or len(rows) > limit or (not rows and start < total)):
            raise ReaderError(f"{operation}：服务端返回了无效的分页信息")
        log.info("%s 项目=%r 起点=%s 本页数量=%s 总数=%s", operation, project_key, start, len(items), total)
        next_start = start + len(rows)
        return items, next_start if next_start < total else None

    def iter_stories(
        self, project_key: str, issue_type_ids: Iterable[str] | None = None,
    ) -> Iterator[StorySummary]:
        ids = self.story_type_ids() if issue_type_ids is None else tuple(issue_type_ids)
        start = 0
        seen_keys: set[str] = set()
        while True:
            items, next_start = self.search_stories(project_key, ids, start=start)
            seen_before = len(seen_keys)
            for item in items:
                if item.key not in seen_keys:
                    seen_keys.add(item.key)
                    yield item
            if next_start is None:
                return
            if len(seen_keys) == seen_before:
                raise ReaderError("查询 Jira 故事列表：分页未返回新的故事")
            start = next_start

    def issue_id_from_link(self, url: httpx.URL) -> str:
        """从问题浏览链接或内部 ID 链接定位单个问题，不跟随外部跳转。"""
        path = scoped_path(url, httpx.URL(self.base_url)) or ""
        match = re.fullmatch(r"/browse/([A-Za-z][A-Za-z0-9_]*-[0-9]+)/?", path)
        if match:
            return match[1]
        match = re.fullmatch(r"/projects/[A-Za-z][A-Za-z0-9_]*/issues/([A-Za-z][A-Za-z0-9_]*-[0-9]+)/?", path)
        if match:
            return match[1]
        if path == "/secure/ViewIssue.jspa":
            ids = url.params.get_list("id")
            if len(ids) == 1 and re.fullmatch(r"[0-9]{1,32}", ids[0]):
                return ids[0]
        if path in {"/issues", "/issues/", "/secure/IssueNavigator.jspa"} or re.fullmatch(
            r"/projects/[A-Za-z][A-Za-z0-9_]*/issues/?", path,
        ):
            keys = url.params.get_list("selectedIssue")
            if len(keys) == 1 and re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*-[0-9]+", keys[0]):
                return keys[0]
        raise ReaderError("请提供包含问题 Key 或内部 ID 的 Jira 单个问题链接", status=422, code="invalid_url")

    def get_story(
        self, issue_key: str, *, story_only: bool = False, issue_type_ids: tuple[str, ...] | None = None,
    ) -> Story:
        operation = "读取 Jira 问题详情"
        data, _ = self.json(operation, "GET", self.link(f"/rest/api/2/issue/{quote(issue_key, safe='')}"),
                            params={"fields": "*all", "expand": "names,renderedFields"})
        issue = object_value(data, operation)
        fields = object_value(issue.get("fields"), operation)
        if story_only:
            issue_type = object_value(fields.get("issuetype"), operation)
            if issue_type_ids is None:
                is_story = str(issue_type.get("name") or "").strip().casefold() in STORY_NAMES
            else:
                is_story = resource_id(issue_type, "id", operation) in issue_type_ids
            if not is_story:
                raise ReaderError("指定问题不属于故事类型", status=404, code="resource_not_found")
        story = self._story_from_issue(issue, operation)
        log.info("%s 问题=%r 有描述=%s 附件数=%s",
                 operation, story.key, bool(story.description or story.rendered_description), len(story.attachments))
        return story

    @staticmethod
    def _story_from_issue(issue: dict, operation: str) -> Story:
        """保留字段 ID 和名称映射，避免不同项目的自定义字段丢失或重名覆盖。"""
        fields = object_value(issue.get("fields"), operation)
        rendered = object_value(issue.get("renderedFields") or {}, operation)
        attachments = tuple(
            Attachment(
                id=resource_id(row, "id", operation),
                filename=row.get("filename") or "attachment",
                media_type=row.get("mimeType"),
                size=row.get("size"),
                content_url=row.get("content"),
            )
            for row in object_list(fields.get("attachment") or [], operation)
        )
        return Story(
            key=resource_id(issue, "key", operation), summary=fields.get("summary") or "",
            description=fields.get("description"), rendered_description=rendered.get("description"),
            attachments=attachments, id=resource_id(issue, "id", operation),
            issue_type=object_value(fields.get("issuetype") or {}, operation).get("name"),
            status=object_value(fields.get("status") or {}, operation).get("name"),
            priority=object_value(fields.get("priority") or {}, operation).get("name"),
            fields=fields, field_names=object_value(issue.get("names") or {}, operation),
        )

    def download_attachment(self, attachment: Attachment, directory: Path) -> Path:
        if not attachment.content_url:
            raise ReaderError("下载 Jira 附件失败：响应缺少下载地址")
        log.info("准备下载 Jira 附件 附件ID=%r", attachment.id)
        return self.download(attachment.content_url, directory, attachment.filename)
