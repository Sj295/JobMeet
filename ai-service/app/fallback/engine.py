"""
确定性程序兜底引擎：
当外部 LLM 未配置、超时、限流或返回非法结构时，所有 7 套智能体均可自动回退至此引擎，
保证「AI 判断 + 程序兜底」的工程可靠性，确保业务链路永不中断。
"""

from typing import Literal
import re
from app.core.embeddings import cosine_similarity, local_hashed_embedding
from app.core.redis_dict import dict_service
from app.schemas.contracts import (
    AnalyticsForecastData,
    AnalyticsForecastRequest,
    InterviewEvaluationReport,
    InterviewTurnData,
    InterviewTurnRequest,
    JDGeneratedBody,
    JDGenerateRequest,
    JobPersona,
    MatchEvaluateRequest,
    MatchEvaluationResult,
    ParsedIntent,
    ParsedResumeData,
    QAData,
    QARequest,
    ResumeDiagnosis,
    ResumeParseRequest,
)

SENSITIVE_PATTERNS = ["仅限男性", "仅限女性", "限男性", "限女性", "35岁以下", "30岁以下", "必须985", "仅限985", "非名校勿扰", "未婚未育"]

INTERVIEW_STAGES = ["OPENING", "FUNDAMENTALS", "PROJECT_DEEP_DIVE", "ARCHITECTURE", "CLOSING"]

STAGE_QUESTION_BANK: dict[str, list[str]] = {
    "OPENING": [
        "你好，欢迎参加【{job_title}】AI 技术面试！请先用 1-2 分钟简要介绍你的核心技术栈，以及你最具代表性的一个生产级项目。",
    ],
    "FUNDAMENTALS": [
        "针对本岗位重点要求的 {skills}，请结合实践说明你在高并发或 AI 应用中如何处理超时控制、幂等性或语义检索召回质量问题？",
        "在 {skills} 相关底层原理方面，你是如何平衡吞吐量、延迟和一致性的？请举例说明关键参数或数据结构选型。",
    ],
    "PROJECT_DEEP_DIVE": [
        "在你刚才提到的项目里，线上遇到过最棘手的一次性能瓶颈或模型幻觉/异常故障是什么？你如何定位根因并做最小改动修复的？",
        "针对你主导的核心项目，若流量或数据规模扩大 10 倍，最先暴露的瓶颈会在哪里？你会如何分阶段演进？",
    ],
    "ARCHITECTURE": [
        "如果要设计一套「Java 微服务 + Python LangGraph 多智能体」协同的招聘评估系统，你会如何设计 Kafka 异步解耦、评分回调幂等以及 LLM 故障降级兜底方案？",
        "在多智能体线上高并发场景中，如何设计全链路可观测性（TraceId、降级率监控、P99 延迟告警）以及数据安全隔离与权限边界？",
        "当外部大模型 API 出现区域性抖动或限流时，你会如何在网关层、业务微服务层和 AI 服务层协同设计超时预算与熔断策略？",
        "如果要为【{job_title}】建设持续评测与灰度发布体系，你会如何量化评估 Prompt/模型升级前后的业务效果与回归风险？",
    ],
}


