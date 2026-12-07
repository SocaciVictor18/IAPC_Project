# IAPC Project – RAG platform

Spring Boot microservices for a RAG platform. This first part is **Story 1: Static ingestion resources**.

| Module          | Port                  | Role                                                 |
|-----------------|-----------------------|------------------------------------------------------|
| `eureka-server` | 8761 (localhost only) | Service registry                                     |
| `api-gateway`   | **8080** (public)     | Routes `/ingest-static/**` to the service via Eureka |
| `ingest-static` | internal              | PDF ingestion into Postgres + pgvector               |

Stack: Java 21, Spring Boot 4.0.7, Spring Cloud 2025.1.2, Spring AI 2.0.0.

## Run

```bash
cp .env.example .env          # set POSTGRES_PASSWORD (and LLM_API_KEY for OpenAI)
docker compose up -d --build
```

All settings are environment variables, documented in `.env.example`. `.env` is never committed.
