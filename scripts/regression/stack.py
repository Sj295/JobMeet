"""Isolated loopback fixture. No reads or writes to the user's existing DB/Redis."""

from contextlib import ExitStack
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
from tempfile import TemporaryDirectory
import time

ROOT = Path(__file__).resolve().parents[2]
LOGS = ROOT / ".runtime-logs" / "regression"
SERVICES = {
    "gateway": 18080,
    "bff": 18081,
    **{
        name: 28101 + i
        for i, name in enumerate(
            "user company job resume application interview jobfair notification analytics".split()
        )
    },
}
FRONTS = {"recruiter": 15173, "candidate": 15174, "admin": 15175}


def listening(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=0.4):
            return True
    except OSError:
        return False


def terminate(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=8)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


class Stack(ExitStack):
    def __init__(self):
        super().__init__()
        self.processes = {}
        self.base = {
            k: os.environ[k]
            for k in ("PATH", "HOME", "LANG", "JAVA_HOME", "USER", "TMPDIR")
            if k in os.environ
        }
        self.env = dict(
            self.base,
            JWT_SECRET=secrets.token_hex(32),
            INTERNAL_CALLBACK_TOKEN=secrets.token_hex(32),
            MYSQL_PORT="13306",
            MYSQL_USER="root",
            MYSQL_PASSWORD=secrets.token_hex(24),
            REDIS_PORT="16379",
            SERVER_ADDRESS="127.0.0.1",
            KAFKA_ENABLED="false",
            NACOS_ENABLED="false",
            SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE="4",
            KAFKA_BOOTSTRAP_SERVERS="127.0.0.1:19092",
        )
        for name, port in {**SERVICES, "ai": 18200}.items():
            self.env[name.upper() + "_SERVICE_URL"] = f"http://127.0.0.1:{port}"

    def container(self, name, port, image, options, **env):
        container_id = subprocess.check_output(
            [
                "docker",
                "run",
                "--pull=never",
                "--rm",
                "-d",
                "--name",
                "jobmeet-qa-" + name,
                "-p",
                f"127.0.0.1:{10000 + port}:{port}",
                *options,
                image,
            ],
            text=True,
            env={**self.base, **env},
        ).strip()
        self.callback(subprocess.run, ["docker", "stop", container_id], stdout=subprocess.DEVNULL)
        return container_id

    def start(self):
        for port in (13306, 16379, 18200, *SERVICES.values(), *FRONTS.values()):
            if listening(port):
                raise RuntimeError(f"测试端口 {port} 已被占用")
        LOGS.mkdir(parents=True, exist_ok=True)
        self.tmp = Path(self.enter_context(TemporaryDirectory()))
        mysql = self.container(
            "mysql",
            3306,
            "mysql:8.4",
            ["-e", "MYSQL_ROOT_PASSWORD", "-v", f"{ROOT}/deploy/mysql/init:/docker-entrypoint-initdb.d:ro"],
            MYSQL_ROOT_PASSWORD=self.env["MYSQL_PASSWORD"],
        )
        self.container("redis", 6379, "redis:7.4-alpine", [])
        for _ in range(80):
            if (
                subprocess.run(
                    ["docker", "exec", mysql, "mysqladmin", "ping", "--silent", "-h", "127.0.0.1"],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                ).returncode
                == 0
            ):
                break
            time.sleep(1)
        else:
            raise RuntimeError("测试 MySQL 未就绪")
        self.restart("ai", *SERVICES, *FRONTS)

    def launch(self, name, command, env, cwd=ROOT):
        with (LOGS / (name + ".log")).open("wb") as log:
            p = subprocess.Popen(
                command,
                cwd=cwd,
                env=env,
                stdin=subprocess.DEVNULL,
                stdout=log,
                stderr=subprocess.STDOUT,
                start_new_session=True,
            )
        self.callback(terminate, p)
        self.processes[name] = p

    def stop(self, *names):
        for name in names:
            if name in self.processes:
                terminate(self.processes.pop(name))

    def restart(self, *names, live=False):
        self.stop(*names)
        for name in names:
            if name == "ai":
                env = {
                    **self.base,
                    **{
                        k: self.env[k]
                        for k in (
                            "INTERNAL_CALLBACK_TOKEN",
                            "APPLICATION_SERVICE_URL",
                            "INTERVIEW_SERVICE_URL",
                            "REDIS_PORT",
                            "KAFKA_ENABLED",
                            "KAFKA_BOOTSTRAP_SERVERS",
                        )
                    },
                }
                env.update(AI_FORCE_FALLBACK="false" if live else "true", REDIS_HOST="127.0.0.1")
                if live:
                    key = os.environ["DASHSCOPE_API_KEY"]
                    env.update(
                        LLM_API_KEY=key,
                        EMBEDDING_API_KEY=key,
                        LLM_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1",
                        EMBEDDING_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1",
                        LLM_MODEL="deepseek-v4.1-flash-1214",
                        EMBEDDING_MODEL="text-embedding-v3",
                    )
                self.launch(
                    name,
                    [
                        sys.executable,
                        "-m",
                        "uvicorn",
                        "app.main:app",
                        "--host",
                        "127.0.0.1",
                        "--port",
                        "18200",
                    ],
                    env,
                    ROOT / "ai-service",
                )
            elif name in FRONTS:
                self.launch(
                    name,
                    [
                        "node",
                        "--input-type=module",
                        "-e",
                        """
                    import { createServer } from 'vite';
                    const server=await createServer({cacheDir:process.env.QA_CACHE,
                      server:{host:'127.0.0.1',strictPort:true,port:Number(process.env.QA_PORT),
                      proxy:{'/api':{target:'http://127.0.0.1:18080'}}}});
                    await server.listen();
                """,
                    ],
                    {**self.base, "QA_PORT": str(FRONTS[name]), "QA_CACHE": str(self.tmp / name)},
                    ROOT / "frontend" / (name + "-web"),
                )
            else:
                module = "recruit-" + name + ("" if name in ("gateway", "bff") else "-service")
                jar = self.tmp / (module + ".jar")
                shutil.copyfile(ROOT / "backend-java" / module / "target" / (module + "-1.0.0.jar"), jar)
                self.launch(
                    name,
                    ["java", "-Xms48m", "-Xmx192m", "-XX:ActiveProcessorCount=2", "-jar", str(jar)],
                    {**self.env, "SERVER_PORT": str(SERVICES[name])},
                )
        deadline = time.monotonic() + 90
        for name in names:
            port = {**SERVICES, **FRONTS, "ai": 18200}[name]
            while not listening(port):
                if self.processes[name].poll() is not None or time.monotonic() > deadline:
                    raise RuntimeError(f"{name} 未启动，查看 {LOGS}/{name}.log")
                time.sleep(0.25)
        print("就绪", *names, flush=True)

    def kafka(self):
        options = []
        for key, value in dict(
            NODE_ID="1",
            PROCESS_ROLES="broker,controller",
            LISTENERS="PLAINTEXT://:9092,CONTROLLER://:9093",
            ADVERTISED_LISTENERS="PLAINTEXT://127.0.0.1:19092",
            LISTENER_SECURITY_PROTOCOL_MAP="PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT",
            CONTROLLER_LISTENER_NAMES="CONTROLLER",
            CONTROLLER_QUORUM_VOTERS="1@127.0.0.1:9093",
            OFFSETS_TOPIC_REPLICATION_FACTOR="1",
            GROUP_INITIAL_REBALANCE_DELAY_MS="0",
        ).items():
            options.extend(["-e", f"KAFKA_{key}={value}"])
        if listening(19092):
            raise RuntimeError("测试 Kafka 端口被占用")
        self.container("kafka", 9092, "apache/kafka:3.7.1", options)
        for _ in range(60):
            if listening(19092):
                break
            time.sleep(1)
        self.env["KAFKA_ENABLED"] = "true"
        self.restart("ai", "application", "notification", "job")

    def nacos(self):
        import httpx

        if listening(18848) or listening(19848):
            raise RuntimeError("测试 Nacos 端口被占用")
        self.container(
            "nacos",
            8848,
            "nacos/nacos-server:v2.3.2-slim",
            [
                "-p",
                "127.0.0.1:19848:9848",
                "-e",
                "MODE=standalone",
                "-e",
                "JVM_XMS=256m",
                "-e",
                "JVM_XMX=512m",
                "-e",
                "NACOS_AUTH_ENABLE=false",
            ],
        )
        with httpx.Client(base_url="http://127.0.0.1:18848/nacos/v1/", trust_env=False, timeout=3) as client:
            for _ in range(90):
                try:
                    if client.get("console/health/readiness").is_success:
                        break
                except httpx.HTTPError:
                    pass
                time.sleep(1)
            else:
                raise RuntimeError("临时 Nacos 启动失败")
            self.env.update(
                NACOS_ENABLED="true",
                NACOS_SERVER_ADDR="127.0.0.1:18848",
                SPRING_CLOUD_NACOS_DISCOVERY_IP="127.0.0.1",
            )
            self.restart(*SERVICES)
            pending = set(SERVICES)
            for _ in range(25):
                for key in list(pending):
                    name = "recruit-" + key + ("" if key in ("gateway", "bff") else "-service")
                    result = client.get("ns/instance/list", params={"serviceName": name})
                    if result.is_success and any(
                        h["port"] == SERVICES[key] and h.get("healthy")
                        for h in result.json().get("hosts", [])
                    ):
                        pending.remove(key)
                if not pending:
                    break
                time.sleep(1)
            if pending:
                raise AssertionError(f"Nacos 中未找到以下健康实例 {sorted(pending)}")
            print("Nacos 注册通过", len(SERVICES), "个服务")
