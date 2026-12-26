import copy
import json
import re
import time
from typing import Any

from app.core.config import get_settings

ASCII_ALIAS_RE = re.compile(r"^[a-z0-9\+\#\.\-\s]+$")

DEFAULT_DICTIONARY: dict[str, dict[str, list[str]]] = {
    "SKILL": {
        "Java": ["java", "jvm", "spring", "spring boot", "springboot", "spring cloud", "spring cloud alibaba", "微服务"],
        "Python": ["python", "py", "fastapi", "django", "flask"],
        "LangGraph": ["langgraph", "lang graph", "状态图", "多智能体编排"],
        "LangChain": ["langchain", "lang chain"],
        "Agent": ["agent", "智能体", "ai应用", "大模型应用", "llm", "mcp", "tool calling"],
        "RAG": ["rag", "知识库", "检索增强", "向量检索", "embedding"],
        "Elasticsearch": ["es", "elasticsearch", "搜索引擎", "全文检索"],
        "Kafka": ["kafka", "mq", "消息队列", "rabbitmq", "rocketmq"],
        "Redis": ["redis", "缓存", "分布式锁"],
        "MySQL": ["mysql", "sql", "分库分表", "数据库"],
        "MongoDB": ["mongodb", "mongo", "文档数据库"],
        "Nacos": ["nacos", "服务发现", "配置中心"],
        "Vue3": ["vue", "vue3", "前端", "typescript", "vite"],
        "Docker": ["docker", "k8s", "kubernetes", "容器", "云原生"],
    },
    "CITY": {
        "北京": ["北京", "bj", "帝都", "海淀", "朝阳", "中关村"],
        "上海": ["上海", "sh", "魔都", "张江", "浦东"],
        "南京": ["南京", "nj", "建邺", "江宁"],
        "深圳": ["深圳", "sz", "南山", "福田"],
        "杭州": ["杭州", "hz", "余杭", "滨江"],
        "广州": ["广州", "gz", "天河"],
        "成都": ["成都", "cd", "高新区"],
    },
    "ROLE": {
        "AI应用与智能体开发工程师": ["agent开发", "智能体开发", "ai应用开发", "大模型应用", "ai工程师"],
        "Java微服务开发工程师": ["java开发", "java后端", "微服务开发", "后端开发", "服务端开发"],
        "RAG与搜索算法工程师": ["rag工程师", "搜索算法", "语义搜索", "nlp", "算法工程师"],
        "前端开发工程师": ["前端开发", "vue开发", "web前端"],
    },
}


