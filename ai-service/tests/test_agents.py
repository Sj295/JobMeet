import pytest
from httpx import ASGITransport, AsyncClient

from app.core.config import get_settings
from app.main import app


@pytest.fixture(autouse=True)
def _force_deterministic_fallback(monkeypatch: pytest.MonkeyPatch):
    from app.core.redis_dict import dict_service

    # 单测只使用内存词典，不访问或修改正在运行的开发实例。
    monkeypatch.setattr(dict_service, "_ensure_redis", lambda: None)
    monkeypatch.setattr(dict_service, "_redis", None)
    monkeypatch.setenv("AI_FORCE_FALLBACK", "true")
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


@pytest.fixture
async def client():
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as ac:
        yield ac


async def test_health_and_dict(client: AsyncClient):
    resp = await client.get("/api/v1/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "UP"
    assert len(body["agents"]) == 7

    dict_resp = await client.get("/api/v1/dict")
    assert dict_resp.status_code == 200
    assert "Java" in dict_resp.json()["SKILL"]


async def test_agent_1_jd_generate(client: AsyncClient):
    resp = await client.post(
        "/api/v1/jd/generate",
        json={
            "title": "AI应用与智能体开发工程师",
            "companyName": "星云智创",
            "city": "北京",
            "experienceYears": "3-5年",
            "salaryMin": 25,
            "salaryMax": 40,
            "keywords": ["Python", "LangGraph", "FastAPI"],
            "extraRequirements": "熟悉 Kafka 异步回调",
        },
    )
    assert resp.status_code == 200
    data = resp.json()
    assert data["data"]["title"] == "AI应用与智能体开发工程师"
    assert "Python" in data["data"]["skills"]
    assert data["data"]["persona"]["skillWeight"] == 0.5
    assert "compliance_guard" in data["traceNodes"]


async def test_agent_2_intent_search(client: AsyncClient):
    resp = await client.post(
        "/api/v1/search/intent",
        json={"query": "北京 3年 Java 转 AI 智能体 25k以上", "candidateSkills": ["Redis"]},
    )
    assert resp.status_code == 200
    parsed = resp.json()["data"]
    assert parsed["city"] == "北京"
    assert parsed["salaryMin"] == 25
    assert "Java" in parsed["skills"]
    assert "Agent" in parsed["skills"]
    assert len(parsed["queryVector"]) == 64


@pytest.mark.parametrize(("text", "low", "high"), [
    ("帝都 2.5万元以上", 25, None),
    ("北京 9万以上", 90, None),
    ("上海 2-3.5万", 20, 35),
    ("南京 12000元以内", None, 12),
    ("月薪 6000-12000元", 6, 12),
    ("北京 3万-20K", 20, 30),
    ("3-5年 Docker/K8s", None, None),
])
async def test_monthly_salary_units(client, text, low, high):
    response = await client.post("/api/v1/search/intent", json={"query": text})
    parsed = response.json()["data"]
    assert (parsed["salaryMin"], parsed["salaryMax"]) == (low, high)
    assert parsed["esFilterHint"].get("salaryMinGte") == low
    assert parsed["esFilterHint"].get("salaryMaxLte") == high


async def test_model_score_and_default_summary_agree(client, monkeypatch):
    from app.agents import matching_agent

    async def without_summary(**kwargs):
        return matching_agent._MatchLLMOutput(
            overallScore=51.2, skillScore=50, experienceScore=55, educationScore=70,
            recommendation="STRONG_RECOMMEND", summary=" ",
        ), "llm"

    monkeypatch.setattr(matching_agent, "invoke_llm_json", without_summary)
    resp = await client.post("/api/v1/match/evaluate", json={"jobTitle": "开发", "jobSkills": ["Java"]})
    data = resp.json()["data"]
    assert data["recommendation"] == "NOT_RECOMMEND"
    assert "51.2" in data["summary"] and "暂不推荐" in data["summary"]


async def test_qa_citations_are_retrieved_and_in_scope(client, monkeypatch):
    from app.agents import qa_agent

    async def with_invalid_citations(**kwargs):
        return qa_agent._QALLMOutput(
            answer="可以查看面试报告。",
            citedSources=["管理端企业风控与词典治理", "不存在的手册", "AI 面试流程与评估报告", "AI 面试流程与评估报告", "Offer 与入职闭环"],
        ), "llm"

    monkeypatch.setattr(qa_agent, "invoke_llm_json", with_invalid_citations)
    resp = await client.post("/api/v1/qa/chat", json={"question": "如何查看面试报告？"})
    assert resp.json()["data"]["citedSources"] == ["AI 面试流程与评估报告"]


async def test_rule_answer_uses_an_offer_source(client):
    resp = await client.post("/api/v1/qa/chat", json={"question": "我怎么接受 Offer？"})
    answer = resp.json()["data"]
    assert "接受或婉拒" in answer["answer"]
    assert answer["citedSources"] == ["Offer 与入职闭环"]


async def test_city_alias_does_not_erase_other_search_terms(client):
    resp = await client.post("/api/v1/search/intent", json={"query": "SH shell CI/CD"})
    data = resp.json()["data"]
    assert data["city"] == "上海"
    assert data["queryWithoutCity"] == "shell CI/CD"


async def test_agent_3_resume_parse(client: AsyncClient):
    resp = await client.post(
        "/api/v1/resume/parse",
        json={
            "rawText": "林知远 4年经验 北京 本科 13800138002 lin@example.com 精通 Java Spring Cloud Python FastAPI LangGraph Redis Kafka，主导 AI 检索优化使 P99 延迟降低 42%。",
            "targetRole": "AI应用与智能体开发工程师",
        },
    )
    assert resp.status_code == 200
    data = resp.json()["data"]
    assert data["fullName"] == "林知远"
    assert data["experienceYears"] == 4
    assert data["phone"] == "13800138002"
    assert data["diagnosis"]["score"] >= 80


async def test_agent_4_matching_evaluate(client: AsyncClient):
    resp = await client.post(
        "/api/v1/match/evaluate",
        json={
            "jobTitle": "AI应用与智能体开发工程师",
            "jobCity": "北京",
            "jobExperience": "3-5年",
            "jobSkills": ["Python", "LangGraph", "FastAPI", "Redis", "Kafka"],
            "candidateName": "林知远",
            "candidateCity": "北京",
            "candidateExperienceYears": 4,
            "candidateEducation": "本科",
            "candidateSkills": ["Python", "LangGraph", "FastAPI", "Redis", "Java"],
            "resumeSummary": "4年微服务与 LangGraph 多智能体生产落地经验",
        },
    )
    assert resp.status_code == 200
    data = resp.json()["data"]
    assert data["overallScore"] >= 75
    assert "Python" in data["matchedSkills"]
    assert "Kafka" in data["missingSkills"]


async def test_agent_5_interview_lifecycle(client: AsyncClient):
    # Round 0 -> Opening
    r0 = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 1001,
            "jobTitle": "AI应用与智能体开发工程师",
            "jobSkills": ["Python", "LangGraph", "Kafka"],
            "candidateName": "林知远",
            "currentStage": "OPENING",
            "currentRound": 0,
            "maxRounds": 3,
            "history": [],
        },
    )
    assert r0.status_code == 200
    d0 = r0.json()["data"]
    assert d0["isCompleted"] is False
    assert d0["nextRound"] == 1
    assert d0["question"]

    # Round 1 -> Short answer triggers follow-up
    r1 = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 1001,
            "jobTitle": "AI应用与智能体开发工程师",
            "jobSkills": ["Python", "LangGraph", "Kafka"],
            "candidateName": "林知远",
            "currentStage": "OPENING",
            "currentRound": 1,
            "maxRounds": 3,
            "history": [{"role": "interviewer", "stage": "OPENING", "content": d0["question"]}],
            "candidateAnswer": "我做过AI项目",
        },
    )
    assert r1.status_code == 200
    d1 = r1.json()["data"]
    assert d1["isFollowUp"] is True
    assert d1["nextRound"] == 2

    # Final round -> Generates structured evaluation report
    r_final = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 1001,
            "jobTitle": "AI应用与智能体开发工程师",
            "jobSkills": ["Python", "LangGraph", "Kafka"],
            "candidateName": "林知远",
            "currentStage": "ARCHITECTURE",
            "currentRound": 3,
            "maxRounds": 3,
            "history": [
                {"role": "candidate", "stage": "OPENING", "content": "介绍项目", "score": 82},
                {"role": "candidate", "stage": "FUNDAMENTALS", "content": "讲解LangGraph", "score": 85},
            ],
            "candidateAnswer": "通过 Kafka 异步解耦人岗匹配与评分回调，使用 eventId 实现幂等消费，并在 LLM 超时 15s 时自动降级到规则权重兜底引擎，确保系统高可用。",
        },
    )
    assert r_final.status_code == 200
    df = r_final.json()["data"]
    assert df["isCompleted"] is True
    assert df["report"] is not None
    assert df["report"]["overallScore"] >= 70