def fallback_generate_jd(req: JDGenerateRequest) -> JDGeneratedBody:
    matched = dict_service.match_terms(f"{req.title} {' '.join(req.keywords)} {req.extraRequirements}")
    skills = list(dict.fromkeys([*req.keywords, *matched["SKILL"]]))
    if not skills:
        skills = ["Java", "Python", "LangGraph", "Redis", "Kafka", "Elasticsearch"]

    core_skills = skills[:5]
    bonus_skills = skills[5:8] if len(skills) > 5 else ["Docker", "Nacos"]
    description = (
        f"【{req.companyName} · {req.city}】招聘 {req.title}（{req.salaryMin}K-{req.salaryMax}K）。\n"
        f"1. 负责核心业务系统与 AI 智能体模块的需求拆解、架构设计与高质量工程落地；\n"
        f"2. 深入参与 {', '.join(core_skills)} 等技术栈在生产环境的稳定性治理与性能优化；\n"
        f"3. 协同产品与算法团队建设异步解耦、多级降级兜底与自动化评测体系。"
    )
    requirements = (
        f"1. {req.education}及以上学历，具备 {req.experienceYears} 相关研发经验；\n"
        f"2. 熟练掌握 {', '.join(core_skills)}，具备完整项目从设计到上线运维经验；\n"
        f"3. 熟悉状态机、幂等处理、超时隔离及异常兜底设计，逻辑严谨；\n"
        f"4. 具备良好的跨团队沟通能力和 AI 协同研发效率意识。"
    )
    if req.extraRequirements:
        requirements += f"\n5. 补充要求：{req.extraRequirements}"

    compliance_notes: list[str] = []
    combined = f"{req.title} {req.extraRequirements}"
    for pat in SENSITIVE_PATTERNS:
        if pat in combined:
            compliance_notes.append(f"已检测到潜在招聘合规风险词「{pat}」，建议替换为客观岗位能力要求。")
    if not compliance_notes:
        compliance_notes.append("合规校验通过：未发现性别/年龄/院校歧视表述。")

    persona = JobPersona(
        skillWeight=0.50,
        experienceWeight=0.25,
        educationWeight=0.15,
        domainWeight=0.10,
        coreSkills=core_skills,
        bonusSkills=bonus_skills,
        idealProfile=f"{req.city} · {req.experienceYears} · 精通 {'/'.join(core_skills[:3])} 的工程落地型人才",
    )
    return JDGeneratedBody(
        title=req.title,
        description=description,
        requirements=requirements,
        skills=skills,
        persona=persona,
        complianceNotes=compliance_notes,
    )


_AMOUNT = r"(\d{1,6}(?:\.\d{1,2})?)"
_SALARY_UNIT = r"([kK千]元?|万元?|元)"
_MONTHLY_SALARY = re.compile(
    rf"(?<![\d.])(?:{_AMOUNT}\s*{_SALARY_UNIT}?\s*[-~到至]\s*)?"
    rf"{_AMOUNT}\s*{_SALARY_UNIT}(?![a-zA-Z0-9])\s*(及以下|以下|以内|封顶|以上|起|左右|\+)?"
)


def parse_monthly_salary(query: str) -> tuple[int | None, int | None]:
    """薪资字段以整数 K 存储。区间左侧省略单位时沿用右侧单位。"""
    match = _MONTHLY_SALARY.search(query)
    if not match:
        return None, None

    def in_k(amount: str, unit: str) -> int:
        factor = 10 if unit.startswith("万") else (0.001 if unit == "元" else 1)
        return max(1, int(float(amount) * factor + 0.5))

    left, left_unit, right, right_unit, suffix = match.groups()
    end = in_k(right, right_unit)
    if left:
        start = in_k(left, left_unit or right_unit)
        return min(start, end), max(start, end)
    if suffix in {"以下", "以内", "封顶", "及以下"}:
        return None, end
    return end, None


def fallback_parse_intent(query: str, candidate_skills: list[str]) -> ParsedIntent:
    matched = dict_service.match_terms(query)
    city = matched["CITY"][0] if matched["CITY"] else None
    skills = list(dict.fromkeys([*matched["SKILL"], *candidate_skills]))
    roles = matched["ROLE"]

    salary_min, salary_max = parse_monthly_salary(query)

    exp_match = re.search(
        r"(?<!\d)(\d{1,2})\s*(?:[-~到至]\s*(\d{1,2})\s*)?年(?!(?:月|届|校招|春招|秋招|毕业|入学))",
        query,
    )
    experience = None
    if exp_match:
        y1 = int(exp_match.group(1))
        if exp_match.group(2):
            y2 = int(exp_match.group(2))
            if y1 <= 40 and y2 <= 40:
                experience = f"{min(y1, y2)}-{max(y1, y2)}年"
        elif y1 <= 40:
            experience = "1-3年" if y1 <= 3 else ("3-5年" if y1 <= 5 else "5年以上")

    intent_type = "JOB_SEARCH"
    if any(k in query for k in ["薪资", "工资", "多少钱", "待遇"]):
        intent_type = "SALARY_INQUIRY"
    elif any(k in query for k in ["公司怎么样", "企业介绍", "背景"]):
        intent_type = "COMPANY_INQUIRY"
    elif any(k in query for k in ["怎么转行", "学习路线", "如何准备"]):
        intent_type = "CAREER_ADVICE"

    normalized_parts = [p for p in [city, *roles, *skills] if p]
    normalized_query = " ".join(normalized_parts) if normalized_parts else query.strip()
    vec = local_hashed_embedding(f"{query} {normalized_query}")

    es_filter = {}
    if city:
        es_filter["city"] = city
    if salary_min is not None:
        es_filter["salaryMinGte"] = salary_min
    if salary_max is not None:
        es_filter["salaryMaxLte"] = salary_max
    if skills:
        es_filter["skills"] = skills

    return ParsedIntent(
        intentType=intent_type,
        normalizedQuery=normalized_query,
        city=city,
        roles=roles,
        skills=skills,
        salaryMin=salary_min,
        salaryMax=salary_max,
        experienceYears=experience,
        queryVector=vec,
        esFilterHint=es_filter,
    )


