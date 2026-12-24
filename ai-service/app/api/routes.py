import asyncio
import hmac
from io import BytesIO
from fastapi import APIRouter, File, Form, Header, HTTPException, UploadFile
from pydantic import BaseModel

from app.agents.analytics_agent import run_analytics_agent
from app.agents.intent_search_agent import run_intent_search_agent
from app.agents.interview_agent import run_interview_agent
from app.agents.jd_agent import run_jd_agent
from app.agents.matching_agent import run_matching_agent
from app.agents.qa_agent import run_qa_agent
from app.agents.resume_agent import run_resume_agent
from app.core.config import get_settings
from app.core.embeddings import get_last_embedding_error
from app.core.llm_factory import get_last_llm_error
from app.core.metrics import metrics_store
from app.core.redis_dict import dict_service
from app.schemas.contracts import (
    AnalyticsForecastRequest,
    AnalyticsForecastResponse,
    IntentSearchRequest,
    IntentSearchResponse,
    InterviewTurnRequest,
    InterviewTurnResponse,
    JDGenerateRequest,
    JDGenerateResponse,
    MatchEvaluateRequest,
    MatchEvaluateResponse,
    QARequest,
    QAResponse,
    ResumeParseRequest,
    ResumeParseResponse,
)

router = APIRouter(prefix="/api/v1", tags=["JobMeet AI Agents"])


ALLOWED_DICT_TYPES = {"SKILL", "CITY", "ROLE", "BENEFIT"}
ALLOWED_TEXT_EXTENSIONS = {".txt", ".md", ".csv"}
MAX_RESUME_UPLOAD_BYTES = 10 * 1024 * 1024


def _is_valid_internal_token(token: str | None) -> bool:
    if not token:
        return False
    return hmac.compare_digest(token, get_settings().internal_callback_token)


def _decode_text_bytes(content: bytes) -> str:
    for enc in ("utf-8-sig", "gb18030"):
        try:
            return content.decode(enc)
        except UnicodeDecodeError:
            continue
    return content.decode("utf-8", errors="ignore")


def _extract_resume_text_sync(filename: str, content: bytes) -> str:
    if filename.endswith(".pdf"):
        from pypdf import PdfReader

        reader = PdfReader(BytesIO(content))
        return "\n".join(page.extract_text() or "" for page in reader.pages)
    if filename.endswith(".docx"):
        from docx import Document

        doc = Document(BytesIO(content))
        chunks = [p.text.strip() for p in doc.paragraphs if p.text.strip()]
        for table in doc.tables:
            for row in table.rows:
                seen_cells: set[int] = set()
                row_cells: list[str] = []
                for cell in row.cells:
                    cell_id = id(cell._tc)
                    if cell_id in seen_cells:
                        continue
                    seen_cells.add(cell_id)
                    cell_text = cell.text.strip()
                    if cell_text:
                        row_cells.append(cell_text)
                if row_cells:
                    chunks.append(" ".join(row_cells))
        # 补充提取常见中文简历模板中位于文本框 (w:txbxContent) 的内容
        existing = "\n".join(chunks)
        for txbx in doc.element.body.iter():
            if txbx.tag.endswith("}txbxContent"):
                texts = [t.text.strip() for t in txbx.iter() if t.tag.endswith("}t") and t.text and t.text.strip()]
                if texts:
                    joined = " ".join(texts)
                    if joined not in existing:
                        chunks.append(joined)
        return "\n".join(chunks)
    return _decode_text_bytes(content)


class DictUpsertRequest(BaseModel):
    dictType: str
    canonicalTerm: str
    synonyms: list[str]


class DictDeleteRequest(BaseModel):
    dictType: str
    canonicalTerm: str


@router.get("/health")
async def health():
    settings = get_settings()
    return {
        "status": "UP",
        "service": settings.app_name,
        "version": settings.app_version,
        "llmConfigured": settings.llm_available,
        "llmBaseUrl": settings.llm_base_url,
        "llmModel": settings.llm_model,
        "lastLlmError": get_last_llm_error(),
        "embeddingConfigured": settings.embedding_available,
        "embeddingModel": settings.embedding_model,
        "lastEmbeddingError": get_last_embedding_error(),
        "mode": "llm" if settings.llm_available else "deterministic-fallback",
        "agents": [
            "jd_agent",
            "intent_search_agent",
            "resume_agent",
            "matching_agent",
            "interview_agent",
            "qa_agent",
            "analytics_agent",
        ],
    }


@router.get("/metrics")
async def metrics():
    return metrics_store.snapshot()


@router.get("/dict")
async def get_intent_dict():
    return dict_service.get_dictionary()


