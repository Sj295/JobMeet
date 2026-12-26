.PHONY: help infra-up infra-down infra-logs ai-install ai-dev ai-test java-build java-test front-install front-build verify

help:
	@echo "职遇 JobMeet 工程运维命令:"
	@echo "  make infra-up       启动全部中间件 (MySQL/Redis/MongoDB/ES/Kafka/Nacos/MinIO)"
	@echo "  make infra-down     停止并移除中间件容器"
	@echo "  make ai-install     安装 Python AI 服务依赖 (uv)"
	@echo "  make ai-dev         启动 Python FastAPI AI/Agent 服务 (端口 8200)"
	@echo "  make ai-test        运行 Python 7大智能体 pytest 测试"
	@echo "  make java-build     编译打包全部 12 个 Java 模块"
	@echo "  make java-test      运行全部 Java 单元测试"
	@echo "  make front-install  安装三端 Vue 3 前端依赖"
	@echo "  make front-build    构建三端 Vue 3 前端生产包"
	@echo "  make verify         执行全栈自动化校验 (Python + Java + Frontend)"

infra-up:
	docker compose --env-file .env -f deploy/docker-compose.yml up -d

infra-down:
	docker compose --env-file .env -f deploy/docker-compose.yml down

infra-logs:
	docker compose --env-file .env -f deploy/docker-compose.yml logs -f --tail=100

ai-install:
	cd ai-service && uv sync --all-extras

ai-dev:
	cd ai-service && uv run --all-extras uvicorn app.main:app --host 127.0.0.1 --port 8200 --reload

ai-test:
	cd ai-service && uv run --all-extras python -m pytest -v

java-build:
	cd backend-java && mvn clean package -DskipTests

java-test:
	cd backend-java && mvn test

front-install:
	cd frontend/recruiter-web && npm install
	cd frontend/candidate-web && npm install
	cd frontend/admin-web && npm install

front-build:
	cd frontend/recruiter-web && npm run build
	cd frontend/candidate-web && npm run build
	cd frontend/admin-web && npm run build

verify: ai-test java-test front-build
	@echo "✅ 全栈测试与构建验证通过"
