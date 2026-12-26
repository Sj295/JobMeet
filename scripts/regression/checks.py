"""Contract tests for the disposable stack. No routing to a configured production URL."""

from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
from uuid import uuid4

import pytest

HOST = "http://127.0.0.1:18080/api"
JOB = dict(
    title="测试平台开发",
    category="开发",
    city="北京",
    salaryMin=15,
    salaryMax=25,
    experienceYears="1-3年",
    education="本科",
    skills=["Python", "Redis"],
    headcount=1,
    description="内部自动化测试专用",
    requirements="掌握 Python 后端测试",
    companyName="E2E-TEST",
)
CV = dict(
    fullName="TEST-ONLY",
    targetRole="平台测试",
    city="北京",
    experienceYears=1,
    education="本科",
    skills=["Python"],
    rawText="练习项目：Python 自动化回归。",
)


@pytest.mark.parametrize(
    "route",
    [
        "jobs/public",
        "companies/public",
        "jobfairs/public",
        "jobfairs/registration-counts",
        "ai/health",
        "jobs/public/101",
    ],
)
def test_public(api, route):
    assert api(None, "GET", "/" + route)


@pytest.mark.parametrize(
    "route",
    [
        "users/me",
        "users",
        "applications",
        "interviews",
        "offers",
        "resumes",
        "notifications",
        "bff/admin/overview",
        "dict",
    ],
)
def test_login_required(api, route):
    api(None, "GET", "/" + route, status=401)


@pytest.mark.parametrize(
    ("role", "route"),
    [
        ("cand", "users"),
        ("hr", "users"),
        ("cand", "jobs"),
        ("cand", "bff/recruiter/dashboard"),
        ("hr", "bff/candidate/workspace"),
        ("hr", "bff/admin/overview"),
        ("cand", "bff/admin/overview"),
        ("hr", "applications/company/3"),
        ("cand", "applications/company/1"),
        ("cand", "applications/candidate/6"),
        ("hr", "applications"),
        ("cand", "applications"),
        ("hr2", "applications/301/logs"),
        ("cand", "analytics/funnel"),
        ("hr", "analytics/funnel?companyId=3"),
        ("cand", "notifications?userId=1"),
        ("cand", "interviews?companyId=1"),
        ("cand", "offers?candidateId=6"),
        ("hr2", "offers?companyId=1"),
        ("hr2", "interviews/401"),
        ("other", "interviews/401"),
        ("cand", "resumes/202"),
        ("cand", "resumes?userId=6"),
        ("hr2", "resumes/201"),
        ("hr2", "resumes?userId=2"),
        ("hr2", "applications/candidate/2"),
        ("cand", "jobfairs/501/registrations"),
        ("hr", "jobfairs/501/registrations"),
    ],
)
def test_role_scope(api, role, route):
    if route == "jobs":
        assert all(j["status"] == "OPEN" for j in api(role, "GET", "/jobs?status=DRAFT"))
        return
    api(role, "GET", "/" + route, status=403)


@pytest.mark.parametrize(
    ("role", "method", "path", "body"),
    [
        ("cand", "POST", "/jobs", JOB),
        ("cand", "POST", "/jobs/ai-generate", JOB),
        ("hr2", "PUT", "/jobs/101", JOB),
        ("hr", "POST", "/jobs/101/audit", {"status": "OPEN"}),
        ("hr", "POST", "/dict", dict(dictType="CITY", canonicalTerm="测试")),
        ("cand", "POST", "/admin/companies/1/audit", dict(auditStatus="APPROVED")),
        ("other", "POST", "/resumes/201/ai-diagnose", None),
        ("other", "POST", "/resumes", {**CV, "id": 201}),
        ("hr", "POST", "/resumes", CV),
        ("hr", "POST", "/resumes/201/ai-diagnose", None),
        ("hr", "POST", "/interviews/401/turn", {}),
        ("cand", "POST", "/ai/jd/generate", JOB),
        ("cand", "POST", "/ai/analytics/forecast", {}),
        ("hr", "POST", "/ai/dict", {}),
        ("cand", "POST", "/jobfairs/501/register", dict(participantType="COMPANY", participantName="TEST")),
        ("hr", "POST", "/jobfairs/501/register", dict(participantType="CANDIDATE", participantName="TEST")),
        (
            "hr2",
            "POST",
            "/jobfairs/501/register",
            dict(participantType="COMPANY", participantId=1, participantName="TEST"),
        ),
    ],
)
def test_role_writes(api, role, method, path, body):
    api(role, method, path, body, 403)


