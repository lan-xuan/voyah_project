import http.client
import json
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener


TASKS_URL = "https://hav4xarv6k.feishuapp.com/app/app_17k8rrc4e8b/openapi/review-tasks"
TOKEN = "rpRWXp6MVIYJ09kCeNhgLRjxs05LKHqj0lj6TUD03-4"
PAGE_SIZE = 10
TIMEOUT_SECONDS = 5
YEAR = "all"
STATUS_GROUP = "all"
SORT_FIELD = "tprNo"
SORT_ORDER = "asc"
MAX_RETRIES = 1
RETRY_DELAY_SECONDS = 1


class ExportError(Exception):
    """The API export could not complete."""


class NoRedirects(HTTPRedirectHandler):
    """Keep the bearer token on the explicitly configured API endpoint."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


OPENER = build_opener(NoRedirects())


def request_json(url: str, token: str, label: str) -> dict:
    request = Request(
        url,
        headers={"Authorization": f"Bearer {token}", "Accept": "application/json"},
    )
    for attempt in range(MAX_RETRIES + 1):
        try:
            with OPENER.open(request, timeout=TIMEOUT_SECONDS) as response:
                payload = json.load(response)
        except HTTPError as error:
            code = error.code
            error.close()
            if attempt == MAX_RETRIES or (code != 429 and not 500 <= code < 600):
                raise ExportError(f"{label}: HTTP {code}") from None
        except (URLError, OSError, http.client.HTTPException):
            if attempt == MAX_RETRIES:
                raise ExportError(f"{label}: network or response read failed") from None
        except (UnicodeDecodeError, json.JSONDecodeError):
            raise ExportError(f"{label}: invalid JSON response") from None
        else:
            if not isinstance(payload, dict):
                raise ExportError(f"{label}: expected a JSON object")
            return payload
        time.sleep(RETRY_DELAY_SECONDS)


def iter_tasks(token: str):
    seen_tpr_numbers = set()
    expected_total = None
    page = 1
    while True:
        query = urlencode(
            {
                "year": YEAR,
                "statusGroup": STATUS_GROUP,
                "page": page,
                "pageSize": PAGE_SIZE,
                "sortField": SORT_FIELD,
                "sortOrder": SORT_ORDER,
            }
        )
        label = f"Task list page {page}"
        payload = request_json(f"{TASKS_URL}?{query}", token, label)
        items = payload.get("items")
        total = payload.get("total")
        if (
            not isinstance(items, list)
            or type(total) is not int
            or total < 0
            or payload.get("page") != page
            or payload.get("pageSize") != PAGE_SIZE
        ):
            raise ExportError(f"{label}: invalid pagination data")
        if expected_total is None:
            expected_total = total
        elif total != expected_total:
            raise ExportError(f"{label}: total changed during export. Retry the export.")
        remaining = total - len(seen_tpr_numbers)
        if len(items) != min(PAGE_SIZE, remaining):
            raise ExportError(f"{label}: row count disagrees with total")
        for task in items:
            tpr_no = task.get("tprNo") if isinstance(task, dict) else None
            if not isinstance(tpr_no, str) or not tpr_no.strip():
                raise ExportError(f"{label}: missing or invalid tprNo")
            if tpr_no in seen_tpr_numbers:
                raise ExportError(f"{label}: duplicate tprNo. Retry the export.")
            seen_tpr_numbers.add(tpr_no)
            yield task
        if len(seen_tpr_numbers) == total:
            return
        page += 1


def fetch_detail(tpr_no: str, token: str) -> dict:
    label = f"Task detail {tpr_no}"
    detail = request_json(f"{TASKS_URL}/{quote(tpr_no, safe='')}", token, label)
    issue = detail.get("issue")
    if (
        not isinstance(issue, dict)
        or issue.get("tprNo") != tpr_no
        or not isinstance(detail.get("improvements"), list)
    ):
        raise ExportError(f"{label}: invalid detail response")
    return detail


def main() -> int:
    token = TOKEN.strip()
    if not token:
        print("Error: fill in TOKEN at the top of this script.", file=sys.stderr)
        return 1
    if not token.isascii() or not token.isprintable() or any(char.isspace() for char in token):
        print("Error: TOKEN must contain only the API key.", file=sys.stderr)
        return 1

    try:
        for task in iter_tasks(token):
            record = {"task": task, "detail": fetch_detail(task["tprNo"], token)}
            # TODO: Map the task, detail and improvements to MySQL once the schema is available.
            print(json.dumps(record, ensure_ascii=False, separators=(",", ":")), flush=True)
    except ExportError as error:
        print(f"Error: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
