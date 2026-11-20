import json
import os
import time

from app import create_app
from startup_reports import MAX_BYTES, RETENTION_SECONDS


def test_startup_report_accepts_diagnostics_and_prunes_old_reports(tmp_path, monkeypatch):
    monkeypatch.setenv("STARTUP_REPORT_DIR", str(tmp_path))
    expired = tmp_path / "startup-0011223344556677.json"
    expired.write_text("{}")
    old = time.time() - RETENTION_SECONDS - 1
    os.utime(expired, (old, old))
    client = create_app().test_client()

    report = {
        "app": "1.4.0", "kernel": "0.2.2-rc.5", "sdk": 34,
        "stages": ["正在启动 Harness 内核…", "Harness 已退出"],
        "signals": ["MODULE_NOT_FOUND", "node_exit_1", "web_error_-2"],
        "frames": ["app.dsh.android.NodeRuntime.lambda$launch$1:42", "@deepseek-ai/dsh/lib/bin.js:22:1"],
    }
    response = client.post("/startup-reports", json=report)
    assert response.status_code == 201
    receipt = response.headers["X-Startup-Report-Id"]
    assert not expired.exists()
    saved = tmp_path / f"startup-{receipt}.json"
    assert json.loads(saved.read_text(encoding="utf-8")) == report

    assert client.post("/startup-reports", json={**report, "token": "secret"}).status_code == 400
    assert client.post("/startup-reports", json={**report, "frames": ["/data/user/0/private.txt"]}).status_code == 400
    assert client.post("/startup-reports", data=b"x" * (MAX_BYTES + 1)).status_code == 413
    assert client.get("/startup-reports").status_code == 405
    assert list(tmp_path.iterdir()) == [saved]
