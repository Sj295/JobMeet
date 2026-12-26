#!/usr/bin/env python3
"""
职遇 JobMeet全链路实机端到端联调脚本：
穿透 API Gateway (8080) -> BFF (8081) -> 9大 Java 微服务 (8101-8109) -> Python 7大智能体 (8200) -> MySQL/Redis。
"""

import json
import os
import sys
import argparse
import uuid
import httpx

GATEWAY = os.getenv("E2E_GATEWAY", "http://127.0.0.1:8080")
TEST_COMPANY = "E2E-TEST"
TEST_PROFILE = "TEST-ONLY"
TEST_SKILLS = ["Python", "FastAPI", "LangGraph", "Kafka", "Redis"]
TEST_SUMMARY = "虚构联调样本。练习项目通过 Redis 缓存与 Kafka 异步任务优化检索，模拟延迟降低 20%。"


def assert_ok(resp: httpx.Response, label: str):
    if resp.status_code >= 400:
        raise AssertionError(f"[{label}] HTTP {resp.status_code}: {resp.text[:400]}")
    body = resp.json()
    if isinstance(body, dict) and "code" in body and body["code"] != 200:
        raise AssertionError(f"[{label}] Biz error {body}")
    return body


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--bailian", action="store_true", help="通过三端 Vite 代理验证真实百炼调用，禁止降级")
    parser.add_argument("--port-offset", type=int, default=0, help="隔离环境中三端 Vite 的端口偏移量，仅配合 --bailian 使用")
    args = parser.parse_args()
    live = args.bailian
    if args.port_offset and not live:
        parser.error("--port-offset 需要 --bailian")
    ports = {name: port + args.port_offset for name, port in (
        ("hr_demo", 5173), ("cand_demo", 5174), ("admin", 5175)
    )}
    sessions = {}

    def check_engine(label: str, response: dict, key: str = "engine"):
        if live and (response.get(key) != "llm" or response.get("degraded")):
            raise AssertionError(f"{label} 未返回真实模型结果，{key}={response.get(key)}")

    def route_frontend(request: httpx.Request):
        if not live:
            return
        if request.url.path == "/api/auth/login":
            port = ports[json.loads(request.content)["username"]]
        else:
            default = ports["cand_demo"] if request.url.path == "/api/jobs/search" else ports["admin"]
            port = sessions.get(request.headers.get("authorization"), default)
        request.url = request.url.copy_with(port=port)
        request.headers["host"] = request.url.netloc.decode()

    base = "http://127.0.0.1:8080" if live else GATEWAY
    with httpx.Client(base_url=base, timeout=60.0, trust_env=not live, event_hooks={"request": [route_frontend]}) as client:
        # 1. AI 服务健康检查（穿透 Gateway /api/ai/health -> Python /api/v1/health）
        health = assert_ok(client.get("/api/ai/health"), "AI Health")
        print(f"1. [PASS] Gateway -> Python AI Health: status={health['status']}, mode={health['mode']}, agents={len(health['agents'])}")

        if live:
            if (health["mode"] != "llm" or health["llmModel"] != "deepseek-v4.1-flash-1214"
                    or health["llmBaseUrl"].rstrip("/") != "https://dashscope.aliyuncs.com/compatible-mode/v1"
                    or not health["embeddingConfigured"]):
                raise AssertionError("请检查百炼地址、模型、密钥和 AI_FORCE_FALLBACK")
            before = assert_ok(client.get("/api/ai/metrics"), "Initial AI Metrics")

        # 2. 三端角色登录（验证 MySQL 种子数据 + BCrypt + Gateway JWT 鉴权透传）
        hr_login = assert_ok(client.post("/api/auth/login", json={"username": "hr_demo", "password": "123456"}), "HR Login")
        cand_login = assert_ok(client.post("/api/auth/login", json={"username": "cand_demo", "password": "123456"}), "Candidate Login")
        admin_login = assert_ok(client.post("/api/auth/login", json={"username": "admin", "password": "123456"}), "Admin Login")

        hr_headers = {"Authorization": f"Bearer {hr_login['data']['token']}"}
        cand_headers = {"Authorization": f"Bearer {cand_login['data']['token']}"}
        admin_headers = {"Authorization": f"Bearer {admin_login['data']['token']}"}

        for name, headers in (("hr_demo", hr_headers), ("cand_demo", cand_headers), ("admin", admin_headers)):
            sessions[headers["Authorization"]] = ports[name]

        # 未携带 Token 访问受保护接口应被 Gateway 拦截返回 401
        unauth = client.get("/api/users/me")
        assert unauth.status_code == 401, f"Expected 401 without token, got {unauth.status_code}"
        me = assert_ok(client.get("/api/users/me", headers=hr_headers), "HR /users/me")
        assert me["data"]["username"] == "hr_demo"
        print(f"2. [PASS] 三端登录 + Gateway JWT 鉴权拦截(401)与用户信息透传正常 ({me['data']['realName']})")

        # 3. 管理端：审核待认证企业 + 同步 Redis 意图词典
        audit_res = assert_ok(
            client.post("/api/admin/companies/2/audit", headers=admin_headers, json={
                "auditStatus": "APPROVED",
                "auditRemark": "E2E 实机联调资质核验通过",
                "riskLevel": "LOW"
            }),
            "Admin Audit Company"
        )
        assert audit_res["data"]["auditStatus"] == "APPROVED"

        dict_res = assert_ok(
            client.post("/api/dict", headers=admin_headers, json={
                "dictType": "SKILL",
                "canonicalTerm": "MCP",
                "synonyms": ["mcp", "model context protocol", "工具协议"],
                "weight": 1.3
            }),
            "Admin Sync Redis Dict"
        )
        assert dict_res["data"]["canonicalTerm"] == "MCP"
        print("3. [PASS] 管理端企业资质审核 + Redis 意图词典热同步 Python AI 缓存成功")

        # 4. 招聘端：调用 Agent #1 生成 JD + 能力画像 -> 发布新职位写入 MySQL
        jd_res = assert_ok(
            client.post("/api/jobs/ai-generate", headers=hr_headers, json={
                "title": "多智能体平台架构师",
                "companyName": TEST_COMPANY,
                "city": "北京",
                "experienceYears": "3-5年",
                "salaryMin": 30,
                "salaryMax": 50,
                "keywords": ["Python", "LangGraph", "MCP", "Spring Cloud Alibaba", "Kafka"],
                "extraRequirements": "具备高可用降级兜底与异步评分回调经验"
            }),
            "Agent #1 JD Generate"
        )
        check_engine("JD", jd_res["data"])
        jd_body = jd_res["data"]["data"]
        assert jd_body["description"].strip() and jd_body["requirements"].strip()
        job_create = assert_ok(
            client.post("/api/jobs", headers=hr_headers, json={
                "companyId": 1,
                "companyName": TEST_COMPANY,
                "title": f"多智能体平台架构师-{uuid.uuid4().hex[:4]}",
                "category": "AI/大模型",
                "city": "北京",
                "salaryMin": 30,
                "salaryMax": 50,
                "experienceYears": "3-5年",
                "education": "本科",
                "skills": jd_body["skills"],
                "description": jd_body["description"],
                "requirements": jd_body["requirements"],
                "aiPersona": jd_body["persona"],
                "headcount": 2
            }),
            "Create Job"
        )
        new_job = job_create["data"]
        print(f"4. [PASS] 招聘端 Agent #1 生成 JD({jd_res['data']['engine']}) 并发布新职位 #{new_job['id']} ({new_job['title']})")

        # 5. 应聘端：Agent #2 意图搜索 + Agent #3 在线简历 AI 诊断
        search_res = assert_ok(
            client.get("/api/jobs/search", params={"q": "北京 3年 Python LangGraph MCP 30k以上"}),
            "Agent #2 Intent Search"
        )
        assert search_res["data"]["total"] >= 1
        assert search_res["data"]["parsedIntent"]["city"] == "北京"
        assert "MCP" in search_res["data"]["parsedIntent"]["skills"]
        check_engine("搜索", search_res["data"]["parsedIntent"])
        assert any(item["job"]["id"] == new_job["id"] for item in search_res["data"]["items"])

        # 永远只诊断本次新建的无个人信息样本，不读取已有账号的简历内容。
        sample = assert_ok(client.post("/api/resumes", headers=cand_headers, json={
            "fullName": TEST_PROFILE, "targetRole": "测试平台工程师", "city": "北京",
            "experienceYears": 3, "education": "本科", "skills": TEST_SKILLS,
            "summary": TEST_SUMMARY, "rawText": TEST_SUMMARY,
        }), "Create Synthetic Sample")["data"]
        assert sample["fullName"] == TEST_PROFILE and sample["rawText"] == TEST_SUMMARY
        resume_id = sample["id"]
        diag_res = assert_ok(
            client.post(f"/api/resumes/{resume_id}/ai-diagnose", headers=cand_headers),
            "Agent #3 Resume Diagnose"
        )
        check_engine("简历诊断", diag_res["data"])
        diag_score = diag_res["data"]["data"]["diagnosis"]["score"]
        print(f"5. [PASS] 应聘端 Agent #2 意图搜索命中 {search_res['data']['total']} 岗(含新词 MCP) + Agent #3 简历诊断 {diag_score} 分")

        # 6. 应聘端幂等投递 -> 触发 Agent #4 人岗匹配 -> 校验幂等与状态机拦截
        idem_key = f"e2e-apply-{new_job['id']}"
        apply_payload = {
            "jobId": new_job["id"],
            "jobTitle": new_job["title"],
            "companyId": 1,
            "recruiterId": 1,
            "candidateId": 2,
            "candidateName": TEST_PROFILE,
            "resumeId": resume_id,
            "idempotencyKey": idem_key,
            "jobSkills": jd_body["skills"],
            "candidateSkills": TEST_SKILLS,
            "resumeSummary": TEST_SUMMARY,
            "candidateExperienceYears": 3
        }
        app1 = assert_ok(client.post("/api/applications", headers=cand_headers, json=apply_payload), "Submit Application")
        app2 = assert_ok(client.post("/api/applications", headers=cand_headers, json=apply_payload), "Idempotent Replay")
        app_id = app1["data"]["id"]
        assert app2["data"]["id"] == app_id, "Idempotency failed!"
        assert app1["data"]["status"] == "SCREENED"
        assert app1["data"]["matchScore"] is not None
        check_engine("人岗匹配", app1["data"], "matchEngine")

        # 验证非法状态跃迁 SCREENED -> HIRED 被状态机拦截 (409 / code 40901)
        bad_trans = client.post(
            f"/api/applications/{app_id}/transition",
            headers=hr_headers,
            json={"targetStatus": "HIRED", "remark": "非法跳步测试"}
        )
        assert bad_trans.status_code == 409 and bad_trans.json()["code"] == 40901
        print(f"6. [PASS] 幂等投递 #{app_id} + Agent #4 匹配得分 {app1['data']['matchScore']} + 状态机非法跳步拦截(40901)")

        # 7. 回程闭环：HR 邀约 AI 面试 -> 3 轮 AI 面试交互 + 追问 + 评估报告回调 -> HR 发 Offer -> 候选人接受
        assert_ok(client.post(f"/api/applications/{app_id}/transition", headers=hr_headers, json={"targetStatus": "INTERVIEW_INVITED", "remark": "发起AI面试"}), "Transition INVITED")
        iv = assert_ok(client.post("/api/interviews", headers=hr_headers, json={
            "applicationId": app_id,
            "jobId": new_job["id"],
            "jobTitle": new_job["title"],
            "companyId": 1,
            "candidateId": 2,
            "candidateName": TEST_PROFILE,
            "maxRounds": 3
        }), "Create AI Interview")["data"]
        iv_id = iv["id"]

        assert_ok(client.post(f"/api/applications/{app_id}/transition", headers=cand_headers, json={"targetStatus": "AI_INTERVIEWING", "remark": "进入AI面试房间"}), "Transition AI_INTERVIEWING")

        # Round 0 -> Opening
        t0 = assert_ok(client.post(f"/api/interviews/{iv_id}/turn", headers=cand_headers, json={}), "Interview Turn 0")
        assert t0["data"]["turn"]["question"]
        # Round 1 -> Short answer (trigger follow-up)
        t1 = assert_ok(client.post(f"/api/interviews/{iv_id}/turn", headers=cand_headers, json={"answer": "做过AI项目"}), "Interview Turn 1")
        assert t1["data"]["turn"]["isFollowUp"] is True
        # Round 2 -> Detailed answer
        t2 = assert_ok(client.post(f"/api/interviews/{iv_id}/turn", headers=cand_headers, json={
            "answer": "通过 Redis 词典归一化与 Elasticsearch dense_vector 混合检索，并配置 15s 超时隔离和确定性兜底引擎。"
        }), "Interview Turn 2")
        # Round 3 -> Finalize & score callback
        t3 = assert_ok(client.post(f"/api/interviews/{iv_id}/turn", headers=cand_headers, json={
            "answer": "采用 Kafka 异步解耦投递匹配与面试评分回调，利用 eventId 唯一索引实现全链路幂等，结合状态机防止非法跃迁。"
        }), "Interview Turn 3")
        assert t3["data"]["session"]["status"] == "COMPLETED"
        assert t3["data"]["session"]["overallScore"] is not None
        for index, resp in enumerate((t0, t1, t2, t3)):
            check_engine(f"面试轮次 {index}", resp["data"])
        check_engine("面试报告", t3["data"]["session"], "scoreEngine")
        if live:
            assert t3["data"]["session"]["callbackEventId"] == f"interview-score-{iv_id}-r3"

        assert_ok(client.post(f"/api/applications/{app_id}/transition", headers=cand_headers, json={"targetStatus": "EVALUATED", "remark": "AI面试评估报告已生成"}), "Transition EVALUATED")
        offer = assert_ok(client.post("/api/offers", headers=hr_headers, json={
            "applicationId": app_id,
            "interviewId": iv_id,
            "jobId": new_job["id"],
            "jobTitle": new_job["title"],
            "companyId": 1,
            "companyName": TEST_COMPANY,
            "candidateId": 2,
            "candidateName": TEST_PROFILE,
            "salaryMonthlyK": 36,
            "monthsPerYear": 15
        }), "Send Offer")["data"]
        assert_ok(client.post(f"/api/applications/{app_id}/transition", headers=hr_headers, json={"targetStatus": "OFFER_SENT", "remark": "Offer已发送"}), "Transition OFFER_SENT")
        acc = assert_ok(client.post(f"/api/offers/{offer['id']}/respond", headers=cand_headers, json={"action": "ACCEPT"}), "Accept Offer")["data"]
        assert acc["status"] == "ACCEPTED"
        assert_ok(client.post(f"/api/applications/{app_id}/transition", headers=cand_headers, json={"targetStatus": "HIRED", "remark": "接受Offer完成入职结案"}), "Transition HIRED")
        print(f"7. [PASS] AI 面试 #{iv_id} 多轮追问与评估({t3['data']['session']['overallScore']}分/{t3['data']['session']['recommendation']}) -> Offer #{offer['id']} 发放与入职结案(HIRED)")

        # 8. Agent #6 智能问答 + Agent #7 招聘漏斗预测 + BFF 三端聚合接口 + 招聘会与通知
        qa = assert_ok(client.post("/api/ai/qa/chat", headers=hr_headers, json={"role": "RECRUITER", "question": "AI面试评分怎么查看？"}), "Agent #6 QA")
        assert qa["data"]["answer"]
        check_engine("问答", qa)

        forecast = assert_ok(client.post("/api/analytics/ai-forecast", headers=hr_headers, json={
            "companyId": 1, "companyName": TEST_COMPANY, "openHeadcount": 5,
            "funnel": {"jobViews": 500, "applicationsCount": 55, "screenedCount": 31,
                       "interviewsCount": 20, "offersCount": 7, "hiredCount": 4},
        }), "Agent #7 Forecast")
        assert forecast["data"]["data"]["predictedFillDays"] >= 5
        check_engine("招聘预测", forecast["data"])

        bff_hr = assert_ok(client.get("/api/bff/recruiter/dashboard", headers=hr_headers), "BFF Recruiter")
        bff_cand = assert_ok(client.get("/api/bff/candidate/workspace", headers=cand_headers), "BFF Candidate")
        bff_admin = assert_ok(client.get("/api/bff/admin/overview", headers=admin_headers), "BFF Admin")
        for role, response in (("招聘端", bff_hr), ("求职端", bff_cand), ("管理端", bff_admin)):
            if response["data"].get("partial"):
                raise AssertionError(f"{role}的聚合接口未加载完整数据")
        assert len(bff_hr["data"]["jobs"]) >= 3
        assert len(bff_cand["data"]["offers"]) >= 1
        assert bff_admin["data"]["aiHealth"]["status"] == "UP"

        ai_metrics = assert_ok(client.get("/api/ai/metrics"), "AI Metrics")
        if live:
            delta = {key: ai_metrics[key] - before[key] for key in (
                "llmCalls", "fallbackCalls", "errorCalls", "embeddingCalls", "embeddingErrors", "embeddingFallbacks",
                "inputTokens", "outputTokens"
            )}
            print(f"百炼 {health['llmModel']} 本轮增量 {delta}")
            for agent in ("jd", "intent_search", "resume", "matching", "interview", "qa", "analytics"):
                key = agent + "_agent"
                count = ai_metrics["agents"].get(key, {}).get("calls", 0) - before["agents"].get(key, {}).get("calls", 0)
                if count < (4 if agent == "interview" else 1):
                    raise AssertionError(f"{key} 实际调用不足: {count}")
            if ai_metrics.get("lastResponseModel") != health["llmModel"]:
                raise AssertionError(f"响应模型和配置不一致，响应模型为 {ai_metrics.get('lastResponseModel')}")
            if (delta["llmCalls"] < 10 or delta["embeddingCalls"] < 2
                    or min(delta["inputTokens"], delta["outputTokens"]) <= 0
                    or any(delta[k] for k in ("fallbackCalls", "errorCalls", "embeddingErrors", "embeddingFallbacks"))):
                raise AssertionError("本轮存在降级、错误或缺失的模型调用")
        print(
            f"8. [PASS] Agent #6 QA + Agent #7 预测({forecast['data']['data']['predictedFillDays']}天) + "
            f"三端 BFF 聚合 + AI监控累计 {ai_metrics['totalCalls']} 次调用 "
            f"(llm={ai_metrics['llmCalls']}, fallback={ai_metrics['fallbackCalls']}, error={ai_metrics['errorCalls']})"
        )
        print("\n✅ 职遇 JobMeet全链路实机端到端联调 8/8 全部通过！")
    return 0


if __name__ == "__main__":
    sys.exit(main())