@pytest.mark.parametrize(
    ("change", "status"),
    [
        ({"password": "short"}, 400),
        ({"username": "   "}, 400),
        ({"role": "ADMIN"}, 403),
        ({"role": "unknown"}, 400),
        ({"companyId": 1}, 403),
        ({"username": "cand_demo"}, 409),
    ],
)
def test_registration(api, change, status):
    api(
        None,
        "POST",
        "/auth/register",
        {**dict(username="qa-invalid", password="test123", realName="TEST", role="CANDIDATE"), **change},
        status,
    )


def test_recruiter_onboarding(api):
    who, uid = api.signup("RECRUITER")
    api(who, "GET", "/bff/recruiter/dashboard", status=403)
    api(who, "POST", "/jobs", JOB, 403)
    fields = dict(industry="测试", scale="20人", city="北京")
    data = dict(**fields, name="QA-" + who, licenseNo=uuid4().hex[:18])
    co = api(who, "POST", "/companies", data)
    cid = co["id"]
    assert co["ownerUserId"] == uid and co["auditStatus"] == "PENDING"
    assert api(who, "GET", "/companies/mine")[0]["id"] == cid
    api("cand", "GET", f"/companies/{cid}", status=403)
    api("hr", "PUT", f"/companies/{cid}", fields, 403)
    assert (
        api(who, "PUT", f"/companies/{cid}", dict(**fields, shortName="测试公司"))["shortName"] == "测试公司"
    )
    api(
        "admin",
        "POST",
        f"/admin/companies/{cid}/audit",
        dict(auditStatus="APPROVED", riskLevel="UNKNOWN"),
        400,
    )
    for status in ("REJECTED", "APPROVED"):
        assert (
            api("admin", "POST", f"/admin/companies/{cid}/audit", dict(auditStatus=status))["auditStatus"]
            == status
        )
    fresh = api(who, "POST", "/auth/refresh", {})
    assert fresh["user"]["companyId"] == cid
    api.tokens[who] = fresh["token"]
    assert api(who, "GET", "/bff/recruiter/dashboard")["companyId"] == cid
    assert api(who, "POST", "/jobs", JOB)["companyId"] == cid


@pytest.mark.parametrize(
    "change",
    [
        dict(salaryMin=26),
        dict(salaryMax=0),
        dict(headcount=0),
        dict(city=" "),
        dict(title=""),
        dict(requirements=""),
        dict(description=""),
    ],
)
def test_job_validation(api, change):
    api("hr", "POST", "/jobs", {**JOB, **change}, 400)


def test_job_lifecycle(api):
    job = api("hr", "POST", "/jobs", JOB)
    url = "/jobs/" + str(job["id"])
    assert api("hr", "PUT", url, dict(JOB, salaryMax=30))["salaryMax"] == 30
    api("hr", "POST", url + "/status", {"status": "DRAFT"}, 400)
    api("hr", "POST", url + "/status", {"status": "CLOSED"})
    api(None, "GET", f"/jobs/public/{job['id']}", status=404)
    api("hr2", "GET", url, status=403)
    api("admin", "POST", url + "/audit", {"status": "REJECTED"})
    api("hr", "POST", url + "/status", {"status": "OPEN"}, 403)
    api("admin", "POST", url + "/audit", {"status": "OPEN"})
    assert api(None, "GET", f"/jobs/public/{job['id']}")["viewCount"] == 1
    assert api("hr", "GET", url + "?noView=true")["viewCount"] == 1


@pytest.mark.parametrize("route", ["status", "audit"])
def test_missing_job_action_keeps_status(api, route):
    job = api("hr", "POST", "/jobs", JOB)
    api("admin" if route == "audit" else "hr", "POST", f"/jobs/{job['id']}/{route}", {}, 400)


def test_job_view_counter_under_load(api):
    job = api("hr", "POST", "/jobs", JOB)
    with ThreadPoolExecutor(6) as pool:
        list(pool.map(lambda _: api(None, "GET", f"/jobs/public/{job['id']}"), range(16)))
    assert api("hr", "GET", f"/jobs/{job['id']}?noView=true")["viewCount"] == 16