async def test_agent_6_qa_and_agent_7_analytics(client: AsyncClient):
    qa = await client.post(
        "/api/v1/qa/chat",
        json={"role": "RECRUITER", "question": "AI面试评分怎么查看？"},
    )
    assert qa.status_code == 200
    assert "评估报告" in qa.json()["data"]["answer"]

    ana = await client.post(
        "/api/v1/analytics/forecast",
        json={
            "companyName": "星云智创",
            "openHeadcount": 5,
            "funnel": {
                "jobViews": 500,
                "applicationsCount": 100,
                "screenedCount": 60,
                "interviewsCount": 35,
                "offersCount": 10,
                "hiredCount": 7,
                "avgMatchScore": 84.5,
                "aiCallsTotal": 200,
                "aiFallbackCount": 4,
            },
        },
    )
    assert ana.status_code == 200
    ad = ana.json()["data"]
    assert ad["applyRate"] == 20.0
    assert ad["screenPassRate"] == 60.0
    assert ad["predictedFillDays"] >= 5

    metrics = await client.get("/api/v1/metrics")
    assert metrics.status_code == 200
    assert metrics.json()["agents"]["qa_agent"]["calls"] >= 1
    assert metrics.json()["agents"]["analytics_agent"]["calls"] >= 1


async def test_dict_word_boundary_and_salary_range_regression(client: AsyncClient):
    # 短缩写词（es/sh/bj/cd/py/java）不应在无关英文单词中误匹配
    resp = await client.post(
        "/api/v1/search/intent",
        json={"query": "bash shell object ci/cd javascript rest services 25k-40k"},
    )
    assert resp.status_code == 200
    parsed = resp.json()["data"]
    assert parsed["city"] is None
    assert "Java" not in parsed["skills"]
    assert "Elasticsearch" not in parsed["skills"]
    assert "Python" not in parsed["skills"]
    assert parsed["salaryMin"] == 25
    assert parsed["salaryMax"] == 40