def fallback_parse_resume(req: ResumeParseRequest) -> ParsedResumeData:
    text = req.rawText.strip()
    matched = dict_service.match_terms(text)

    phone_m = re.search(r"1[3-9]\d{9}", text)
    email_m = re.search(r"[\w\.\-]+@[\w\.\-]+\.\w+", text)
    exp_m = re.search(
        r"(?<!\d)(\d{1,2})\s*年(?:以上|工作|研发|开发|后端|前端|相关|左右)?(?:经验|经历)",
        text,
    ) or re.search(
        r"(?<!\d)(\d{1,2})\s*年(?!(?:月|届|校招|春招|秋招|毕业|入学|\s*[-~到至]))",
        text,
    )
    edu = ""
    for candidate_edu in ["博士", "硕士", "研究生", "本科", "大专"]:
        if candidate_edu in text:
            edu = candidate_edu
            break

    generic_headers = {"个人简历", "求职简历", "简历", "基本信息", "个人信息", "联系方式", "教育背景", "工作经历", "项目经历"}
    explicit_name = re.search(r"姓名[:：\s]+([\u4e00-\u9fff]{2,4})", text)
    if explicit_name and explicit_name.group(1) not in generic_headers:
        full_name = explicit_name.group(1)
    else:
        full_name = "求职者"
        for raw_line in text.splitlines()[:5]:
            line = raw_line.strip()
            if not line:
                continue
            name_m = re.match(r"^(?:姓名[:：\s]*)?([\u4e00-\u9fff]{2,4})(?:\s|$|[|｜,，/])", line)
            if name_m and name_m.group(1) not in generic_headers:
                full_name = name_m.group(1)
                break
    city = matched["CITY"][0] if matched["CITY"] else ""
    parsed_years = int(exp_m.group(1)) if exp_m else 0
    exp_years = parsed_years if 0 <= parsed_years <= 60 else 0
    skills = [skill for skill in matched["SKILL"] if skill.lower() in text.lower()]

    has_numbers = bool(re.search(r"\d+%|\d+倍|\d+万|\d+ms|P99|QPS", text, re.IGNORECASE))
    score = 62
    strengths: list[str] = []
    issues: list[str] = []
    suggestions: list[str] = []

    if len(skills) >= 4:
        score += 14
        strengths.append(f"技术栈覆盖全面，识别到 {len(skills)} 项核心技能（{', '.join(skills[:5])}）。")
    else:
        issues.append("核心技能关键词偏少，不利于 ES/向量语义召回。")
        suggestions.append(f"建议结合目标岗位【{req.targetRole}】补充关键框架、中间件与工程实践标签。")

    if has_numbers:
        score += 12
        strengths.append("项目经历包含量化指标，说服力较强。")
    else:
        issues.append("缺少可量化的项目业务或性能收益（如延迟下降、并发提升、转化率提高）。")
        suggestions.append("按 STAR 法则补充每个核心项目的量化产出与个人主导贡献。")

    if len(text) >= 120:
        score += 6
    else:
        issues.append("简历描述篇幅偏短，架构深度和复杂问题排查细节不足。")
        suggestions.append("补充 1-2 个完整生产级架构案例（含故障排查、降级兜底或状态机设计）。")

    if not issues:
        issues.append("整体结构良好，可进一步强化与目标岗位的业务领域契合度。")
    if not suggestions:
        suggestions.append("建议针对目标岗位 JD 置顶最相关的 2 段核心实战经历。")

    return ParsedResumeData(
        fullName=full_name,
        city=city,
        experienceYears=exp_years,
        education=edu,
        phone=phone_m.group(0) if phone_m else None,
        email=email_m.group(0) if email_m else None,
        skills=skills,
        summary=text[:240],
        diagnosis=ResumeDiagnosis(
            score=min(98, score),
            strengths=strengths or ["基本信息完整，求职方向清晰。"],
            issues=issues,
            suggestions=suggestions,
        ),
    )


