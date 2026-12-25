# Run AquaSmart with Docker Compose

The [deployment diagram](../docs/assets/architecture-docker-compose.png) shows the services, data stores and network connections. Open the [draw.io source](../docs/assets/AquaSmart.drawio) to edit the architecture or trace a forecast on page two.

## Start the local stack

Install Docker with Compose v2, Java 21, Maven 3.9, Node.js 22.12 or later, npm and Python 3.12 or later. Run these commands from the repository root.

```powershell
python scripts/compose.py --ci
docker compose --profile ci ps
```

The launcher creates missing local credentials in `infrastructure/.env`, builds the Java services and React client, then starts the containers. Omit `--ci` to run without Jenkins. Keep the generated file private.

Open [the dashboard](http://127.0.0.1:8080) and sign in as `operator` with `AQUASMART_API_ADMIN_PASSWORD` or as `viewer` with `AQUASMART_API_PASSWORD`. The API issues an access token valid for one hour.

## Check a forecast

[Eureka](http://127.0.0.1:8761) lists the five Spring applications. [RabbitMQ](http://127.0.0.1:15672) shows the two queues that deliver the forecast ID. [Jenkins](http://127.0.0.1:8090/job/AquaSmart-Smoke/) checks availability when the CI profile is enabled.

On a demonstration database, follow the [first forecast instructions](../README.md#run-your-first-forecast). The integration check can add KIT measurements, an alert rule and a prediction. See [the API and delivery notes](../docs/COMPOSE.md) for the route map and delivery guarantees.

## Stop the stack

```powershell
python scripts/compose.py --stop
```

This keeps the named Docker volumes for the next run.