@pytest.mark.parametrize(
    ("text", "city", "low", "high"),
    [
        ("我想在南京找工作", "南京", 0, 999),
        ("北京25k以上", "北京", 25, 999),
        ("杭州 Java", "杭州", 0, 999),
        ("北京 6-12K", "北京", 6, 12),
        ("在上海找一份工作", "上海", 0, 999),
        ("北京月薪25K以上的工作", "北京", 25, 999),
        ("南京10K以内", "南京", 0, 10),
        ("星云智创", None, 0, 999),
    ],
)
def test_search(api, text, city, low, high):
    result = api(None, "GET", "/jobs/search", params={"q": text})
    assert result["items"] and len(result["items"]) == result["total"]
    for x in result["items"]:
        job = x["job"]
        assert (not city or job["city"] == city) and job["salaryMin"] <= high and job["salaryMax"] >= low
        assert job["status"] == "OPEN"


@pytest.mark.parametrize(("query", "reference"), [
    ("魔都", "上海"), ("SH", "上海"), ("我想在帝都找工作", "北京"),
    ("帝都 外科医生", "北京 外科医生"), ("北京9万以上", "北京90K以上"),
    ("北京月薪2.5万元以上", "北京25K以上"), ("北京 6000-12000元", "北京 6-12K"),
])
def test_equivalent_job_filters(api, query, reference):
    def search(text):
        data = api(None, "GET", "/jobs/search", params={"q": text})
        intent = data["parsedIntent"]
        return (intent["city"], intent["salaryMin"], intent["salaryMax"],
                {item["job"]["id"] for item in data["items"]})

    assert search(query) == search(reference)


def test_dynamic_city_alias_search(api):
    row = dict(dictType="CITY", canonicalTerm="测试城", synonyms=["临时城区"])
    saved = api("admin", "POST", "/dict", row)
    try:
        job = api("hr", "POST", "/jobs", {**JOB, "city": row["canonicalTerm"]})
        result = api(None, "GET", "/jobs/search", params={"q": "临时城区"})
        assert [x["job"]["id"] for x in result["items"]] == [job["id"]]
    finally:
        api("admin", "DELETE", f"/dict/{saved['id']}")


def test_dictionary_round_trip(api):
    term = "QA" + uuid4().hex[:7]
    row = dict(dictType="SKILL", canonicalTerm=term, synonyms=["测试自动化协议"])
    saved = api("admin", "POST", "/dict", row)
    assert term in api("admin", "GET", "/ai/dict")["SKILL"]
    assert api("admin", "POST", "/dict", dict(row, weight=1.5))["id"] == saved["id"]
    api("admin", "DELETE", f"/dict/{saved['id']}")
    assert term not in api("admin", "GET", "/ai/dict")["SKILL"]
    api("admin", "DELETE", f"/dict/{saved['id']}", status=404)


@pytest.mark.parametrize(
    "fields",
    [
        dict(expectedSalaryMin=30, expectedSalaryMax=10),
        dict(experienceYears=-1),
        dict(experienceYears=61),
        dict(fullName=" "),
        dict(targetRole=""),
    ],
)
def test_resume_validation(api, fields):
    api("cand", "POST", "/resumes", {**CV, **fields}, 400)


def test_resume_revision_and_job_context(api):
    who, _ = api.signup("CANDIDATE")
    cv = api(who, "POST", "/resumes", CV)
    path = "/resumes/" + str(cv["id"])
    diag = api(who, "POST", path + "/ai-diagnose")["data"]["diagnosis"]
    assert api(who, "GET", path)["aiDiagnosisScore"] == diag["score"]
    api(who, "POST", path + "/ai-diagnose", dict(targetRole="测试", jobDescription="Python"))
    assert api(who, "GET", path)["aiDiagnosisScore"] == diag["score"]
    assert (
        api(who, "POST", "/resumes", dict(CV, id=cv["id"], rawText="新的测试内容"))["aiDiagnosisScore"]
        is None
    )
    api(who, "POST", "/resumes", dict(CV, id=9999999), 404)


def test_personal_notifications(api):
    records = api("cand", "GET", "/notifications")
    assert records
    url = f"/notifications/{records[0]['id']}/read"
    api("other", "POST", url, status=403)
    assert api("cand", "POST", url)["isRead"] == 1
    api("cand", "POST", "/notifications/read-all")
    assert api("cand", "POST", "/notifications/read-all") == 0
    assert all(n["isRead"] == 1 for n in api("cand", "GET", "/notifications"))