def _parse_min_years(exp_str: str) -> int:
    m = re.search(r"(\d+)", exp_str or "")
    return int(m.group(1)) if m else 1


RECOMMENDATION_LABELS: dict[str, str] = {
    "STRONG_RECOMMEND": "强烈推荐",
    "RECOMMEND": "推荐",
    "BORDERLINE": "待定复核",
    "NOT_RECOMMEND": "暂不推荐",
    "STRONG_HIRE": "强烈推荐录用",
    "HIRE": "建议录用",
    "HOLD": "待定复评",
    "NO_HIRE": "暂不录用",
}


def compute_match_recommendation(
    overall: float,
) -> Literal["STRONG_RECOMMEND", "RECOMMEND", "BORDERLINE", "NOT_RECOMMEND"]:
    if overall >= 85:
        return "STRONG_RECOMMEND"
    if overall >= 72:
        return "RECOMMEND"
    if overall >= 58:
        return "BORDERLINE"
    return "NOT_RECOMMEND"


def format_match_summary(req: MatchEvaluateRequest, score: float) -> str:
    label = RECOMMENDATION_LABELS[compute_match_recommendation(score)]
    return f"候选人【{req.candidateName}】与岗位【{req.jobTitle}】综合匹配度 {score} 分（{label}）。"


