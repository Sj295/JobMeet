import asyncio
import json
import logging

from app.agents.matching_agent import run_matching_agent
from app.core.config import get_settings
from app.schemas.contracts import MatchEvaluateRequest

logger = logging.getLogger(__name__)


class KafkaAIWorker:
    """消费 Kafka `application.submitted` 事件，异步执行人岗匹配智能体并幂等回调 Java 服务。"""

    def __init__(self) -> None:
        self._task: asyncio.Task | None = None
        self._running = False

    async def start(self) -> None:
        settings = get_settings()
        if not settings.kafka_enabled:
            logger.info("Kafka worker disabled (KAFKA_ENABLED=false); sync/HTTP callback mode active.")
            return
        self._running = True
        self._task = asyncio.create_task(self._consume_loop())

    async def stop(self) -> None:
        self._running = False
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass

    async def _consume_loop(self) -> None:
        settings = get_settings()
        try:
            from aiokafka import AIOKafkaConsumer
        except ImportError:
            logger.warning("aiokafka not installed; skipping Kafka worker loop.")
            return

        consumer = AIOKafkaConsumer(
            "application.submitted",
            bootstrap_servers=settings.kafka_bootstrap_servers,
            group_id="jobmeet-ai-matching-workers",
            auto_offset_reset="earliest",
        )
        try:
            await consumer.start()
            logger.info("KafkaAIWorker subscribed to application.submitted")
            async for msg in consumer:
                if not self._running:
                    break
                try:
                    payload = json.loads(msg.value.decode("utf-8"))
                    app_id = payload.get("applicationId")
                    callback_url = payload.get("callbackUrl") or (
                        f"{settings.application_service_url.rstrip('/')}/internal/applications/{app_id}/match-callback"
                        if app_id is not None
                        else None
                    )
                    exp_val = payload.get("candidateExperienceYears")
                    req = MatchEvaluateRequest(
                        applicationId=app_id,
                        eventId=payload.get("eventId"),
                        callbackUrl=callback_url,
                        jobTitle=payload.get("jobTitle") or "技术岗位",
                        jobCity=payload.get("jobCity") or "北京",
                        jobExperience=payload.get("jobExperience") or "3-5年",
                        jobEducation=payload.get("jobEducation") or "本科",
                        jobSkills=payload.get("jobSkills") or [],
                        jobDescription=payload.get("jobDescription") or "",
                        candidateName=payload.get("candidateName") or "候选人",
                        candidateCity=payload.get("candidateCity") or "北京",
                        candidateExperienceYears=int(exp_val) if exp_val is not None else 3,
                        candidateEducation=payload.get("candidateEducation") or "本科",
                        candidateSkills=payload.get("candidateSkills") or [],
                        resumeSummary=payload.get("resumeSummary") or "",
                    )
                    await run_matching_agent(req)
                except Exception as exc:
                    logger.exception("Failed processing Kafka message: %s", exc)
        except Exception as exc:
            logger.warning("KafkaAIWorker stopped due to connection issue: %s", exc)
        finally:
            try:
                await consumer.stop()
            except Exception:
                pass


kafka_worker = KafkaAIWorker()