async def test_interview_5_rounds_no_duplicate_question_and_ssrf_blocked(client: AsyncClient):
    # 5 轮完整详细回答不应在第 4 轮重复第 3 轮问题
    history = []
    stage = "OPENING"
    seen_questions = set()
    for rnd in range(0, 5):
        payload = {
            "interviewId": 2002,
            "jobTitle": "AI应用与智能体开发工程师",
            "jobSkills": ["Python", "LangGraph", "Kafka", "Redis"],
            "candidateName": "测试候选人",
            "currentStage": stage,
            "currentRound": rnd,
            "maxRounds": 5,
            "history": history,
            "candidateAnswer": None if rnd == 0 else (
                f"第{rnd}轮详细实践回答：在生产环境中使用 LangGraph、Kafka 异步解耦、Redis 幂等锁与超时降级兜底，将 P99 延迟降低了 40%，确保高可用。"
            ),
        }
        r = await client.post("/api/v1/interview/turn", json=payload)
        assert r.status_code == 200
        d = r.json()["data"]
        if d["question"]:
            assert d["question"] not in seen_questions
            seen_questions.add(d["question"])
            history.append({"role": "interviewer", "stage": d["nextStage"], "content": d["question"]})
        stage = d["nextStage"]

    # 恶意外部 callbackUrl 必须被白名单拦截，不得泄露内部回调凭证
    ssrf_resp = await client.post(
        "/api/v1/match/evaluate",
        json={
            "applicationId": 999,
            "callbackUrl": "https://evil.example.com/internal/steal",
            "jobTitle": "后端工程师",
            "jobSkills": ["Java"],
            "candidateSkills": ["Java"],
        },
    )
    assert ssrf_resp.status_code == 200
    assert ssrf_resp.json()["callbackDelivered"] is False


async def test_admin_qa_and_file_upload_error_handling(client: AsyncClient):
    admin_qa = await client.post(
        "/api/v1/qa/chat",
        json={"role": "ADMIN", "question": "Redis 词典怎么维护？"},
    )
    assert admin_qa.status_code == 200
    assert admin_qa.json()["data"]["intentCategory"] == "ADMIN_DICTIONARY"

    bad_pdf = await client.post(
        "/api/v1/resume/parse-file",
        files={"file": ("broken.pdf", b"not-a-valid-pdf-binary", "application/pdf")},
        data={"targetRole": "后端工程师"},
    )
    assert bad_pdf.status_code == 400

    bad_dict = await client.post(
        "/api/v1/dict",
        json={"dictType": "INVALID", "canonicalTerm": "X", "synonyms": ["x"]},
    )
    assert bad_dict.status_code == 400