def fair(**kwargs):
    return {
        **dict(
            title="QA 自动化",
            theme="测试",
            mode="ONLINE",
            city="北京",
            startTime=(datetime.now() + timedelta(days=2)).isoformat(timespec="minutes"),
            endTime=(datetime.now() + timedelta(days=4)).isoformat(timespec="minutes"),
        ),
        **kwargs,
    }


@pytest.mark.parametrize(
    "change",
    [
        dict(startTime="bad"),
        dict(endTime="2027-02-29T11:00"),
        dict(mode="unknown"),
        dict(endTime="2000-01-01T00:00"),
        dict(title=" "),
    ],
)
def test_fair_validation(api, change):
    api("admin", "POST", "/jobfairs", fair(**change), 400)


def test_fair_flow(api):
    api("hr", "POST", "/jobfairs", fair(), 403)
    f = api("admin", "POST", "/jobfairs", fair())
    path = "/jobfairs/" + str(f["id"])
    api("admin", "PUT", path, dict(status="invalid"), 400)
    assert api("admin", "PUT", path, dict(status="LIVE", city="杭州"))["city"] == "杭州"
    for who, kind in [("hr", "COMPANY"), ("cand", "CANDIDATE")]:
        reg = dict(participantType=kind, participantName="QA")
        saved = api(who, "POST", path + "/register", reg)
        assert saved["id"] == api(who, "POST", path + "/register", reg)["id"]
        assert any(x["id"] == saved["id"] for x in api(who, "GET", "/jobfairs/my-registrations"))
    assert api(None, "GET", "/jobfairs/registration-counts")[str(f["id"])] == dict(
        companyCount=1, candidateCount=1
    )
    assert len(api("admin", "GET", path + "/registrations")) == 2
    api("admin", "PUT", path, dict(status="ENDED"))
    api("other", "POST", path + "/register", dict(participantName="QA", participantType="CANDIDATE"), 409)


def test_fair_parallel_registrations(api):
    f = api("admin", "POST", "/jobfairs", fair())
    path = f"/jobfairs/{f['id']}/register"

    def book(who):
        return api(who, "POST", path, dict(participantType="COMPANY", participantName="QA"))

    with ThreadPoolExecutor(4) as pool:
        regs = list(pool.map(book, ["hr", "hr2", "hr", "hr2"]))
    assert len({r["id"] for r in regs}) == len({r["boothNo"] for r in regs}) == 2


def application(api):
    who, cid = api.signup("CANDIDATE")
    job = api("hr", "POST", "/jobs", JOB)
    cv = api(who, "POST", "/resumes", CV)
    payload = dict(
        jobId=job["id"],
        companyId=1,
        recruiterId=1,
        candidateId=cid,
        resumeId=cv["id"],
        jobTitle=JOB["title"],
        candidateName="TEST-ONLY",
        idempotencyKey=uuid4().hex,
    )
    return who, payload


@pytest.mark.parametrize(
    ("change", "status"),
    [
        (dict(jobId=9999999), 404),
        (dict(resumeId=9999999), 404),
        (dict(companyId=3), 403),
        (dict(candidateId=2), 403),
        (dict(resumeId=201), 403),
        ("closed", 409),
    ],
)
def test_application_checks(api, change, status):
    who, payload = application(api)
    if change == "closed":
        api("hr", "POST", f"/jobs/{payload['jobId']}/status", {"status": "CLOSED"})
    else:
        payload.update(change)
    api(who, "POST", "/applications", payload, status)
    assert not api(who, "GET", "/bff/candidate/workspace")["applications"]


