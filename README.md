# Projet E-Bank

Step 1: runnable baseline for the [course assignment](Projet%20E-Bank%20-%20Suite.pdf). Imported from `YosaZiege/ebank-microservices-app` at `f051e87`.

## Run locally

Prerequisites: Docker with Docker Compose and Node.js 22.12+ on the Node 22 line.

From the repository root, start the backend:

```sh
docker compose up -d --build
```

Give Eureka and the gateway a minute to discover the services, then check that both routes return seeded JSON:

```sh
curl -fsS http://localhost:9999/customer-service/customers
curl -fsS http://localhost:9999/ebank-service/accounts
```

Start Angular from a second terminal:

```sh
cd angular-frontend
npm ci
npm start
```

Open http://localhost:4200/accounts. To stop the backend, run `docker compose down` from the repository root.

## Existing components

| Component | Local port | Role |
| --- | --- | --- |
| `angular-frontend` | 4200 | Accounts UI and chat panel |
| `gateway-service` | 9999 | Routes frontend requests to services registered in Eureka |
| `discovery-service` | 8761 | Eureka registry |
| `customer-service` | 8081 | Seeded customers and customer MCP tools |
| `ebank-service` | 8082 | Seeded accounts and account MCP tools; calls the customer service via Feign |
| `ebank-bot` | 8083 | Spring AI MCP client with web, Telegram, and Discord connectors |

The future credit service will be a separate Spring Boot module, with its Angular-facing API behind the gateway. The existing bot is the starting point for the Telegram/MCP path.

## Optional chatbot

Copy `.env.example` to `.env`, set `OPENAI_API_KEY`, and run `docker compose --profile bot up -d --build`. The Angular chat panel is at http://localhost:4200/bot. To enable Telegram, also set `TELEGRAM_ENABLED=true` and `TELEGRAM_BOT_TOKEN`. Keep `.env` local.
