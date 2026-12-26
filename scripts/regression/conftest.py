"""Authenticated clients for the local regression stack."""

from uuid import uuid4

import httpx
import pytest
from checks import HOST


@pytest.fixture(scope="module")
def api():
    with httpx.Client(base_url=HOST, timeout=20, trust_env=False) as client:
        assert client.get("/ai/health").json()["mode"] == "deterministic-fallback"
        tokens = {}

        def call(who, method, path, data=None, status=200, **kwargs):
            headers = {"Authorization": "Bearer " + tokens[who]} if who else {}
            resp = client.request(method, path, json=data, headers=headers, **kwargs)
            assert resp.status_code == status, f"{method} {path} expected {status}, got {resp.status_code}"
            body = resp.json()
            if status != 200:
                return body
            if "code" in body:
                assert body["code"] == 200
                return body["data"]
            return body

        for alias, name in dict(
            hr="hr_demo", cand="cand_demo", admin="admin", hr2="hr_deep", other="cand_xu"
        ).items():
            auth = call(None, "POST", "/auth/login", dict(username=name, password="123456"))
            tokens[alias] = auth["token"]

        def signup(role):
            name = "qa" + uuid4().hex[:12]
            record = call(
                None,
                "POST",
                "/auth/register",
                dict(username=name, password="test-only", realName="TEST-ONLY", role=role),
            )
            tokens[name] = record["token"]
            return name, record["user"]["id"]

        call.signup = signup
        call.tokens = tokens
        yield call