@pytest.mark.parametrize(("action", "final"), [("ACCEPT", "HIRED"), ("DECLINE", "REJECTED")])
def test_end_to_end(api, action, final):
    who, data = application(api)
    app = api(who, "POST", "/applications", data)
    assert app["status"] == "SCREENED" and app["matchEngine"] == "fallback"
    assert api(who, "POST", "/applications", data)["id"] == app["id"]
    api(who, "POST", "/applications", dict(data, idempotencyKey=uuid4().hex), 409)
    path = f"/applications/{app['id']}"

    def advance(actor, status):
        return api(actor, "POST", path + "/transition", dict(targetStatus=status))

    api("hr", "POST", path + "/transition", dict(targetStatus="HIRED"), 409)
    api("hr2", "POST", path + "/transition", dict(targetStatus="REJECTED"), 403)
    advance("hr", "INTERVIEW_INVITED")
    invite = dict(data, applicationId=app["id"], maxRounds=1)
    iv = api("hr", "POST", "/interviews", invite)
    api("hr", "POST", "/interviews", invite, 409)
    advance(who, "AI_INTERVIEWING")
    turn = f"/interviews/{iv['id']}/turn"
    assert api(who, "POST", turn, {})["turn"]["question"]
    api(who, "POST", turn, {}, 400)
    done = api(who, "POST", turn, dict(answer="测试使用 Redis 缓存降低延迟"))
    assert done["session"]["status"] == "COMPLETED" and done["session"]["callbackEventId"]
    advance(who, "EVALUATED")
    offer = dict(invite, interviewId=iv["id"], salaryMonthlyK=20, monthsPerYear=14)
    api("hr", "POST", "/offers", dict(offer, monthsPerYear=11), 400)
    api("hr", "POST", "/offers", dict(offer, onboardDate="bad"), 400)
    issued = api("hr", "POST", "/offers", offer)
    api("hr", "POST", "/offers", offer, 409)
    advance("hr", "OFFER_SENT")
    respond = f"/offers/{issued['id']}/respond"
    api("other", "POST", respond, dict(action=action), 403)
    assert api(who, "POST", respond, dict(action=action))["status"] == (
        "ACCEPTED" if action == "ACCEPT" else "DECLINED"
    )
    api(who, "POST", respond, dict(action=action), 409)
    assert advance(who, final)["status"] == final
    assert any(e["toStatus"] == final for e in api(who, "GET", path + "/logs"))
    assert api(who, "GET", "/bff/candidate/workspace")["applications"][0]["status"] == final
    assert any(a["id"] == app["id"] for a in api("hr", "GET", "/bff/recruiter/dashboard")["applications"])


@pytest.mark.parametrize("kind", ["interviews", "offers"])
def test_invalid_application_reference(api, kind):
    api(
        "hr",
        "POST",
        "/" + kind,
        dict(
            applicationId=990099,
            jobId=101,
            jobTitle="QA",
            candidateId=2,
            candidateName="TEST",
            salaryMonthlyK=10,
        ),
        404,
    )


def test_empty_offer_action_is_not_acceptance(api):
    api("cand", "POST", "/offers/601/respond", {}, 400)
    assert next(o for o in api("cand", "GET", "/offers") if o["id"] == 601)["status"] == "SENT"


@pytest.mark.parametrize(
    ("file", "body", "expected"),
    [
        ("bad.doc", b"not supported", 400),
        ("empty.txt", b"  ", 400),
        ("bad.pdf", b"broken", 400),
        ("bad.docx", b"broken", 400),
        ("test.md", "虚构样本 Python 实习".encode(), 200),
        ("test.txt", "测试样本 Python 后端".encode("gb18030"), 200),
        ("file.bin", b"binary", 400),
        ("big.txt", b"x" * (10 * 1024 * 1024 + 1), 413),
    ],
)
def test_upload(api, file, body, expected):
    res = api("cand", "POST", "/ai/resume/parse-file", status=expected, files={"file": (file, body)})
    if expected == 200:
        assert "Python" in res["data"]["skills"]


@pytest.mark.parametrize(
    ("path", "payload", "status"),
    [
        ("search/intent", dict(query=""), 422),
        ("interview/turn", dict(interviewId=0, jobTitle="QA", currentRound=1), 400),
        ("interview/turn", dict(interviewId=0, jobTitle="QA", maxRounds=11), 422),
        ("qa/chat", dict(question="请问如何准备面试？"), 200),
        ("qa/chat", dict(question="  "), 422),
        ("resume/parse", dict(rawText="     "), 422),
        ("match/evaluate", dict(jobTitle="QA", candidateExperienceYears=0), 200),
    ],
)
def test_ai_contracts(api, path, payload, status):
    r = api("cand", "POST", "/ai/" + path, payload, status)
    if status == 200:
        assert r["engine"] == "fallback" and r["degraded"]