def fallback_match_evaluate(req: MatchEvaluateRequest, *, similarity: float | None = None) -> MatchEvaluationResult:
    job_set = {s.strip().lower(): s.strip() for s in req.jobSkills if s.strip()}
    cand_set = {s.strip().lower(): s.strip() for s in req.candidateSkills if s.strip()}
    # 补充词典标准化比对
    job_norm = set(dict_service.match_terms(" ".join(req.jobSkills) + " " + req.jobDescription)["SKILL"])
    cand_norm = set(dict_service.match_terms(" ".join(req.candidateSkills) + " " + req.resumeSummary)["SKILL"])
    cand_norm_lower = {s.lower() for s in cand_norm}

    matched_map: dict[str, str] = {}
    for s in job_norm & cand_norm:
        matched_map[s.lower()] = s
    for k in job_set.keys() & cand_set.keys():
        matched_map.setdefault(k, job_set[k])
    matched_skills = sorted(matched_map.values())

    missing_set: set[str] = set()
    for k, v in job_set.items():
        if k in cand_set or k in cand_norm_lower:
            continue
        canonical_for_skill = set(dict_service.match_terms(v)["SKILL"])
        if canonical_for_skill and (canonical_for_skill & cand_norm):
            continue
        missing_set.add(v)
    missing_skills = sorted(missing_set)

    required_keys = set(job_set.keys()) | {s.lower() for s in job_norm}
    total_required = max(len(required_keys), 1)
    skill_ratio = min(1.0, len(matched_skills) / total_required)
    skill_score = round(45.0 + skill_ratio * 55.0, 1)

    req_years = _parse_min_years(req.jobExperience)
    if req.candidateExperienceYears >= req_years:
        exp_score = min(98.0, 82.0 + (req.candidateExperienceYears - req_years) * 4.0)
    else:
        exp_score = max(45.0, 80.0 - (req_years - req.candidateExperienceYears) * 14.0)

    edu_rank = {"大专": 1, "本科": 2, "硕士": 3, "研究生": 3, "博士": 4}
    req_edu = max((v for k, v in edu_rank.items() if k in req.jobEducation), default=2)
    cand_edu = max((v for k, v in edu_rank.items() if k in req.candidateEducation), default=2)
    edu_score = 92.0 if cand_edu >= req_edu else 70.0
    if req.jobCity and req.candidateCity and req.jobCity in req.candidateCity:
        edu_score = min(98.0, edu_score + 4.0)

    sim = similarity
    if sim is None:
        v_job = local_hashed_embedding(f"{req.jobTitle} {' '.join(req.jobSkills)} {req.jobDescription}")
        v_cand = local_hashed_embedding(f"{' '.join(req.candidateSkills)} {req.resumeSummary}")
        sim = cosine_similarity(v_job, v_cand)

    overall = round(min(100.0, max(0.0, skill_score * 0.50 + exp_score * 0.25 + edu_score * 0.15 + (sim * 100.0) * 0.10)), 1)
    rec = compute_match_recommendation(overall)

    strengths = []
    if matched_skills:
        strengths.append(f"核心技能命中 {len(matched_skills)} 项：{', '.join(matched_skills[:6])}")
    if req.candidateExperienceYears >= req_years:
        strengths.append(f"具备 {req.candidateExperienceYears} 年工作经验，满足岗位 {req.jobExperience} 要求")
    if not strengths:
        strengths.append("具备基础工程背景，可通过面试进一步核验潜力")

    gaps = []
    if missing_skills:
        gaps.append(f"尚缺部分岗位要求技能：{', '.join(missing_skills[:4])}")
    if req.candidateExperienceYears < req_years:
        gaps.append(f"工作年限（{req.candidateExperienceYears}年）略低于岗位期望（{req.jobExperience}）")
    if not gaps:
        gaps.append("核心硬性指标无明显短板，建议通过 AI 面试深挖架构与工程落地细节")

    return MatchEvaluationResult(
        overallScore=overall,
        skillScore=round(skill_score, 1),
        experienceScore=round(exp_score, 1),
        educationScore=round(edu_score, 1),
        vectorSimilarity=sim,
        matchedSkills=matched_skills,
        missingSkills=missing_skills,
        strengths=strengths,
        gaps=gaps,
        recommendation=rec,
        summary=format_match_summary(req, overall),
    )


def _score_candidate_answer(answer: str, job_skills: list[str]) -> tuple[float, str, bool]:
    clean = answer.strip()
    length = len(clean)
    skill_hits = [s for s in job_skills if s.lower() in clean.lower()]
    engineering_keywords = ["幂等", "降级", "兜底", "超时", "状态机", "异步", "kafka", "redis", "es", "向量", "langgraph", "监控", "复盘", "性能", "延迟"]
    eng_hits = [k for k in engineering_keywords if k in clean.lower()]

    score = 52.0
    if length >= 40:
        score += 12.0
    if length >= 100:
        score += 10.0
    score += min(14.0, len(skill_hits) * 4.5)
    score += min(12.0, len(eng_hits) * 3.0)
    score = round(min(96.0, score), 1)

    need_followup = length < 35 or (score < 68.0)
    if score >= 82:
        feedback = "回答结构清晰，能够结合具体工程实践与关键技术细节展开。"
    elif score >= 68:
        feedback = "基本回答了核心要点，但边界场景与量化指标可进一步补充。"
    else:
        feedback = "回答偏简略，建议结合真实场景补充根因分析、具体指标或兜底方案。"
    return score, feedback, need_followup


