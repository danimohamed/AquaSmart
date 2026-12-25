<img src="docs/assets/aquasmart.svg" alt="AquaSmart" width="310">

# Water monitoring and one-step forecasting

AquaSmart estimates how much water a district will need in the next hour. An operator can inspect meter readings, run an LSTM or a temporal convolutional network (TCN), and check the estimate against the next recorded value. The dashboard keeps warnings about predicted demand separate from alerts triggered by measurements.

![AquaSmart dashboard showing the last 200 hourly demand readings and recent forecasts](docs/screenshots/overview.png)

## Table of contents

- [Software architecture](#software-architecture)
- [Features](#features)
- [Technical stack](#technical-stack)
- [Getting started](#getting-started)
- [Data and models](#data-and-models)
- [Project structure](#project-structure)
- [Tests](#tests)
- [Screenshots](#screenshots)
- [Contributors](#contributors)

## Software architecture

[![Docker Compose deployment of AquaSmart showing React and Nginx, five Spring Boot APIs, FastAPI, PostgreSQL, RabbitMQ, Eureka and Jenkins](docs/assets/architecture-docker-compose.png)](docs/assets/architecture-docker-compose.png)

[Full-size diagram](docs/assets/architecture-docker-compose.png) · [Editable draw.io source](docs/assets/AquaSmart.drawio) · [Forecast sequence](docs/assets/parcours-prevision.png)

Read the diagram from left to right. Blue arrows trace requests and the login response. Grey arrows connect services to their data. Orange arrows follow the forecast ID through RabbitMQ. Dashed purple arrows show Eureka registration and the availability checks that Jenkins runs.

The Compose deployment runs **six application services**. Nginx serves React and routes five Spring Boot APIs on the private network. FastAPI performs inference. Four Java services manage PostgreSQL schemas through Flyway. Auth uses two local accounts. Eureka lists the five Spring applications. HTTP clients resolve service names through Compose DNS.

| Service | Internal port | Responsibility |
| --- | ---: | --- |
| [Auth](auth-service/) | 8084 | Sign in and issue one-hour JWTs. |
| [Activity](activity-service/) | 8085 | Store forecast events once per ID and return the latest 50. |
| [Measurement](measurement-service/) | 8081 | Validate CSV and JSON imports, store observations and return time windows. |
| [Forecast](forecast-service/) | 8082 | Match each series to a model, request a prediction and save the result. |
| [Alert](alert-service/) | 8083 | Evaluate thresholds, record warnings and track acknowledgements. |
| [Inference](ai-inference/) | 8000 | Load the selected weights and scaler, run the model and return one timestamped value. |

For a forecast from **Series history**, the forecast service reads the latest window from the measurement service and sends it to FastAPI through `POST /predict`. Once it saves the prediction, it publishes the UUID to the `aquasmart.forecasts` fanout exchange. Two durable queues deliver copies to Alert and Activity. If publishing throws immediately, Forecast requests alert evaluation via REST. SQL commit and publication are separate operations, so the activity log can miss events. The alert service also checks measured values independently.

<details>
<summary>Follow a forecast from the React dashboard to Alert and Activity</summary>

[![Request sequence for a 48-hour TCN window, a one-hour forecast and delivery to both RabbitMQ consumers](docs/assets/parcours-prevision.png)](docs/assets/parcours-prevision.png)

</details>

### Reports and articles

The French [design report](output/pdf/AquaSmart-Conception.pdf) and [implementation report](output/pdf/AquaSmart-Realisation.pdf) describe the services and deployment. The [SoftwareX manuscript](output/pdf/AquaSmart-SoftwareX.pdf) covers the application, and the [deep learning paper](output/pdf/AquaSmart-Deep-Learning.pdf) covers the experiments. The [complete archive](output/pdf/AquaSmart-Documents.zip) includes the editable diagram and both LaTeX projects.

## Features

- Inspect a series over time, including its units, sampling interval and summary statistics.
- Choose a window of 24, 48 or 72 observations and see the model's required inputs before running it.
- Search saved forecasts by series, model, date or status. Compare a historical prediction with the measurement at the same timestamp.
- Set separate warning and critical thresholds for readings and forecasts.
- Check service availability and the model registry from the dashboard.

## Technical stack

| Component | Technologies |
| --- | --- |
| Dashboard | React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, Recharts |
| REST APIs | Java 21, Spring Boot 3.5.7, Spring Security, Spring Data JPA, Maven |
| Inference | Python, FastAPI, Uvicorn, NumPy, pandas, PyArrow |
| Storage | PostgreSQL, Flyway, Parquet snapshots and NumPy model files |
| Authentication | Spring Security, JWT |
| Messaging and discovery | RabbitMQ, Spring Cloud Netflix Eureka, Docker Compose DNS |
| Deployment and automation | Docker Compose, Nginx, Jenkins |
| Tests | JUnit, pytest, Vitest |

## Getting started

### Start the local Docker stack

Install Docker Desktop with Compose v2, Java 21, Maven 3.9, Python 3.12+ and Node.js 22.12+ with npm. Run from the project root.

```powershell
python scripts/compose.py --ci
```

The same dashboard also listens at [127.0.0.1:5173](http://127.0.0.1:5173) for previous local bookmarks. Stop an older Vite session before starting Compose.

The launcher generates missing settings in `infrastructure/.env`, builds Java JARs and React assets on the host, packages them into runtime images and starts the containers. Omit `--ci` to leave out Jenkins. Plain Compose needs the built artifacts and configuration first.

| Local page | Use |
|---|---|
| [Dashboard](http://127.0.0.1:8080) | Sign in as `operator` with `AQUASMART_API_ADMIN_PASSWORD` or `viewer` with `AQUASMART_API_PASSWORD` from the local configuration file. |
| [Eureka](http://127.0.0.1:8761) | Check registration of five Spring applications. |
| [RabbitMQ](http://127.0.0.1:15672) | Use account `aqua` and `RABBIT_PASSWORD`. Inspect `aquasmart.alerts` and `aquasmart.activity`. |
| [Jenkins](http://127.0.0.1:8090/job/AquaSmart-Smoke/) | Use account `aqua` and `JENKINS_LOCAL_PASSWORD`. Run **Build Now** after startup if any service was still initializing. |

React sends credentials to `POST /auth/api/auth/login`. Subsequent calls use a one-hour bearer JWT in tab session storage. Sign out clears the local session. Basic authentication remains supported by the services for compatibility. Keep this configuration on loopback. A shared deployment needs TLS, key management and identity lifecycle controls.

### Run your first forecast

The integration test imports KIT if missing, adds a demonstration threshold when needed and records a historical prediction. Use a demo database. Allow several minutes for the first import.

```powershell
python -m pip install httpx==0.28.1
python scripts/check_compose.py
```

1. Sign in as **operator**. Open **Series** and select **Consumption**.
2. Click **Forecast this series**. Choose **TCN**, **48 steps** and **Series history**.
3. Click **Run forecast**. Open **Activity** and follow the new event back to the prediction.
4. Check **Alerts** for threshold violations. The historical replay in the test uses 1 April 2021, 10:00 UTC. A live forecast may have no observation yet.

Stop with `python scripts/compose.py --stop`. Named volumes retain data. Restart an existing build with `docker compose --profile ci up -d`.

### Continuous integration

The local Jenkins controller runs **AquaSmart-Smoke** on startup. It checks the dashboard, inference, Java services and Eureka registrations. The separate [Jenkinsfile](Jenkinsfile) is for a Pipeline job using a Linux agent with Git, JDK 21, Maven, npm, Python, Docker Compose and the Pipeline plugins. It tests Java, React and inference before building images. The local controller has no access to the host Docker socket.

## Data and models

Only the KIT dataset measures water consumption. The Potomac series tracks river discharge, and Jena provides a weather forecasting example. Each dataset has its own models and sampling interval.

| Dataset | Forecast target | Interval | Snapshot rows |
| --- | --- | --- | ---: |
| [KIT / Siemens, mixed district](https://doi.org/10.5281/zenodo.11045013) | Water demand in m³/h | Hourly | 46,026 |
| [USGS, Potomac River at Little Falls](https://waterdata.usgs.gov/monitoring-location/01646500/) | Discharge in ft³/s | Daily | 3,652 |
| [Jena Climate, MPI-BGC](https://www.bgc-jena.mpg.de/wetter/) | Air temperature in °C | Hourly | 70,129 |

The [registry](ai-inference/artifacts/registry.json) contains **18 model versions** across two architectures, three window lengths and three datasets. A 48-step window covers two days of KIT readings or 48 days of USGS readings. The optional live extension applies only to USGS.

### Comparing the two models

For the same 48-hour KIT input, the TCN had a lower mean absolute error than the LSTM on the test split. These figures come from the saved model registry.

| Model | MAE (m³/h) | RMSE (m³/h) | R² |
| --- | ---: | ---: | ---: |
| LSTM | 194.17 | 265.17 | 0.9406 |
| TCN | 174.31 | 238.59 | 0.9519 |

The [research notebook](notebooks/AquaSmart_Complete_Analysis.ipynb) also compares persistence and Random Forest. The application serves LSTM and TCN from the bundled weights, so running the dashboard requires no training step.

## Project structure

```text
AquaSmart/
├── frontend/                React dashboard and API proxy
├── auth-service/            Login and JWT issuance
├── activity-service/        RabbitMQ consumer and event journal
├── discovery-service/       Eureka registry
├── Jenkinsfile              CI pipeline for a provisioned agent
├── backend/                 Maven parent and shared Java module
├── measurement-service/     Imports, series and statistics
├── forecast-service/        Model registry, predictions and comparisons
├── alert-service/           Threshold rules and notification history
├── ai-inference/            FastAPI, model files and reference data
├── notebooks/               Experiments and dataset comparisons
├── infrastructure/          Docker Compose and environment template
├── scripts/                 Local launcher and notebook builder
└── docs/                    Architecture, report and screenshots
```

## Tests

From the project root, create a Python environment with `python -m venv ai-inference/.venv`. The full Python test suite needs the additional packages in [requirements.txt](ai-inference/requirements.txt). Some research checks also use the companion `AquaSmart_DL` project when it is available.

```powershell
mvn -f backend/pom.xml test
npm.cmd --prefix frontend test
$python = ".\ai-inference\.venv\Scripts\python.exe"
& $python -m pip install -r ai-inference/requirements.txt
& $python -m pytest ai-inference/tests
```

## Screenshots

### Login and event history

![AquaSmart sign-in](docs/screenshots/login.png)
![Forecast events received by the activity service](docs/screenshots/activity.png)

The remaining screenshots illustrate the original three-dataset demo. Counts differ from the KIT-only integration run.

### Inspecting demand

The series view plots the last 100 hourly readings. The statistics on the right cover all 46,026 readings.

![KIT water consumption chart and descriptive statistics](docs/screenshots/demand.png)

### Choosing a model

The model registry shows the two 48-hour KIT models side by side. The forecasting workspace lists the expected variables in order, including temperature, rain and sunshine.

![LSTM and TCN model cards filtered to the 48-hour KIT window](docs/screenshots/models.png)

![Forecast workspace configured for the KIT consumption series and a 48-step TCN](docs/screenshots/forecast.png)

### Checking a prediction

For **1 April 2021 at 10:00 UTC**, the 48-hour TCN predicted **3,533.75 m³/h**. The district recorded **3,799 m³/h**, so the forecast fell short by **265.25 m³/h**. This comparison covers one hour. The table above reports errors across the test split.

![One historical TCN forecast compared with the recorded demand at the same time](docs/screenshots/comparison.png)

<details>
<summary>Prediction history, alert rules and system health</summary>

#### Prediction history

![Six completed predictions using different datasets and input windows](docs/screenshots/predictions.png)

#### Threshold alerts

The example rule raises a warning when predicted demand exceeds 3,500 m³/h.

![Forecast warnings and their configured thresholds](docs/screenshots/alerts.png)

#### System health

![Service health checks, registered models and dataset coverage](docs/screenshots/health.png)

</details>

## Contributors

[Project design report](docs/design-report/main.pdf) by **Ahmed Benidar**, **Mohamed Dani** and **Hamza Simou**.

The architecture diagram uses icons from Devicon and Simple Icons. See the [logo sources and licenses](docs/assets/LOGOS.md).