async def test_slash_skills_calendar_years_and_multiline_resume_regression(client: AsyncClient):
    # 斜杠分隔的技能（Java/Python、Docker/K8s）必须正常匹配，而 2026年校招不应被误解析为工作年限
    search_resp = await client.post(
        "/api/v1/search/intent",
        json={"query": "2026年校招 北京 Java/Python Docker/K8s ci/cd"},
    )
    assert search_resp.status_code == 200
    parsed = search_resp.json()["data"]
    assert parsed["city"] == "北京"
    assert "Java" in parsed["skills"]
    assert "Python" in parsed["skills"]
    assert "Docker" in parsed["skills"]
    assert parsed["experienceYears"] is None

    # 多行简历标题 + 年份区间不应把 2021年 解析为 21 年工作经验
    resume_resp = await client.post(
        "/api/v1/resume/parse",
        json={
            "rawText": "个人简历\n姓名：张伟\n2021年-2025年 某科技公司，3年后端开发经验，北京 本科，精通 Java/Python 与 Redis/Kafka。",
            "targetRole": "Java微服务开发工程师",
        },
    )
    assert resume_resp.status_code == 200
    rdata = resume_resp.json()["data"]
    assert rdata["fullName"] == "张伟"
    assert rdata["experienceYears"] == 3
    assert "Java" in rdata["skills"]
    assert "Python" in rdata["skills"]


async def test_matching_dedup_and_internal_callback_auth_guard(client: AsyncClient):
    # 大小写和同义词命中不应重复计数，且已命中技能不应同时出现在 missingSkills
    match_resp = await client.post(
        "/api/v1/match/evaluate",
        json={
            "applicationId": 888,
            "callbackUrl": "http://127.0.0.1:8105/internal/applications/888/match-callback",
            "jobTitle": "后端工程师",
            "jobSkills": ["python", "Spring Boot", "Kafka"],
            "candidateSkills": ["python"],
            "resumeSummary": "熟悉 Python 和 Java 微服务开发",
        },
    )
    assert match_resp.status_code == 200
    body = match_resp.json()
    # 未携带合法 X-Internal-Token 时，即使 callbackUrl 指向内网白名单也必须拦截，防止外部借网关伪造回调
    assert body["callbackDelivered"] is False
    assert "callback:unauthorized" in body["traceNodes"]
    mdata = body["data"]
    assert [s.lower() for s in mdata["matchedSkills"]].count("python") == 1
    assert "python" not in mdata["missingSkills"]
    assert "Spring Boot" not in mdata["missingSkills"]
    assert "Kafka" in mdata["missingSkills"]


async def test_docx_table_upload_binary_reject_and_interview_stage_progression(client: AsyncClient):
    from io import BytesIO
    from docx import Document

    buf = BytesIO()
    doc = Document()
    table = doc.add_table(rows=2, cols=2)
    table.cell(0, 0).text = "姓名：李明"
    table.cell(0, 1).text = "北京 4年经验 本科"
    table.cell(1, 0).text = "核心技能"
    table.cell(1, 1).text = "Java/Python LangGraph Redis Kafka 延迟降低 35%"
    doc.save(buf)

    ok_docx = await client.post(
        "/api/v1/resume/parse-file",
        files={"file": ("resume.docx", buf.getvalue(), "application/vnd.openxmlformats-officedocument.wordprocessingml.document")},
        data={"targetRole": "AI应用与智能体开发工程师"},
    )
    assert ok_docx.status_code == 200
    assert ok_docx.json()["data"]["fullName"] == "李明"

    bad_ext = await client.post(
        "/api/v1/resume/parse-file",
        files={"file": ("avatar.png", b"\x89PNG\r\n\x1a\nfakeimagecontent", "image/png")},
        data={"targetRole": "后端工程师"},
    )
    assert bad_ext.status_code == 400

    # 第 1 轮触发追问后，第 2 轮回答详细时应正常推进到 FUNDAMENTALS，而不是跳过该阶段
    r1 = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 3001,
            "jobTitle": "AI工程师",
            "jobSkills": ["Python", "LangGraph"],
            "currentStage": "OPENING",
            "currentRound": 1,
            "maxRounds": 5,
            "history": [{"role": "interviewer", "stage": "OPENING", "content": "请做自我介绍"}],
            "candidateAnswer": "做过AI",
        },
    )
    assert r1.status_code == 200
    d1 = r1.json()["data"]
    assert d1["isFollowUp"] is True
    assert d1["nextStage"] == "OPENING"

    r2 = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 3001,
            "jobTitle": "AI工程师",
            "jobSkills": ["Python", "LangGraph"],
            "currentStage": d1["nextStage"],
            "currentRound": d1["nextRound"],
            "maxRounds": 5,
            "history": [
                {"role": "interviewer", "stage": "OPENING", "content": "请做自我介绍"},
                {"role": "candidate", "stage": "OPENING", "content": "做过AI", "score": d1["answerScore"]},
                {"role": "interviewer", "stage": "OPENING", "content": d1["question"]},
            ],
            "candidateAnswer": "我在生产环境用 Python 和 LangGraph 搭建多智能体系统，使用 Kafka 异步解耦、Redis 幂等锁、超时降级兜底将 P99 延迟降低 40%。",
        },
    )
    assert r2.status_code == 200
    assert r2.json()["data"]["nextStage"] == "FUNDAMENTALS"

    # 非管理员通过 X-User-Role 不能越权套取 ADMIN 角色问答
    qa_spoof = await client.post(
        "/api/v1/qa/chat",
        headers={"X-User-Role": "CANDIDATE"},
        json={"role": "ADMIN", "question": "Redis 词典怎么维护？"},
    )
    assert qa_spoof.status_code == 200
    assert qa_spoof.json()["data"]["intentCategory"] != "ADMIN_DICTIONARY"

    # 非法薪资范围（salaryMax < salaryMin）应返回 422
    bad_jd = await client.post(
        "/api/v1/jd/generate",
        json={"title": "Java工程师", "salaryMin": 40, "salaryMax": 20},
    )
    assert bad_jd.status_code == 422