def fallback_interview_turn(req: InterviewTurnRequest) -> InterviewTurnData:
    skills_str = "、".join(req.jobSkills[:4]) if req.jobSkills else "微服务与 AI 智能体"

    # 首轮开场提问
    if req.currentRound == 0 or not (req.candidateAnswer and req.candidateAnswer.strip()):
        question = STAGE_QUESTION_BANK["OPENING"][0].format(job_title=req.jobTitle, skills=skills_str)
        return InterviewTurnData(
            nextStage="OPENING",
            nextRound=1,
            isCompleted=False,
            isFollowUp=False,
            question=question,
        )

    ans_score, ans_feedback, need_followup = _score_candidate_answer(req.candidateAnswer, req.jobSkills)
    all_scores = [m.score for m in req.history if m.role == "candidate" and m.score is not None]
    all_scores.append(ans_score)

    # 判断是否结束面试并生成评估报告
    if req.currentRound >= req.maxRounds:
        avg_score = round(sum(all_scores) / len(all_scores), 1)
        tech = round(min(98.0, avg_score + 2.0), 1)
        arch = round(max(50.0, avg_score - 1.5), 1)
        comm = round(min(96.0, avg_score + 1.0), 1)
        prob = round(avg_score, 1)
        if avg_score >= 85:
            rec = "STRONG_HIRE"
        elif avg_score >= 74:
            rec = "HIRE"
        elif avg_score >= 62:
            rec = "HOLD"
        else:
            rec = "NO_HIRE"

        report = InterviewEvaluationReport(
            overallScore=avg_score,
            technicalDepth=tech,
            architectureDesign=arch,
            communication=comm,
            problemSolving=prob,
            recommendation=rec,
            highlights=[
                f"完成全部 {req.currentRound} 轮面试评估，平均得分 {avg_score} 分",
                f"在【{req.jobTitle}】核心技能与工程实践上具备清晰表达",
            ],
            risks=[
                "建议终面结合业务白板进一步核验极端故障降级与高并发压测细节"
            ] if avg_score < 85 else ["整体表现稳健，无显著技术短板"],
            summary=f"候选人【{req.candidateName}】完成【{req.jobTitle}】AI 面试，综合得分 {avg_score} 分，建议结论：{RECOMMENDATION_LABELS.get(rec, rec)}。",
        )
        return InterviewTurnData(
            nextStage="CLOSING",
            nextRound=req.currentRound,
            isCompleted=True,
            isFollowUp=False,
            answerScore=ans_score,
            answerFeedback=ans_feedback,
            report=report,
        )

    # 若回答过短且未连续追问，则触发一次针对性追问（以最近一条面试官消息为准）
    last_interviewer = next((m for m in reversed(req.history) if m.role == "interviewer"), None)
    last_was_followup = bool(last_interviewer and "追问" in last_interviewer.content)
    if need_followup and not last_was_followup and req.currentRound < req.maxRounds:
        followup_q = (
            "【追问】关于你刚才提到的内容，能否进一步具体说明：你在该场景下采用了怎样的边界校验、"
            "异常降级或指标量化来验证方案在生产环境稳定落地？"
        )
        return InterviewTurnData(
            nextStage=req.currentStage,
            nextRound=req.currentRound + 1,
            isCompleted=False,
            isFollowUp=True,
            question=followup_q,
            answerScore=ans_score,
            answerFeedback=ans_feedback,
        )

    # 按当前阶段顺序推进（避免追问后跳阶段）并确保多轮面试不重复提问
    progress_stages = INTERVIEW_STAGES[:-1]
    try:
        curr_idx = progress_stages.index(req.currentStage)
    except ValueError:
        curr_idx = min(req.currentRound, len(progress_stages) - 1)
    next_stage_idx = min(curr_idx + 1, len(progress_stages) - 1)
    next_stage = progress_stages[next_stage_idx]
    asked_questions = {m.content for m in req.history if m.role == "interviewer"}
    candidates = [q.format(job_title=req.jobTitle, skills=skills_str) for q in STAGE_QUESTION_BANK[next_stage]]
    question = next((q for q in candidates if q not in asked_questions), None)
    if question is None:
        question = (
            f"（第 {req.currentRound + 1} 轮深挖）围绕【{req.jobTitle}】所需的 {skills_str}，"
            f"请结合你的实战经验分析一次关键架构权衡及其线上压测/监控验证结果。"
        )
    return InterviewTurnData(
        nextStage=next_stage,
        nextRound=req.currentRound + 1,
        isCompleted=False,
        isFollowUp=False,
        question=question,
        answerScore=ans_score,
        answerFeedback=ans_feedback,
    )


