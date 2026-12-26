from typing import Annotated, Any, Literal

from pydantic import BaseModel, Field, StringConstraints, model_validator

NonBlank = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]


class AgentEnvelope(BaseModel):
    engine: Literal["llm", "fallback"] = "fallback"
    degraded: bool = False
    latencyMs: float = 0.0
    traceNodes: list[str] = Field(default_factory=list)


# ---------- 1. JD 生成与画像 Agent ----------
class JDGenerateRequest(BaseModel):
    title: str = Field(..., min_length=2, description="岗位名称")
    companyName: str = "星云智创科技有限公司"
    city: str = "北京"
    experienceYears: str = "3-5年"
    education: str = "本科"
    salaryMin: int = Field(default=20, ge=1)
    salaryMax: int = Field(default=35, ge=1)
    keywords: list[str] = Field(default_factory=list)
    extraRequirements: str = ""

    @model_validator(mode="after")
    def validate_salary_range(self) -> "JDGenerateRequest":
        if self.salaryMax < self.salaryMin:
            raise ValueError("salaryMax must be greater than or equal to salaryMin")
        return self


class JobPersona(BaseModel):
    skillWeight: float = 0.5
    experienceWeight: float = 0.25
    educationWeight: float = 0.15
    domainWeight: float = 0.10
    coreSkills: list[str] = Field(default_factory=list)
    bonusSkills: list[str] = Field(default_factory=list)
    idealProfile: str = ""


class JDGeneratedBody(BaseModel):
    title: str
    description: str = Field(min_length=1)
    requirements: str = Field(min_length=1)
    skills: list[str]
    persona: JobPersona
    complianceNotes: list[str] = Field(default_factory=list)


class JDGenerateResponse(AgentEnvelope):
    data: JDGeneratedBody


# ---------- 2. 意图识别与搜索 Agent ----------
class IntentSearchRequest(BaseModel):
    query: NonBlank
    candidateSkills: list[str] = Field(default_factory=list)
    topK: int = Field(default=10, ge=1, le=50)


class ParsedIntent(BaseModel):
    intentType: Literal["JOB_SEARCH", "SALARY_INQUIRY", "COMPANY_INQUIRY", "CAREER_ADVICE"] = "JOB_SEARCH"
    normalizedQuery: str
    city: str | None = None
    queryWithoutCity: str | None = None
    roles: list[str] = Field(default_factory=list)
    skills: list[str] = Field(default_factory=list)
    salaryMin: int | None = None
    salaryMax: int | None = None
    experienceYears: str | None = None
    queryVector: list[float] = Field(default_factory=list)
    esFilterHint: dict[str, Any] = Field(default_factory=dict)


class IntentSearchResponse(AgentEnvelope):
    data: ParsedIntent


# ---------- 3. 简历解析与诊断 Agent ----------
class ResumeParseRequest(BaseModel):
    rawText: Annotated[str, StringConstraints(strip_whitespace=True, min_length=5)]
    targetRole: str = "AI应用与智能体开发工程师"
    jobDescription: str = Field(default="", max_length=4000)


class ResumeDiagnosis(BaseModel):
    score: int = Field(ge=0, le=100)
    strengths: list[str]
    issues: list[str]
    suggestions: list[str]


class ParsedResumeData(BaseModel):
    fullName: str
    city: str
    experienceYears: int
    education: str
    phone: str | None = None
    email: str | None = None
    skills: list[str]
    summary: str
    rawText: str | None = None
    diagnosis: ResumeDiagnosis


class ResumeParseResponse(AgentEnvelope):
    data: ParsedResumeData


# ---------- 4. 人岗匹配与评估 Agent ----------
class MatchEvaluateRequest(BaseModel):
    applicationId: int | None = None
    eventId: str | None = None
    callbackUrl: str | None = None
    jobTitle: NonBlank
    jobCity: str = "北京"
    jobExperience: str = "3-5年"
    jobEducation: str = "本科"
    jobSkills: list[str] = Field(default_factory=list)
    jobDescription: str = ""
    candidateName: str = "候选人"
    candidateCity: str = "北京"
    candidateExperienceYears: int = 3
    candidateEducation: str = "本科"
    candidateSkills: list[str] = Field(default_factory=list)
    resumeSummary: str = ""