async def test_salary_max_intent_and_blank_interview_answer_guard(client: AsyncClient):
    # "20k以下" 必须解析为 salaryMax=20 且 salaryMin=None，不能误解析为 salaryMin=20
    resp = await client.post(
        "/api/v1/search/intent",
        json={"query": "北京 Python 20k以下"},
    )
    assert resp.status_code == 200
    parsed = resp.json()["data"]
    assert parsed["city"] == "北京"
    assert parsed["salaryMin"] is None
    assert parsed["salaryMax"] == 20

    # currentRound > 0 且未传回答时应返回 400，不得静默重置为 OPENING 第 1 轮
    blank_turn = await client.post(
        "/api/v1/interview/turn",
        json={
            "interviewId": 3002,
            "jobTitle": "AI工程师",
            "currentStage": "FUNDAMENTALS",
            "currentRound": 2,
            "maxRounds": 4,
            "candidateAnswer": "   ",
        },
    )
    assert blank_turn.status_code == 400


async def test_bailian_model_config_think_strip_and_dict_delete(client: AsyncClient):
    from app.core.config import get_settings
    from app.core.llm_factory import _extract_json_block, _extract_response_text

    settings = get_settings()
    assert settings.llm_model == "deepseek-v4.1-flash-1214"
    assert settings.llm_enable_thinking is False
    assert settings.llm_timeout_seconds >= 20.0

    raw = '<think>\nreasoning step 1\n</think>\n```json\n{"city": "北京", "skills": ["Python"]}\n```'
    cleaned = _extract_response_text(raw)
    assert "<think>" not in cleaned
    assert _extract_json_block(cleaned) == {"city": "北京", "skills": ["Python"]}

    add_res = await client.post(
        "/api/v1/dict",
        json={"dictType": "SKILL", "canonicalTerm": "TempSkill", "synonyms": ["tempskill"]},
    )
    assert add_res.status_code == 200
    assert "TempSkill" in (await client.get("/api/v1/dict")).json()["SKILL"]

    del_res = await client.post(
        "/api/v1/dict/delete",
        json={"dictType": "SKILL", "canonicalTerm": "TempSkill"},
    )
    assert del_res.status_code == 200
    assert del_res.json()["removed"] is True
    assert "TempSkill" not in (await client.get("/api/v1/dict")).json()["SKILL"]


async def test_llm_json_coercion_and_unclosed_think():
    from app.core.llm_factory import _extract_json_block, _extract_response_text, _normalize_payload_for_schema
    from app.schemas.contracts import MatchEvaluationResult

    # 未闭合 <think> 推理块与前导说明文本应被清理
    unclosed = '{"data": {"overallScore": "88.6分", "skillScore": 90, "experienceScore": 85, "educationScore": 92, "vectorSimilarity": 78, "matchedSkills": "Python\\nLangGraph", "missingSkills": null, "strengths": ["匹配度高"], "gaps": [], "recommendation": "强烈推荐", "summary": ["综合表现优秀", "建议推进"]}}\n<think>truncated'
    cleaned = _extract_response_text(unclosed)
    raw = _extract_json_block(cleaned)
    norm = _normalize_payload_for_schema(raw, MatchEvaluationResult)
    validated = MatchEvaluationResult.model_validate(norm)
    assert validated.overallScore == 88.6
    assert validated.vectorSimilarity == 0.78
    assert validated.matchedSkills == ["Python", "LangGraph"]
    assert validated.missingSkills == []
    assert validated.recommendation == "STRONG_RECOMMEND"
    assert "综合表现优秀" in validated.summary