def test_fair_policy(api):
    opts = fair(address="测试馆", companyLimit=1, candidateLimit=1, needAudit=True)
    f = api("admin", "POST", "/jobfairs", opts)
    path = "/jobfairs/" + str(f["id"])
    public = next(entry for entry in api(None, "GET", "/jobfairs/public") if entry["id"] == f["id"])
    assert public["address"] == "测试馆" and public["needAudit"] is True
    co = dict(participantType="COMPANY", participantName="QA")
    first = api("hr", "POST", path + "/register", co)
    assert first["reviewStatus"] == "PENDING" and not first["boothNo"]
    api("hr2", "POST", path + "/register", co, 409)
    review = path + f"/registrations/{first['id']}/review"
    api("hr", "POST", review, dict(status="APPROVED"), 403)
    api("admin", "POST", review, dict(status="UNKNOWN"), 400)
    assert api("admin", "POST", review, dict(status="REJECTED"))["reviewStatus"] == "REJECTED"
    api("admin", "POST", review, dict(status="APPROVED"), 409)
    second = api("hr2", "POST", path + "/register", co)
    approved = api("admin", "POST", path + f"/registrations/{second['id']}/review", dict(status="APPROVED"))
    assert approved["boothNo"] and approved["reviewStatus"] == "APPROVED"
    assert any(
        r["id"] == approved["id"] and r["boothNo"] for r in api("hr2", "GET", "/jobfairs/my-registrations")
    )
    assert api(None, "GET", "/jobfairs/registration-counts")[str(f["id"])]["companyCount"] == 1
    individual = dict(participantType="CANDIDATE", participantName="QA")
    api("cand", "POST", path + "/register", individual)
    api("other", "POST", path + "/register", individual, 409)
    changed = api("admin", "PUT", path, dict(candidateLimit=2))
    assert changed["needAudit"] and changed["companyLimit"] == 1
    api("other", "POST", path + "/register", individual)
    api("admin", "PUT", path, dict(candidateLimit=1), 400)


@pytest.mark.parametrize(
    "options",
    [
        dict(companyLimit=0),
        dict(candidateLimit=-1),
        dict(candidateLimit=100001),
        dict(companyLimit=1001),
        dict(registrationDeadline="2099-10-01T00:00"),
    ],
)
def test_invalid_policy(api, options):
    api("admin", "POST", "/jobfairs", fair(**options), 400)


def test_fair_deadline_and_clear(api):
    deadline = (datetime.now() - timedelta(days=1)).isoformat(timespec="minutes")
    f = api("admin", "POST", "/jobfairs", fair(registrationDeadline=deadline))
    path = "/jobfairs/" + str(f["id"])
    assert f["registrationClosed"] is True
    person = dict(participantType="CANDIDATE", participantName="QA")
    api("cand", "POST", path + "/register", person, 409)
    assert api("admin", "PUT", path, dict(registrationDeadline=""))["registrationClosed"] is False
    api("cand", "POST", path + "/register", person)


def test_old_fair_policy_update(api):
    f = api("admin", "PUT", "/jobfairs/501", dict(address="测试厅", companyLimit=99))
    assert f["address"] == "测试厅" and f["companyLimit"] == 99
    assert (
        next(row for row in api(None, "GET", "/jobfairs/public") if row["id"] == 501)["address"] == "测试厅"
    )


def test_interview_and_offer_require_records(api):
    who, data = application(api)
    app = api(who, "POST", "/applications", data)
    aid = app["id"]
    invite = dict(data, applicationId=aid, maxRounds=1)
    path = f"/applications/{aid}/transition"
    api("hr2", "POST", "/interviews", invite, 403)
    api("hr", "POST", "/interviews", dict(invite, candidateId=6), 403)
    api("hr", "POST", "/offers", dict(invite, salaryMonthlyK=20), 409)
    assert api("hr", "GET", "/resumes/" + str(data["resumeId"]))["userId"] == data["candidateId"]
    assert api("hr", "GET", f"/applications/{aid}")["candidateName"] == "TEST-ONLY"
    assert api("hr", "GET", f"/applications/resumes/{data['resumeId']}/access") is True
    api("hr", "POST", path, dict(targetStatus="INTERVIEW_INVITED"))
    api("hr", "POST", path, dict(targetStatus="EVALUATED"), 409)
    api(who, "POST", path, dict(targetStatus="AI_INTERVIEWING"))
    api(who, "POST", path, dict(targetStatus="EVALUATED"), 409)


def test_replayed_concurrent_applications(api):
    who, data = application(api)

    def apply(_):
        try:
            return api(who, "POST", "/applications", data)["id"]
        except AssertionError as error:
            if "got 409" not in str(error):
                raise
            return None

    with ThreadPoolExecutor(5) as pool:
        ids = list(pool.map(apply, range(8)))
    assert len(set(ids) - {None}) == 1
    assert len(api(who, "GET", "/bff/candidate/workspace")["applications"]) == 1