@router.post("/dict")
async def upsert_intent_dict(req: DictUpsertRequest):
    dict_type = req.dictType.strip().upper()
    if dict_type not in ALLOWED_DICT_TYPES:
        raise HTTPException(status_code=400, detail=f"不支持的词典类型: {req.dictType}")
    if not req.canonicalTerm.strip():
        raise HTTPException(status_code=400, detail="标准词不能为空")
    return dict_service.upsert_term(dict_type, req.canonicalTerm, req.synonyms)


@router.post("/dict/delete")
async def delete_intent_dict(req: DictDeleteRequest):
    dict_type = req.dictType.strip().upper()
    if dict_type not in ALLOWED_DICT_TYPES:
        raise HTTPException(status_code=400, detail=f"不支持的词典类型: {req.dictType}")
    if not req.canonicalTerm.strip():
        raise HTTPException(status_code=400, detail="标准词不能为空")
    return dict_service.delete_term(dict_type, req.canonicalTerm)


@router.post("/jd/generate", response_model=JDGenerateResponse)
async def generate_jd(req: JDGenerateRequest):
    return await run_jd_agent(req)


@router.post("/search/intent", response_model=IntentSearchResponse)
async def parse_search_intent(req: IntentSearchRequest):
    return await run_intent_search_agent(req)


@router.post("/resume/parse", response_model=ResumeParseResponse)
async def parse_resume(req: ResumeParseRequest):
    return await run_resume_agent(req)


@router.post("/resume/parse-file", response_model=ResumeParseResponse)
async def parse_resume_file(
    file: UploadFile = File(...),
    targetRole: str = Form("AI应用与智能体开发工程师"),
):
    content = await file.read(MAX_RESUME_UPLOAD_BYTES + 1)
    if len(content) > MAX_RESUME_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="上传文件大小不能超过 10MB")

    filename = (file.filename or "").lower()
    if filename.endswith(".doc"):
        raise HTTPException(status_code=400, detail="暂不支持旧版 .doc 格式，请转换为 .docx 或 .pdf 后上传")
    if not (filename.endswith(".pdf") or filename.endswith(".docx")):
        ext = "." + filename.rsplit(".", 1)[-1] if "." in filename else ""
        if ext and ext not in ALLOWED_TEXT_EXTENSIONS:
            raise HTTPException(status_code=400, detail=f"不支持的文件格式 {ext}，仅支持 .pdf/.docx/.txt/.md")
        if not ext and b"\x00" in content[:1024]:
            raise HTTPException(status_code=400, detail="不支持二进制文件，仅支持 .pdf/.docx/.txt/.md")

    try:
        raw_text = await asyncio.to_thread(_extract_resume_text_sync, filename, content)
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"简历文件解析失败，请确认文件未损坏: {type(exc).__name__}") from exc

    if len(raw_text.strip()) < 5:
        raise HTTPException(status_code=400, detail="无法从上传文件中提取有效简历文本")
    parsed_resp = await run_resume_agent(ResumeParseRequest(rawText=raw_text, targetRole=targetRole))
    return parsed_resp.model_copy(
        update={"data": parsed_resp.data.model_copy(update={"rawText": raw_text.strip()[:8000]})}
    )


@router.post("/match/evaluate", response_model=MatchEvaluateResponse)
async def evaluate_match(
    req: MatchEvaluateRequest,
    x_internal_token: str | None = Header(default=None, alias="X-Internal-Token"),
):
    return await run_matching_agent(req, callback_authorized=_is_valid_internal_token(x_internal_token))


@router.post("/interview/turn", response_model=InterviewTurnResponse)
async def interview_turn(
    req: InterviewTurnRequest,
    x_internal_token: str | None = Header(default=None, alias="X-Internal-Token"),
):
    if req.currentRound > 0 and not (req.candidateAnswer and req.candidateAnswer.strip()):
        raise HTTPException(status_code=400, detail="当前轮次需要提供候选人回答内容")
    return await run_interview_agent(req, callback_authorized=_is_valid_internal_token(x_internal_token))


@router.post("/qa/chat", response_model=QAResponse)
async def qa_chat(
    req: QARequest,
    x_user_role: str | None = Header(default=None, alias="X-User-Role"),
):
    effective_req = req
    if x_user_role:
        hdr_role = x_user_role.strip().upper()
        if hdr_role in {"CANDIDATE", "RECRUITER", "ADMIN"}:
            if hdr_role != "ADMIN" and req.role != hdr_role:
                effective_req = req.model_copy(update={"role": hdr_role})
        else:
            effective_req = req.model_copy(update={"role": "CANDIDATE"})
    return await run_qa_agent(effective_req)


@router.post("/analytics/forecast", response_model=AnalyticsForecastResponse)
async def analytics_forecast(req: AnalyticsForecastRequest):
    return await run_analytics_agent(req)
