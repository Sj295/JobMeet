"""Failure injection and recovery on the disposable instance only."""

import asyncio
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import time
from uuid import uuid4

import httpx

from checks import CV, JOB, HOST


def auth(client, name):
    response = client.post("/auth/login", json={"username": name, "password": "123456"})
    response.raise_for_status()
    return {"Authorization": "Bearer " + response.json()["data"]["token"]}


def verify_rejection_during_matching(client, hr, cand, resume_id):
    """在临时 AI 端口收到匹配请求后，先完成 HR 拒绝，再返回评分或 503。"""
    rejected = []

    class Matcher(BaseHTTPRequestHandler):
        def do_POST(self):
            if self.headers.get("Transfer-Encoding") == "chunked":
                body = bytearray()
                while size := int(self.rfile.readline().split(b";", 1)[0], 16):
                    body.extend(self.rfile.read(size))
                    self.rfile.readline()
                self.rfile.readline()
            else:
                body = self.rfile.read(int(self.headers["Content-Length"]))
            payload = json.loads(body)
            aid = payload["applicationId"]
            result = client.post(
                f"/applications/{aid}/transition", headers=hr,
                json=dict(targetStatus="REJECTED", remark="已结束招聘"),
            ).raise_for_status()
            rejected.append(result.json()["data"]["status"])
            self.send_response(response_status)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"engine":"fallback","data":{"overallScore":82}}')

    with HTTPServer(("127.0.0.1", 18200), Matcher) as server, ThreadPoolExecutor(1) as pool:
        server.timeout = 10
        for response_status in (200, 503):
            job = client.post("/jobs", headers=hr, json=JOB).raise_for_status().json()["data"]
            request = pool.submit(server.handle_request)
            app = client.post(
                "/applications", headers=cand,
                json=dict(jobId=job["id"], jobTitle=job["title"], resumeId=resume_id),
            ).raise_for_status().json()["data"]
            request.result()
            assert rejected.pop() == "REJECTED"
            assert app["status"] == "REJECTED", f"迟到的匹配响应 {response_status} 覆盖了拒绝状态 {app['status']}"
            assert app["hrRemark"] == "已结束招聘" and app["matchScore"] is None
            logs = client.get(f"/applications/{app['id']}/logs", headers=hr).json()["data"]
            assert [row["toStatus"] for row in logs] == ["SUBMITTED", "REJECTED"]
    print("并发拒绝通过，评分成功和 Java 降级均保留终态与备注")


def verify_outages(stack):
    with httpx.Client(base_url=HOST, trust_env=False, timeout=15) as c:
        admin, hr, cand = (auth(c, name) for name in ("admin", "hr_demo", "cand_demo"))
        before = c.post("/resumes", headers=cand, json=CV).json()["data"]
        role_id = before["id"]
        term = "Offline" + uuid4().hex[:7]
        stack.stop("ai")
        assert c.get("/ai/health").status_code == 503
        assert (
            c.post("/jobs/ai-generate", headers=hr, json=JOB).json()["data"]["engine"]
            == "java-local-fallback"
        )
        assert (
            c.get("/jobs/search", params={"q": "南京"}).json()["data"]["parsedIntent"]["engine"]
            == "java-local-fallback"
        )
        assert c.post(f"/resumes/{role_id}/ai-diagnose", headers=cand).status_code == 503
        assert c.get(f"/resumes/{role_id}", headers=cand).json()["data"]["aiDiagnosisScore"] is None
        assert (
            c.post("/analytics/ai-forecast", headers=hr, json={}).json()["data"]["engine"]
            == "java-local-fallback"
        )
        dashboard = c.get("/bff/admin/overview", headers=admin).json()["data"]
        assert dashboard["partial"] is True and dashboard["aiHealth"]["status"] != "UP" and dashboard["jobs"]
        offline = c.post("/dict", headers=admin, json={"canonicalTerm": term, "dictType": "SKILL"})
        assert offline.status_code == 503, "AI 断连不应提示词典同步成功"
        assert not any(d["canonicalTerm"] == term for d in c.get("/dict", headers=admin).json()["data"])
        verify_rejection_during_matching(c, hr, cand, role_id)
        stack.restart("ai")
        assert c.get("/bff/admin/overview", headers=admin).json()["data"]["partial"] is False
        assert c.post(f"/resumes/{role_id}/ai-diagnose", headers=cand).status_code == 200
        print("断连恢复通过：网关、搜索、JD、简历、漏斗、BFF、词典写入保护")
        new_user = c.post(
            "/auth/register",
            json=dict(
                username="qa" + uuid4().hex[:9], password="test-only", role="RECRUITER", realName="TEST-ONLY"
            ),
        ).json()["data"]
        new_hr = {"Authorization": "Bearer " + new_user["token"]}
        co = c.post(
            "/companies",
            headers=new_hr,
            json=dict(
                name="QA-" + uuid4().hex[:8],
                licenseNo=uuid4().hex[:14],
                industry="QA",
                city="北京",
                scale="10",
            ),
        ).json()["data"]
        audit = "/admin/companies/" + str(co["id"]) + "/audit"
        stack.stop("user")
        assert c.post(audit, headers=admin, json=dict(auditStatus="APPROVED")).status_code == 503
        assert c.get("/companies/mine", headers=new_hr).json()["data"][0]["auditStatus"] == "PENDING"
        stack.restart("user")
        assert c.post(audit, headers=admin, json=dict(auditStatus="APPROVED")).status_code == 200
        assert c.post("/auth/refresh", headers=new_hr).json()["data"]["user"]["companyId"] == co["id"]
        print("断连恢复通过：企业绑定失败回滚、重试及 JWT 刷新")


def verify_kafka_outage(stack):
    from kafka_checks import events

    with httpx.Client(base_url=HOST, trust_env=False, timeout=12) as c:
        cand = auth(c, "cand_demo")
        hr = auth(c, "hr_demo")
        job = c.post("/jobs", headers=hr, json=JOB).json()["data"]
        cv = c.post("/resumes", headers=cand, json=CV).json()["data"]
        app = c.post(
            "/applications",
            headers=cand,
            json=dict(jobId=job["id"], jobTitle=JOB["title"], resumeId=cv["id"]),
        ).json()["data"]
        aid = app["id"]
        path = f"/applications/{aid}/logs"
        for _ in range(60):
            if any(e["eventId"] == f"match-{aid}" for e in c.get(path, headers=cand).json()["data"]):
                break
            time.sleep(0.2)
        else:
            raise AssertionError("未能建立初始 Kafka 回调")
        stack.stop("application")
        event = "recover-" + uuid4().hex
        asyncio.run(
            events("application.submitted", [dict(eventId=event, applicationId=aid, jobTitle="恢复测试")])
        )
        time.sleep(7)  # 跨过 Kafka 自动提交间隔和 HTTP 短重试时间
        stack.restart("application")
        for _ in range(55):
            logs = c.get(path, headers=cand).json()["data"]
            if any(e["eventId"] == event for e in logs):
                print("投递服务停机后已自动恢复评分回调")
                return
            time.sleep(0.25)
        raise AssertionError("投递服务恢复后未收到已处理消息的回调")