async def test_zero_denominator_analytics_gbk_upload_and_salary_max_hint(client: AsyncClient):
    # 0 浏览/0 投递时不应误报"转化率偏低（0.0%）"
    ana = await client.post(
        "/api/v1/analytics/forecast",
        json={
            "companyName": "新入驻企业",
            "openHeadcount": 3,
            "funnel": {
                "jobViews": 0,
                "applicationsCount": 0,
                "screenedCount": 0,
                "interviewsCount": 0,
                "offersCount": 0,
                "hiredCount": 0,
            },
        },
    )
    assert ana.status_code == 200
    assert all("偏低（0.0%）" not in b for b in ana.json()["data"]["bottlenecks"])

    # salaryMax 应写入 esFilterHint.salaryMaxLte
    s = await client.post("/api/v1/search/intent", json={"query": "北京 Python 20k以下"})
    assert s.status_code == 200
    assert s.json()["data"]["esFilterHint"].get("salaryMaxLte") == 20

    # GBK 编码中文简历上传应正常解码，不丢中文字符
    gbk_bytes = "姓名：陈思远\n北京 5年经验 硕士 精通 Go Kubernetes Docker Redis，推动吞吐提升 60%。".encode("gb18030")
    up = await client.post(
        "/api/v1/resume/parse-file",
        files={"file": ("resume_gbk.txt", gbk_bytes, "text/plain")},
        data={"targetRole": "云原生后端工程师"},
    )
    assert up.status_code == 200
    assert up.json()["data"]["fullName"] == "陈思远"
    assert "陈思远" in (up.json()["data"]["rawText"] or "")


async def test_embed_texts_blank_input_and_non_java_resume_no_contamination(monkeypatch: pytest.MonkeyPatch, client: AsyncClient):
    from app.agents import resume_agent
    from app.core.embeddings import embed_texts
    from app.schemas.contracts import ResumeDiagnosis

    vecs, eng = await embed_texts(["", "   ", "Python LangGraph"])
    assert len(vecs) == 3
    assert len(vecs[0]) == len(vecs[2]) == 64
    assert eng == "fallback"

    async def _fake_llm(*_args, **_kwargs):
        return (
            resume_agent._ResumeLLMOutput(
                fullName="周明",
                city="上海市",
                experienceYears=5,
                education="硕士",
                skills=["产品规划", "B端增长", "数据分析"],
                summary="5年B端产品经理经验，主导核心转化率提升 35%。",
                diagnosis=ResumeDiagnosis(
                    score=86,
                    strengths=["量化成果突出"],
                    issues=["可补充竞品分析"],
                    suggestions=["突出 AI 产品商业化闭环"],
                ),
            ),
            "llm",
        )

    monkeypatch.setattr(resume_agent, "invoke_llm_json", _fake_llm)
    resp = await client.post(
        "/api/v1/resume/parse",
        json={"rawText": "周明 5年 B端产品经理 硕士 上海 主导转化率提升 35%", "targetRole": "AI产品经理"},
    )
    assert resp.status_code == 200
    data = resp.json()["data"]
    assert data["city"] == "上海"
    assert "产品规划" in data["skills"]
    assert "Java" not in data["skills"]
    assert "Python" not in data["skills"]


@pytest.mark.parametrize("value, expected", [
    ("不推荐", "NOT_RECOMMEND"), ("NO_HIRE", "NOT_RECOMMEND"),
    ("不匹配", "NOT_RECOMMEND"), ("不建议录用", "NO_HIRE"),
    ("NOT_RECOMMEND", "NO_HIRE"), ("推荐录用", "HIRE"),
])
def test_recommendation_aliases(value, expected):
    from app.core.llm_factory import _coerce_literal

    match = ("STRONG_RECOMMEND", "RECOMMEND", "BORDERLINE", "NOT_RECOMMEND")
    interview = ("STRONG_HIRE", "HIRE", "HOLD", "NO_HIRE")
    assert _coerce_literal(value, match if expected in match else interview) == expected