class MatchEvaluationResult(BaseModel):
    overallScore: float = Field(ge=0, le=100)
    skillScore: float = Field(ge=0, le=100)
    experienceScore: float = Field(ge=0, le=100)
    educationScore: float = Field(ge=0, le=100)
    vectorSimilarity: float = Field(ge=0, le=1)
    matchedSkills: list[str] = Field(default_factory=list)
    missingSkills: list[str] = Field(default_factory=list)
    strengths: list[str] = Field(default_factory=list)
    gaps: list[str] = Field(default_factory=list)
    recommendation: Literal["STRONG_RECOMMEND", "RECOMMEND", "BORDERLINE", "NOT_RECOMMEND"]
    summary: str


class MatchEvaluateResponse(AgentEnvelope):
    data: MatchEvaluationResult
    callbackDelivered: bool | None = None


# ---------- 5. AI 面试官 Agent ----------
class InterviewMessage(BaseModel):
    role: Literal["interviewer", "candidate"]
    stage: str = "OPENING"
    content: str
    score: float | None = None


class InterviewTurnRequest(BaseModel):
    interviewId: int
    applicationId: int | None = None
    jobTitle: NonBlank
    jobSkills: list[str] = Field(default_factory=list)
    candidateName: str = "候选人"
    resumeSummary: str = ""
    currentStage: str = "OPENING"
    currentRound: int = Field(default=0, ge=0)
    maxRounds: int = Field(default=5, ge=1, le=10)
    history: list[InterviewMessage] = Field(default_factory=list)
    candidateAnswer: str | None = None
    callbackUrl: str | None = None


class InterviewEvaluationReport(BaseModel):
    overallScore: float = Field(ge=0, le=100)
    technicalDepth: float = Field(ge=0, le=100)
    architectureDesign: float = Field(ge=0, le=100)
    communication: float = Field(ge=0, le=100)
    problemSolving: float = Field(ge=0, le=100)
    recommendation: Literal["STRONG_HIRE", "HIRE", "HOLD", "NO_HIRE"]
    highlights: list[str]
    risks: list[str]
    summary: str


class InterviewTurnData(BaseModel):
    nextStage: str
    nextRound: int
    isCompleted: bool
    isFollowUp: bool = False
    question: str | None = None
    answerScore: float | None = Field(default=None, ge=0, le=100)
    answerFeedback: str | None = None
    report: InterviewEvaluationReport | None = None


class InterviewTurnResponse(AgentEnvelope):
    data: InterviewTurnData
    callbackDelivered: bool | None = None


# ---------- 6. 招聘智能问答 Agent ----------
class QAHistoryItem(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1, max_length=1500)


class QARequest(BaseModel):
    role: Literal["CANDIDATE", "RECRUITER", "ADMIN"] = "CANDIDATE"
    question: NonBlank
    context: dict[str, Any] = Field(default_factory=dict)
    history: list[QAHistoryItem] = Field(default_factory=list, max_length=6)


class QAData(BaseModel):
    answer: str
    intentCategory: str
    citedSources: list[str] = Field(default_factory=list)
    suggestedActions: list[str] = Field(default_factory=list)


class QAResponse(AgentEnvelope):
    data: QAData


# ---------- 7. 招聘数据分析与预测 Agent ----------
class FunnelSnapshot(BaseModel):
    jobViews: int = 0
    applicationsCount: int = 0
    screenedCount: int = 0
    interviewsCount: int = 0
    offersCount: int = 0
    hiredCount: int = 0
    avgMatchScore: float = 0.0
    aiCallsTotal: int = 0
    aiFallbackCount: int = 0


class AnalyticsForecastRequest(BaseModel):
    companyName: str = "平台全局"
    openHeadcount: int = Field(default=5, ge=1)
    funnel: FunnelSnapshot


class AnalyticsForecastData(BaseModel):
    applyRate: float
    screenPassRate: float
    interviewConversionRate: float
    offerAcceptRate: float
    aiFallbackRate: float
    predictedFillDays: int
    bottlenecks: list[str]
    recommendations: list[str]
    executiveSummary: str


class AnalyticsForecastResponse(AgentEnvelope):
    data: AnalyticsForecastData
