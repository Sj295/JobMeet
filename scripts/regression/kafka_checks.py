"""Kafka functional tests for the local disposable broker only."""

import asyncio
from concurrent.futures import ThreadPoolExecutor
import json
import time
from uuid import uuid4

from aiokafka import AIOKafkaProducer
from checks import application


def eventually(fetch, ready):
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        data = fetch()
        if ready(data):
            return data
        time.sleep(0.25)
    raise AssertionError("消息未在 25 秒内完成处理")


async def events(topic, values):
    async with AIOKafkaProducer(bootstrap_servers="127.0.0.1:19092") as producer:
        for value in values:
            raw = json.dumps(value).encode() if value is not None else None
            await producer.send_and_wait(topic, raw, key=b"qa")


def test_notification_deduplication(api):
    who, uid = api.signup("CANDIDATE")
    event = dict(eventId=uuid4().hex, userId=uid, title="QA", content="TEST-ONLY", category="system")
    last = {**event, "eventId": uuid4().hex}
    asyncio.run(events("notification.dispatch", [event, event, last]))
    messages = eventually(lambda: api(who, "GET", "/notifications"), lambda data: len(data) >= 2)
    assert len(messages) == 2 and {m["eventId"] for m in messages} == {event["eventId"], last["eventId"]}


def test_kafka_callbacks_and_idempotent_replay(api):
    asyncio.run(events("application.submitted", [None]))
    samples = [application(api) for _ in range(8)]

    def submit(pair):
        who, data = pair
        return who, api(who, "POST", "/applications", data)["id"]

    with ThreadPoolExecutor(4) as pool:
        items = list(pool.map(submit, samples))
    for who, aid in items:
        path = f"/applications/{aid}"
        entries = eventually(
            lambda: api(who, "GET", path + "/logs"),
            lambda log: any(row["eventId"] == f"match-{aid}" for row in log),
        )
        assert any(row["eventId"] == f"kafka-match-{aid}" for row in entries)
        app = api(who, "GET", path)
        assert app["status"] == "SCREENED" and app["matchScore"] is not None
    who, aid = items[0]
    replay = dict(applicationId=aid, eventId=f"match-{aid}", jobTitle="QA")
    before = api(None, "GET", "/ai/metrics")["totalCalls"]
    asyncio.run(events("application.submitted", [replay]))
    eventually(lambda: api(None, "GET", "/ai/metrics"), lambda m: m["totalCalls"] > before)
    assert sum(row["eventId"] == f"match-{aid}" for row in api(who, "GET", f"/applications/{aid}/logs")) == 1
