# AquaSmart local deployment

See the [startup guide](../README.md#getting-started) and [editable service diagram](assets/AquaSmart.drawio).
The Docker application has five Spring APIs and one FastAPI inference engine. Discovery, RabbitMQ, PostgreSQL, Nginx and optional Jenkins provide infrastructure.

[![AquaSmart services on the private Compose network](assets/architecture-docker-compose.png)](assets/architecture-docker-compose.png)

| Browser path | Internal destination | Contract |
| --- | --- | --- |
| POST /auth/api/auth/login | auth-service:8084/api/auth/login | JSON with username and password. Returns token, username, roles and expiresAt (epoch milliseconds). |
| /measurement/api/* | measurement-service:8081/api/* | Import and history |
| /forecast/api/* | forecast-service:8082/api/* | Registry, inference and comparisons |
| /alert/api/* | alert-service:8083/api/* | Rules and alert history |
| GET /activity/api/activity | activity-service:8085/api/activity | Most recent 50 events, sorted by receipt time descending. |

The browser sends Authorization with the Bearer scheme. Missing credentials yield 401 on protected endpoints. The viewer role cannot submit a forecast (403). Logout removes the tab session without server-side token revocation. Use this setup only on loopback.

## Asynchronous delivery

Forecast publishes a completed prediction UUID as text. The durable RabbitMQ fanout exchange aquasmart.forecasts routes copies to aquasmart.activity and aquasmart.alerts. Activity inserts into activity.forecast_events(prediction_id UUID PRIMARY KEY, received_at TIMESTAMPTZ). Duplicate UUIDs are ignored. Alert requests forecast details over HTTP and evaluates applicable rules. Its periodic checks remain enabled. On an immediate publish exception Forecast tries the HTTP evaluation endpoint.

The journal starts with the first delivered event. There is no atomic SQL/outbox transaction or guarantee of complete event capture. After bounded consumer retries, failed messages can be lost. Activity records receipt rather than threshold evaluation or notification delivery.

## Local checks

Run python scripts/check_compose.py on a demo stack. This writes example data, a rule if missing, and one prediction. Use Activity to verify its ID. The optional Jenkins job AquaSmart-Smoke checks HTTP service health and all five Eureka records. Jenkinsfile needs a separate configured Linux build agent.

The older scripts/run_local.py launcher is a reduced development setup without broker, event log, discovery or Jenkins. Use scripts/compose.py for the complete application. Never run both launchers on port 5173 at once.