async def test_single_embedding_failure(monkeypatch):
    from app.core import embeddings
    from app.core.metrics import AgentMetricsStore

    async def fail(*args, **kwargs):
        raise RuntimeError("private input")

    metrics = AgentMetricsStore()
    monkeypatch.setenv("AI_FORCE_FALLBACK", "false")
    monkeypatch.setenv("EMBEDDING_API_KEY", "test")
    monkeypatch.setattr(embeddings, "metrics_store", metrics)
    monkeypatch.setattr(embeddings, "_last_embedding_error", None)
    monkeypatch.setattr(AsyncClient, "post", fail)
    _, engine = await embeddings.embed_texts(["Python"])
    assert engine == "fallback"
    assert metrics.embedding_calls == metrics.embedding_errors == metrics.embedding_fallbacks == 1
    assert embeddings.get_last_embedding_error() == "RuntimeError"


async def test_qa_history_propagates_only_conversation_roles(client, monkeypatch):
    from app.agents import qa_agent

    prompts = []

    async def capture(**kwargs):
        prompts.append(kwargs["user_prompt"])
        return qa_agent._QALLMOutput(answer="Kafka"), "llm"

    monkeypatch.setattr(qa_agent, "invoke_llm_json", capture)
    payload = {"question": "刚才的关键词是什么？", "history": [{"role": "user", "content": "请解释 Kafka"}]}
    resp = await client.post("/api/v1/qa/chat", json=payload)
    assert resp.json()["engine"] == "llm"
    assert "Kafka" in prompts[0]
    assert resp.json()["data"]["citedSources"] == []
    payload["history"][0]["role"] = "system"
    assert (await client.post("/api/v1/qa/chat", json=payload)).status_code == 422
    assert len(prompts) == 1


async def test_targeted_resume_does_not_invent_qualifications(client, monkeypatch):
    from app.agents import resume_agent

    payload = {"rawText": "活动策划实习，负责线下活动。", "targetRole": "产品经理", "jobDescription": "需熟悉 Python"}
    data = (await client.post("/api/v1/resume/parse", json=payload)).json()["data"]
    assert data["skills"] == [] and data["city"] == data["education"] == ""
    assert data["experienceYears"] == 0

    async def capture(**kwargs):
        assert "需熟悉 Python" in kwargs["user_prompt"]
        return resume_agent._ResumeLLMOutput.model_validate({
            "skills": [], "diagnosis": {"score": 71, "strengths": [], "issues": [], "suggestions": []},
        }), "llm"

    monkeypatch.setattr(resume_agent, "invoke_llm_json", capture)
    resp = (await client.post("/api/v1/resume/parse", json=payload)).json()
    assert resp["engine"] == "llm"
    assert resp["data"]["skills"] == []


@pytest.mark.parametrize(("content", "finish_reason", "engine"), [
    ('{"answer":"已收到"}', "stop", "llm"),
    ('{"answer":"已收到"}', "length", "fallback"),
    ('{"answer":null}', "stop", "fallback"),
    ('{"unrelated":true}', "stop", "fallback"),
])
async def test_bailian_output_validation_and_usage(monkeypatch, content, finish_reason, engine):
    from types import SimpleNamespace
    from app.agents.qa_agent import _QALLMOutput
    from app.core import llm_factory
    from app.core.metrics import AgentMetricsStore

    monkeypatch.setenv("AI_FORCE_FALLBACK", "false")
    monkeypatch.setenv("LLM_API_KEY", "unit-test-only")
    monkeypatch.setenv("LLM_BASE_URL", "https://dashscope.aliyuncs.com/compatible-mode/v1")
    monkeypatch.setenv("LLM_ENABLE_THINKING", "false")
    metrics = AgentMetricsStore()
    monkeypatch.setattr(llm_factory, "metrics_store", metrics)
    monkeypatch.setattr(llm_factory, "_last_llm_error", None)

    async def respond(messages):
        return SimpleNamespace(
            content=content,
            response_metadata={"finish_reason": finish_reason, "model_name": "deepseek-v4.1-flash-1214"},
            usage_metadata={"input_tokens": 93, "output_tokens": 12},
        )

    def client(*args):
        assert args[-2:] == ({"enable_thinking": False}, True)
        return SimpleNamespace(ainvoke=respond)

    monkeypatch.setattr(llm_factory, "_get_cached_chat_client", client)
    result, actual = await llm_factory.invoke_llm_json("测试", "测试", _QALLMOutput)
    assert actual == engine
    assert (result is not None) == (engine == "llm")
    stat = metrics.snapshot()
    assert stat["inputTokens"] == 93 and stat["outputTokens"] == 12
    assert stat["lastResponseModel"] == "deepseek-v4.1-flash-1214"
    assert stat["errorCalls"] == int(engine == "fallback")


