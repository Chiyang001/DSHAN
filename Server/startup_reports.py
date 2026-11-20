import json
import re
import secrets
import threading
import time
from collections import deque
from pathlib import Path

from flask import Response, request


MAX_BYTES = 8192
MAX_REPORTS = 128
RETENTION_SECONDS = 7 * 24 * 60 * 60
VERSION = re.compile(r"(?:unknown|[0-9]+\.[0-9]+\.[0-9]+(?:[-+][a-zA-Z0-9.-]+)?)")
STAGE = re.compile(r"[\u4e00-\u9fffA-Za-z0-9 .…]+")
SIGNAL = re.compile(r"[a-zA-Z0-9_]+(?:-[0-9]+)?")
FRAME = re.compile(r"(?:app\.dsh\.android\.[\w.$<>]+:-?[0-9]+|"
                   r"@deepseek-ai/dsh(?:-[a-z0-9-]+)?/lib/[a-zA-Z0-9_.-]+\.[cm]?js:[0-9]+:[0-9]+)", re.ASCII)


def valid_report(report):
    def match(value, pattern, limit):
        return isinstance(value, str) and len(value) <= limit and pattern.fullmatch(value)

    if not isinstance(report, dict) or set(report) != {"app", "kernel", "sdk", "stages", "signals", "frames"}:
        return False
    if not all(match(report[key], VERSION, 64) for key in ("app", "kernel")):
        return False
    if type(report["sdk"]) is not int or not 30 <= report["sdk"] <= 1000:
        return False
    for key, pattern, count, limit in (("stages", STAGE, 20, 96), ("signals", SIGNAL, 12, 160), ("frames", FRAME, 12, 160)):
        values = report[key]
        if not isinstance(values, list) or len(values) > count or not all(match(value, pattern, limit) for value in values):
            return False
    return bool(report["stages"])


class ReportStore:
    def __init__(self, directory):
        self.directory = Path(directory)
        self.directory.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.lock = threading.Lock()
        self.recent = deque()
        self.prune()

    def prune(self):
        cutoff = time.time() - RETENTION_SECONDS
        reports = []
        for path in self.directory.glob("startup-*.json"):
            if not re.fullmatch(r"startup-[a-f0-9]{16}\.json", path.name):
                continue
            timestamp = path.stat().st_mtime
            if timestamp <= cutoff:
                path.unlink(missing_ok=True)
            else:
                reports.append((timestamp, path))
        for _, path in sorted(reports)[:-MAX_REPORTS]:
            path.unlink(missing_ok=True)

    def sweep(self):
        while True:
            time.sleep(60 * 60)
            try:
                with self.lock:
                    self.prune()
            except OSError:
                # Retry at the next scheduled cleanup.
                continue

    def save(self, report):
        with self.lock:
            now = time.monotonic()
            while self.recent and self.recent[0] <= now - 60:
                self.recent.popleft()
            if len(self.recent) >= 20:
                return None
            receipt = secrets.token_hex(8)
            path = self.directory / f"startup-{receipt}.json"
            with path.open("x", encoding="utf-8") as output:
                json.dump(report, output, ensure_ascii=False, separators=(",", ":"))
            self.recent.append(now)
            self.prune()
            return receipt


def register_startup_reports(app, directory):
    if not directory:
        return
    store = ReportStore(directory)
    threading.Thread(target=store.sweep, name="startup-report-cleanup", daemon=True).start()

    @app.post("/startup-reports")
    def startup_report():
        response = Response(status=400, headers={"Cache-Control": "no-store"})
        size = request.content_length
        if size is None or size > MAX_BYTES:
            response.status_code = 413
        elif request.mimetype == "application/json":
            report = request.get_json(silent=True)
            if valid_report(report):
                try:
                    receipt = store.save(report)
                except OSError:
                    response.status_code = 503
                else:
                    response.status_code = 201 if receipt else 429
                    if receipt:
                        response.headers["X-Startup-Report-Id"] = receipt
        return response