def fallback_qa(req: QARequest) -> QAData:
    q = req.question
    if req.role == "ADMIN":
        if "词典" in q or "搜索" in q or "redis" in q.lower():
            return QAData(
                answer="平台管理员可在【Redis 意图词典管理】中新增或修改 SKILL/CITY/ROLE 同义词词条，保存后会自动同步至 Python AI 服务的 Redis 意图词典缓存，实时生效。",
                intentCategory="ADMIN_DICTIONARY",
                citedSources=["管理端企业风控与词典治理"],
                suggestedActions=["维护 Redis 意图词典", "测试自然语言意图搜索"],
            )
        if "降级" in q or "监控" in q or "智能体" in q or "ai" in q.lower():
            return QAData(
                answer="在【AI 智能体健康与降级监控】面板可实时查看 7 大智能体累计调用量、LLM 成功率、程序兜底触发率以及各智能体平均耗时；当兜底率异常升高时请检查 LLM_API_KEY 与网络超时配置。",
                intentCategory="ADMIN_AI_MONITOR",
                citedSources=["管理端 AI 健康与降级监控"],
                suggestedActions=["刷新 AI 健康监控", "查看企业资质审核队列"],
            )
        return QAData(
            answer="作为平台管理员，你可以在管理端执行企业入驻风控审核、热更新 Redis 意图搜索词典、监控 7 大智能体健康与降级指标，以及发布专场招聘会。",
            intentCategory="ADMIN_GUIDE",
            citedSources=["管理端企业风控与词典治理", "管理端 AI 健康与降级监控"],
            suggestedActions=["审核待认证企业", "查看 AI 智能体监控"],
        )

    if req.role == "RECRUITER":
        if "面试" in q or "评分" in q:
            return QAData(
                answer="在候选人看板中对通过初筛的候选人发起 AI 面试邀约。候选人完成设定轮次后，你可以在【面试与 Offer】查看评估报告与问答实录。",
                intentCategory="RECRUITER_INTERVIEW",
                citedSources=["AI 面试流程与评估报告"],
                suggestedActions=["查看候选人管道", "查看 AI 面试评估报告"],
            )
        return QAData(
            answer="使用「AI 生成 JD」起草岗位描述与能力画像，确认发布后求职者即可搜索在招岗位。收到投递后，可在候选人看板中查看匹配分和待核实技能。",
            intentCategory="RECRUITER_GUIDE",
            citedSources=["招聘端 JD 生成与候选人管道", "人岗匹配与投递初筛"],
            suggestedActions=["前往发布新职位", "查看招聘漏斗数据"],
        )

    if "offer" in q.lower() or "入职" in q:
        return QAData(
            answer="在个人求职中心打开待确认的 Offer，核对薪酬和入职日期，再选择接受或婉拒。确认后可在投递进度中查看结果。",
            intentCategory="CANDIDATE_OFFER",
            citedSources=["Offer 与入职闭环"],
            suggestedActions=["查看投递进度"],
        )
    if "简历" in q or "诊断" in q:
        return QAData(
            answer="在应聘端【我的简历】中上传或填写在线简历后，点击「AI 解析与诊断」，智能体会从技能匹配度、STAR 量化成果和工程深度给出 0-100 评分与具体改写建议。",
            intentCategory="RESUME_OPTIMIZATION",
            citedSources=["人岗匹配与投递初筛"],
            suggestedActions=["立即优化简历", "体验意图职位搜索"],
        )
    if "面试" in q:
        return QAData(
            answer="收到 HR 发起的 AI 面试邀约后，可在【我的面试】进入面试房间。AI 面试官会围绕开场、基础原理、项目深挖、架构设计四个阶段提问并根据回答实时追问。",
            intentCategory="CANDIDATE_INTERVIEW",
            citedSources=["AI 面试流程与评估报告"],
            suggestedActions=["查看我的面试邀约", "查看投递进度"],
        )
    return QAData(
        answer="你好！我是职遇 JobMeet 智能助手。你可以直接用自然语言搜索职位（例如「北京 3年 Java 转 AI 25k以上」），或向我咨询简历优化、投递进度及 AI 面试准备建议。",
        intentCategory="GENERAL_QA",
        citedSources=["意图搜索与行业词典", "人岗匹配与投递初筛", "AI 面试流程与评估报告"],
        suggestedActions=["自然语言搜职位", "AI 诊断我的简历"],
    )