def test_racing_transitions(api):
    who, data = application(api)
    app = api(who, "POST", "/applications", data)
    path = f"/applications/{app['id']}"

    def transition(_):
        try:
            api("hr", "POST", path + "/transition", dict(targetStatus="INTERVIEW_INVITED"))
            return True
        except AssertionError as error:
            if "got 409" not in str(error):
                raise
            return False

    with ThreadPoolExecutor(4) as pool:
        assert sum(pool.map(transition, range(4))) == 1
    assert sum(x["toStatus"] == "INTERVIEW_INVITED" for x in api(who, "GET", path + "/logs")) == 1


@pytest.mark.parametrize(
    "path",
    [
        "/jobs/public/990099",
        "/jobs/990099",
        "/companies/990099",
        "/interviews/990099",
        "/applications/990099/logs",
        "/resumes/990099",
        "/jobfairs/990099/registrations",
    ],
)
def test_unknown_records(api, path):
    api("admin", "GET", path, status=404)


@pytest.mark.parametrize("value", [0, -1])
def test_dictionary_invalid_weight(api, value):
    api("admin", "POST", "/dict", dict(dictType="SKILL", canonicalTerm="QA", weight=value), 400)


@pytest.mark.parametrize(
    "path,body",
    [
        ("/ai/search/intent", dict(query="   ")),
        ("/ai/search/intent", dict(query="QA", topK=0)),
        ("/ai/jd/generate", dict(title="测试", salaryMin=32, salaryMax=10)),
        ("/ai/qa/chat", dict(question="QA", history=[dict(role="assistant", content="QA")] * 7)),
        ("/ai/match/evaluate", dict(jobTitle="   ")),
        ("/ai/analytics/forecast", dict(openHeadcount=0, funnel={})),
        ("/ai/resume/parse", dict(rawText="测试用例", jobDescription="J" * 4001)),
    ],
)
def test_bad_model_inputs(api, path, body):
    api("admin", "POST", path, body, 422)


def test_uploaded_docx_table(api):
    from io import BytesIO
    from docx import Document

    doc = Document()
    doc.add_paragraph("测试样本")
    row = doc.add_table(rows=1, cols=2).rows[0]
    row.cells[0].text = "核心技能"
    row.cells[1].text = "Redis Python"
    data = BytesIO()
    doc.save(data)
    parsed = api("cand", "POST", "/ai/resume/parse-file", files={"file": ("sample.DOCX", data.getvalue())})
    assert set(parsed["data"]["skills"]) >= {"Redis", "Python"}


def test_saved_inputs_override_stale_form_values(api):
    who, fields = application(api)
    app = api(who, "POST", "/applications", dict(fields, jobTitle="过期职位标题", candidateName="旧姓名"))
    assert app["candidateName"] == CV["fullName"] and app["jobTitle"] == JOB["title"]
    assert app["status"] == "SCREENED"
    api("hr", "POST", f"/jobs/{fields['jobId']}/status", dict(status="CLOSED"))
    assert api(who, "POST", "/applications", fields)["id"] == app["id"]


def test_refresh_and_unicode_profile(api):
    name = "职遇" + uuid4().hex[:8]
    record = api(
        None,
        "POST",
        "/auth/register",
        dict(username=name, password="sample-only", realName="QA测试", role="CANDIDATE"),
    )
    api.tokens[name] = record["token"]
    assert api(name, "GET", "/users/me")["username"] == name
    assert api(name, "POST", "/auth/refresh", {})["user"]["id"] == record["user"]["id"]
    assert api(name, "GET", "/bff/candidate/workspace")["resumes"] == []


@pytest.mark.parametrize("company_id", [0, 1, 3])
def test_analytics_totals(api, company_id):
    data = api("admin", "GET", "/analytics/funnel", params={"companyId": company_id})
    for key in (
        "jobViews",
        "applicationsCount",
        "screenedCount",
        "interviewsCount",
        "offersCount",
        "hiredCount",
    ):
        assert sum(x[key] for x in data["daily"]) == data["totals"][key]
    forecast = api(
        "admin", "POST", "/analytics/ai-forecast", dict(companyId=company_id, funnel=data["totals"])
    )
    assert forecast["engine"] == "fallback" and forecast["data"]["predictedFillDays"] >= 5


