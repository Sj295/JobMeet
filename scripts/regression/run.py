"""Build the Java jars first. Run this script with ai-service/.venv/bin/python."""

import argparse
from pathlib import Path
import subprocess
import sys

from recovery import verify_kafka_outage, verify_outages
from stack import ROOT, Stack

HERE = Path(__file__).resolve().parent


def execute(*cmd):
    subprocess.run(cmd, cwd=ROOT, check=True)


def main():
    parser = argparse.ArgumentParser(description="在独立回环端口与临时数据库中测试，自动清理测试进程和容器")
    parser.add_argument("--browser", action="store_true", help="使用 playwright-core 和本机 Chrome 测试三端")
    parser.add_argument("--kafka", action="store_true", help="启动本机缓存的 Kafka 镜像并注入回调故障")
    parser.add_argument("--nacos", action="store_true", help="验证临时 Nacos 中的 Java 服务注册")
    parser.add_argument(
        "--bailian", action="store_true", help="额外运行一次付费百炼全流程，仅使用合成测试样本"
    )
    args = parser.parse_args()
    with Stack() as stack:
        stack.start()
        execute(sys.executable, "-m", "pytest", "-q", "--tb=short", HERE / "checks.py")
        if args.browser:
            execute("node", HERE / "browser.cjs")
        verify_outages(stack)
        if args.kafka:
            stack.kafka()
            execute(sys.executable, "-m", "pytest", "-q", "--tb=short", HERE / "kafka_checks.py")
            verify_kafka_outage(stack)
            stack.env["KAFKA_ENABLED"] = "false"
            stack.restart("ai", "application", "notification", "job")
        if args.nacos:
            stack.nacos()
        if args.bailian:
            stack.restart("ai", live=True)
            execute(
                sys.executable, "-u", ROOT / "scripts/e2e-verify.py", "--bailian", "--port-offset", "10000"
            )
    print("回归结束，临时服务与容器已清理")


if __name__ == "__main__":
    main()