class IntentDictionaryService:
    """行业意图词典服务：优先读取 Redis 词典缓存，Redis 不可达时自动降级到内存标准词典。"""

    REDIS_KEY = "jobmeet:intent:dict"
    CACHE_TTL_SECONDS = 5.0
    RECONNECT_BACKOFF_SECONDS = 30.0

    def __init__(self) -> None:
        self._memory_dict: dict[str, dict[str, list[str]]] = json.loads(
            json.dumps(DEFAULT_DICTIONARY, ensure_ascii=False)
        )
        self._redis = None
        self._last_redis_attempt: float = -self.RECONNECT_BACKOFF_SECONDS
        self._cache_expires_at: float = 0.0

    def _init_redis(self) -> None:
        self._last_redis_attempt = time.monotonic()
        try:
            import redis

            settings = get_settings()
            client = redis.Redis(
                host=settings.redis_host,
                port=settings.redis_port,
                password=settings.redis_password or None,
                decode_responses=True,
                socket_connect_timeout=0.5,
                socket_timeout=0.5,
            )
            client.ping()
            self._redis = client
            if not client.exists(self.REDIS_KEY):
                client.set(self.REDIS_KEY, json.dumps(self._memory_dict, ensure_ascii=False))
        except Exception:
            self._redis = None

    def _ensure_redis(self) -> None:
        if self._redis is None and (time.monotonic() - self._last_redis_attempt) >= self.RECONNECT_BACKOFF_SECONDS:
            self._init_redis()

    def _get_cached_dictionary(self) -> dict[str, dict[str, list[str]]]:
        now = time.monotonic()
        if now < self._cache_expires_at:
            return self._memory_dict
        self._ensure_redis()
        if self._redis is not None:
            try:
                raw = self._redis.get(self.REDIS_KEY)
                if raw:
                    self._memory_dict = json.loads(raw)
            except Exception:
                pass
        self._cache_expires_at = now + self.CACHE_TTL_SECONDS
        return self._memory_dict

    def get_dictionary(self) -> dict[str, dict[str, list[str]]]:
        return copy.deepcopy(self._get_cached_dictionary())

    def upsert_term(self, dict_type: str, canonical_term: str, synonyms: list[str]) -> dict[str, Any]:
        self._cache_expires_at = 0.0
        d = copy.deepcopy(self.get_dictionary())
        norm_type = dict_type.strip().upper()
        norm_term = canonical_term.strip()
        bucket = d.setdefault(norm_type, {})
        bucket[norm_term] = list(dict.fromkeys([s.lower().strip() for s in synonyms if s.strip()]))
        self._memory_dict = d
        self._cache_expires_at = time.monotonic() + self.CACHE_TTL_SECONDS
        synced_redis = False
        self._ensure_redis()
        if self._redis is not None:
            try:
                self._redis.set(self.REDIS_KEY, json.dumps(d, ensure_ascii=False))
                synced_redis = True
            except Exception:
                synced_redis = False
        return {"dictType": norm_type, "canonicalTerm": norm_term, "syncedRedis": synced_redis}

    def delete_term(self, dict_type: str, canonical_term: str) -> dict[str, Any]:
        self._cache_expires_at = 0.0
        d = copy.deepcopy(self.get_dictionary())
        norm_type = dict_type.strip().upper()
        norm_term = canonical_term.strip()
        bucket = d.get(norm_type, {})
        removed = bucket.pop(norm_term, None) is not None
        self._memory_dict = d
        self._cache_expires_at = time.monotonic() + self.CACHE_TTL_SECONDS
        synced_redis = False
        self._ensure_redis()
        if self._redis is not None:
            try:
                self._redis.set(self.REDIS_KEY, json.dumps(d, ensure_ascii=False))
                synced_redis = True
            except Exception:
                synced_redis = False
        return {"dictType": norm_type, "canonicalTerm": norm_term, "removed": removed, "syncedRedis": synced_redis}

    @staticmethod
    def _alias_pattern(alias: str, category: str) -> str:
        if ASCII_ALIAS_RE.match(alias):
            # 2 字母城市简写（如 cd/sh/bj）禁止在斜杠组合（如 ci/cd）中误匹配；技能与岗位允许斜杠分隔（如 Java/Python）
            if category == "CITY" and len(alias) <= 2:
                pattern = r"(?<![a-z0-9/])" + re.escape(alias) + r"(?![a-z0-9/])"
            else:
                pattern = r"(?<![a-z0-9])" + re.escape(alias) + r"(?![a-z0-9])"
            return pattern
        return re.escape(alias)

    @classmethod
    def _alias_matches(cls, alias: str, lowered_text: str, category: str = "") -> bool:
        alias = alias.strip().lower()
        return bool(alias and alias in lowered_text and re.search(cls._alias_pattern(alias, category), lowered_text))

    def without_city(self, query: str, city: str) -> str:
        """按词典识别时的分词边界去掉城市原词，保留未知职位和公司名。"""
        aliases = self._get_cached_dictionary().get("CITY", {}).get(city, [])
        terms = sorted({term.strip().lower() for term in [city, *aliases] if term.strip()}, key=len, reverse=True)
        pattern = "|".join(self._alias_pattern(term, "CITY") for term in terms)
        return re.sub(f"(?:{pattern})市?", " ", query, flags=re.IGNORECASE).strip() if pattern else query

    def match_terms(self, text: str) -> dict[str, list[str]]:
        lowered = text.lower()
        d = self._get_cached_dictionary()
        matched: dict[str, list[str]] = {"SKILL": [], "CITY": [], "ROLE": []}
        for category, mapping in d.items():
            hits: list[str] = []
            for canonical, aliases in mapping.items():
                candidates = [canonical.lower(), *aliases]
                if any(self._alias_matches(alias, lowered, category) for alias in candidates):
                    hits.append(canonical)
            matched[category] = hits
        return matched


dict_service = IntentDictionaryService()