def fallback_analytics_forecast(req: AnalyticsForecastRequest) -> AnalyticsForecastData:
    f = req.funnel
    apply_rate = min(100.0, round((f.applicationsCount / f.jobViews) * 100, 1)) if f.jobViews > 0 else 0.0
    screen_rate = min(100.0, round((f.screenedCount / f.applicationsCount) * 100, 1)) if f.applicationsCount > 0 else 0.0
    interview_rate = min(100.0, round((f.interviewsCount / f.screenedCount) * 100, 1)) if f.screenedCount > 0 else 0.0
    offer_accept_rate = min(100.0, round((f.hiredCount / f.offersCount) * 100, 1)) if f.offersCount > 0 else 0.0
    fallback_rate = min(100.0, round((f.aiFallbackCount / f.aiCallsTotal) * 100, 2)) if f.aiCallsTotal > 0 else 0.0

    bottlenecks: list[str] = []
    recommendations: list[str] = []
    if f.jobViews > 0 and apply_rate < 15.0:
        bottlenecks.append(f"职位浏览到投递转化率偏低（{apply_rate}%），JD 吸引力或薪资带宽可能不足。")
        recommendations.append("使用 JD 生成 Agent 重写岗位亮点，明确技术栈与成长空间并同步更新 ES 标签。")
    if f.applicationsCount > 0 and screen_rate < 50.0:
        bottlenecks.append(f"AI 初筛通过率偏低（{screen_rate}%），简历流量精准度有待提升。")
        recommendations.append("在管理端补充 Redis 意图搜索行业词典同义词，提升候选人语义召回精准度。")
    if f.screenedCount > 0 and interview_rate < 55.0:
        bottlenecks.append(f"初筛到 AI 面试到面率偏低（{interview_rate}%）。")
        recommendations.append("缩短初筛通过后的邀约响应时间，通过 Kafka 通知服务及时推送面试提醒。")
    if f.offersCount > 0 and offer_accept_rate < 65.0:
        bottlenecks.append(f"Offer 接受率偏低（{offer_accept_rate}%），可能存在薪资竞争力或定级周期过长问题。")
        recommendations.append("基于 AI 面试评估报告在 48 小时内完成终面决策并前置沟通薪资预期。")
    if f.aiCallsTotal > 0 and fallback_rate > 5.0:
        bottlenecks.append(f"AI 服务降级触发率较高（{fallback_rate}%），建议检查模型超时与网关限流阈值。")
        recommendations.append("检查 LLM_API_KEY 配额或适当放宽异步 Worker 重试窗口。")

    if not bottlenecks:
        bottlenecks.append("各招聘漏斗转化率整体健康，无显著阻断性瓶颈。")
    if not recommendations:
        recommendations.append("保持当前 AI 自动化初筛与面试节奏，可针对高匹配度候选人开启快速 Offer 通道。")

    open_hc = max(1, req.openHeadcount)
    daily_hire_velocity = max(0.15, f.hiredCount / 7.0)
    predicted_days = max(5, min(60, int(round(open_hc / daily_hire_velocity))))

    return AnalyticsForecastData(
        applyRate=apply_rate,
        screenPassRate=screen_rate,
        interviewConversionRate=interview_rate,
        offerAcceptRate=offer_accept_rate,
        aiFallbackRate=fallback_rate,
        predictedFillDays=predicted_days,
        bottlenecks=bottlenecks,
        recommendations=recommendations,
        executiveSummary=(
            f"【{req.companyName}】当前投递转化率 {apply_rate}%、初筛通过率 {screen_rate}%、"
            f"AI 面试转化率 {interview_rate}%、Offer 接受率 {offer_accept_rate}%；"
            f"按当前招聘速率预计 {predicted_days} 天内完成 {req.openHeadcount} 个在招 HC 交付。"
        ),
    )