async def test_model_timeout_bounds_entire_request(monkeypatch):
    import asyncio
    from types import SimpleNamespace
    from app.agents.qa_agent import _QALLMOutput
    from app.core import llm_factory
    from app.core.metrics import AgentMetricsStore

    async def wait_for_response(_messages):
        await asyncio.sleep(3)

    monkeypatch.setenv("AI_FORCE_FALLBACK", "false")
    monkeypatch.setenv("LLM_API_KEY", "unit-test-only")
    monkeypatch.setenv("LLM_TIMEOUT_SECONDS", "0.05")
    monkeypatch.setattr(llm_factory, "_get_cached_chat_client", lambda *_: SimpleNamespace(ainvoke=wait_for_response))
    monkeypatch.setattr(llm_factory, "metrics_store", AgentMetricsStore())
    monkeypatch.setattr(llm_factory, "_last_llm_error", None)
    async with asyncio.timeout(1):
        result = await llm_factory.invoke_llm_json("测试", "测试", _QALLMOutput)
    assert result == (None, "fallback")
    assert llm_factory.get_last_llm_error() == "TimeoutError"


async def test_malformed_embedding_batch_falls_back_as_a_whole(monkeypatch):
    import httpx
    from app.core import embeddings
    from app.core.metrics import AgentMetricsStore

    async def broken_batch(*args, **kwargs):
        return httpx.Response(200, request=httpx.Request("POST", "http://test"), json={
            "data": [{"index": 0, "embedding": [1, 2]}, {"index": 0, "embedding": [3, 4]}]
        })

    monkeypatch.setenv("AI_FORCE_FALLBACK", "false")
    monkeypatch.setenv("EMBEDDING_API_KEY", "unit-test-only")
    monkeypatch.setattr(embeddings, "metrics_store", AgentMetricsStore())
    monkeypatch.setattr(embeddings, "_last_embedding_error", None)
    monkeypatch.setattr(AsyncClient, "post", broken_batch)
    vecs, engine = await embeddings.embed_texts(["岗位", "简历"])
    assert engine == "fallback" and len(vecs[0]) == len(vecs[1]) == 64
    assert embeddings.metrics_store.embedding_errors == 1


@pytest.mark.parametrize("event", [b"not-json", b'{"jobTitle":"QA"}', b'{"applicationId":-1,"jobTitle":"QA"}'])
async def test_invalid_application_events_skip_ai(monkeypatch, event):
    from unittest.mock import AsyncMock
    from app.workers import kafka_worker

    evaluate = AsyncMock()
    monkeypatch.setattr(kafka_worker, "run_matching_agent", evaluate)
    await kafka_worker.KafkaAIWorker()._deliver(event)
    evaluate.assert_not_called()


async def test_callback_retries_do_not_recompute_match(monkeypatch):
    from unittest.mock import AsyncMock
    from app.workers import kafka_worker

    evaluate = AsyncMock(wraps=kafka_worker.run_matching_agent)
    deliver = AsyncMock(side_effect=[False, True])
    monkeypatch.setattr(kafka_worker, "run_matching_agent", evaluate)
    monkeypatch.setattr(kafka_worker, "post_internal_callback", deliver)
    await kafka_worker.KafkaAIWorker()._deliver(b'{"applicationId":42,"jobTitle":"QA","eventId":"event-42"}')
    assert evaluate.await_count == 1
    assert deliver.await_count == 2
    assert deliver.await_args_list[0] == deliver.await_args_list[1]
    assert deliver.await_args_list[0].args[1]["eventId"] == "event-42"


async def test_job_persona_keeps_zero_weight_and_total(monkeypatch, client):
    from app.agents import jd_agent
    from app.schemas.contracts import JDGeneratedBody, JobPersona

    async def mock_jd(**kwargs):
        return JDGeneratedBody(
            title="测试设计", description="测试流程设计", requirements="编写用例", skills=["流程设计"],
            persona=JobPersona(skillWeight=1, experienceWeight=1, educationWeight=0, domainWeight=4),
        ), "llm"

    monkeypatch.setattr(jd_agent, "invoke_llm_json", mock_jd)
    result = await client.post("/api/v1/jd/generate", json={"title": "测试设计"})
    data = result.json()["data"]
    weights = {k: v for k, v in data["persona"].items() if k.endswith("Weight")}
    assert weights["educationWeight"] == 0
    assert sum(round(v * 100) for v in weights.values()) == 100
    assert "Java" not in data["skills"]