def test_concurrent_interview_invites(api):
    who, data = application(api)
    aid = api(who, "POST", "/applications", data)["id"]

    def invite(_):
        try:
            return api("hr", "POST", "/interviews", dict(data, applicationId=aid))["id"]
        except AssertionError as error:
            if "got 409" not in str(error):
                raise
            return None

    with ThreadPoolExecutor(5) as pool:
        ids = list(pool.map(invite, range(5)))
    assert len(set(ids) - {None}) == 1
    assert sum(iv["applicationId"] == aid for iv in api(who, "GET", "/interviews")) == 1


def test_fair_capacity_under_load(api):
    f = api("admin", "POST", "/jobfairs", fair(candidateLimit=1))
    people = [api.signup("CANDIDATE")[0] for _ in range(4)]

    def submit(who):
        try:
            api(
                who,
                "POST",
                f"/jobfairs/{f['id']}/register",
                dict(participantType="CANDIDATE", participantName="QA"),
            )
            return True
        except AssertionError as error:
            if "got 409" not in str(error):
                raise
            return False

    with ThreadPoolExecutor(4) as pool:
        assert sum(pool.map(submit, people)) == 1


def test_admin_workbench_counts(api):
    ov = api("admin", "GET", "/bff/admin/overview")
    assert ov["funnel"]["totals"]["applicationsCount"] == len(api("admin", "GET", "/applications"))
    assert ov["aiHealth"]["status"] == "UP" and len(ov["aiHealth"]["agents"]) == 7
    assert "passwordHash" not in api("admin", "GET", "/users")[0]


def test_valid_pdf_upload(api):
    from io import BytesIO
    from pypdf import PdfWriter
    from pypdf.generic import DictionaryObject, NameObject, DecodedStreamObject

    doc = PdfWriter()
    page = doc.add_blank_page(width=300, height=300)
    font = DictionaryObject(
        {
            NameObject("/Type"): NameObject("/Font"),
            NameObject("/Subtype"): NameObject("/Type1"),
            NameObject("/BaseFont"): NameObject("/Helvetica"),
        }
    )
    page[NameObject("/Resources")] = DictionaryObject(
        {NameObject("/Font"): DictionaryObject({NameObject("/F1"): font})}
    )
    stream = DecodedStreamObject()
    stream.set_data(b"BT /F1 12 Tf 20 200 Td (TEST-ONLY Python Redis) Tj ET")
    page[NameObject("/Contents")] = stream
    buf = BytesIO()
    doc.write(buf)
    parsed = api("cand", "POST", "/ai/resume/parse-file", files={"file": ("sample.pdf", buf.getvalue())})
    assert "TEST-ONLY Python Redis" in parsed["data"]["rawText"]


@pytest.mark.parametrize("path", ["/ai/health", "/ai/metrics"])
def test_ai_monitoring_fields(api, path):
    response = api("admin", "GET", path)
    assert "apiKey" not in str(response)
    if path.endswith("metrics"):
        assert response["llmCalls"] == response["inputTokens"] == response["outputTokens"] == 0
        assert response["totalCalls"] == response["fallbackCalls"]
    else:
        assert response["status"] == "UP" and not response["llmConfigured"]


@pytest.mark.parametrize(("search", "total"), [("全国", None), ("北京90K以上", 0), ("外科医生", 0)])
def test_empty_and_general_search(api, search, total):
    results = api(None, "GET", "/jobs/search", params={"q": search})
    expected = len(api(None, "GET", "/jobs/public")) if total is None else total
    assert results["total"] == expected


def test_pending_job_cannot_be_reopened_without_audit(api):
    job = api("hr", "POST", "/jobs", JOB)
    path = "/jobs/" + str(job["id"])
    api("admin", "POST", path + "/audit", dict(status="PENDING_AUDIT"))
    api("hr", "POST", path + "/status", dict(status="OPEN"), 403)
    api("cand", "GET", path, status=404)
    api("admin", "POST", path + "/audit", dict(status="OPEN"))
    assert api("cand", "GET", path)["status"] == "OPEN"


@pytest.mark.parametrize(
    ("role", "view"),
    [("admin", "admin/overview"), ("hr", "recruiter/dashboard"), ("cand", "candidate/workspace")],
)
def test_complete_dashboard(api, role, view):
    assert api(role, "GET", "/bff/" + view)["partial"] is False
