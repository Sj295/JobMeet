import asyncio
import logging

from pydantic import ValidationError

from app.agents.matching_agent import run_matching_agent
from app.core.callback import post_internal_callback
from app.core.config import get_settings
from app.schemas.contracts import MatchEvaluateRequest

logger = logging.getLogger(__name__)


class KafkaAIWorker:
    """消费投递事件，在 Java 确认评分入库之后再提交消费进度。"""

    def __init__(self) -> None:
        self._task: asyncio.Task | None = None

    async def start(self) -> None:
        if not get_settings().kafka_enabled:
            logger.info("Kafka worker disabled (KAFKA_ENABLED=false); sync/HTTP callback mode active.")
            return
        if self._task is None or self._task.done():
            self._task = asyncio.create_task(self._consume_loop())

    async def stop(self) -> None:
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            self._task = None

    async def _deliver(self, raw: bytes) -> None:
        try:
            req = MatchEvaluateRequest.model_validate_json(raw)
        except ValidationError:
            logger.warning("Skipped invalid application event")
            return
        if not req.applicationId or req.applicationId < 0:
            logger.warning("Skipped event without an application ID")
            return

        # 仅向配置的投递服务回调，消息体不能改变内部凭证的发送地址。
        base = get_settings().application_service_url.rstrip("/")
        url = f"{base}/internal/applications/{req.applicationId}/match-callback"
        result = await run_matching_agent(req.model_copy(update={"callbackUrl": None}))
        payload = {
            "applicationId": req.applicationId,
            "eventId": req.eventId or f"match-{req.applicationId}",
            "matchScore": result.data.overallScore,
            "engine": result.engine,
            "detail": result.data.model_dump(),
        }
        # 短暂故障只重发同一份报告。重连时未提交的消息由 Kafka 重投。
        for delay in (0, 1, 2, 4, 8, 16):
            await asyncio.sleep(delay)
            if await post_internal_callback(url, payload, retries=2):
                return
        raise RuntimeError("Score callback unavailable")

    async def _consume_loop(self) -> None:
        try:
            from aiokafka import AIOKafkaConsumer, TopicPartition
        except ImportError:
            logger.error("Kafka requires the infra dependencies; run make ai-install")
            return

        backoff = 1
        while True:
            consumer = AIOKafkaConsumer(
                "application.submitted",
                bootstrap_servers=get_settings().kafka_bootstrap_servers,
                group_id="jobmeet-ai-matching-workers",
                auto_offset_reset="earliest",
                enable_auto_commit=False,
            )
            try:
                await consumer.start()
                logger.info("KafkaAIWorker subscribed to application.submitted")
                async for msg in consumer:
                    if msg.value is not None:
                        await self._deliver(msg.value)
                    tp = TopicPartition(msg.topic, msg.partition)
                    await consumer.commit({tp: msg.offset + 1})
                    backoff = 1
            except Exception as exc:
                logger.warning("Kafka consumer reconnecting in %ds (%s)", backoff, type(exc).__name__)
            finally:
                try:
                    await consumer.stop()
                except Exception as exc:
                    logger.warning("Kafka shutdown failed (%s)", type(exc).__name__)
            await asyncio.sleep(backoff)
            backoff = min(backoff * 2, 30)


kafka_worker = KafkaAIWorker()
