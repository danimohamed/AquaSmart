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

[![AquaSmart architecture showing React, the three Spring Boot services, PostgreSQL schemas and the FastAPI inference service](docs/assets/architecture.png)](docs/assets/architecture.png)

[Editable draw.io file](docs/assets/AquaSmart.drawio) · [Project report in French](report/rapport-de-realisation.pdf)

The diagram shows the local setup. Vite forwards requests from React to three Spring Boot services. Each service manages its own PostgreSQL schema through Flyway.

| Service | Local port | Responsibility |
| --- | ---: | --- |
| [Measurement](measurement-service/) | 8081 | Validate CSV and JSON imports, store observations and return time windows. |
| [Forecast](forecast-service/) | 8082 | Match each series to a model, request a prediction and save the result. |
| [Alert](alert-service/) | 8083 | Evaluate thresholds, record warnings and track acknowledgements. |
| [Inference](ai-inference/) | 8010 | Load the selected weights and scaler, run the model and return one timestamped value. |

For a forecast from **Series history**, the forecast service reads the latest window from the measurement service and sends it to FastAPI through `POST /predict`. Once it saves the prediction, it asks the alert service to evaluate any matching rules. The alert service also checks measured values independently.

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
| Tests | JUnit, pytest, Vitest |

## Getting started

### Run locally on Windows

The local launcher uses **JDK 21**, **Maven 3.9**, **Python 3.12 or 3.13**, **Node.js 22.12+** and **PostgreSQL**. The demo was tested with PostgreSQL 18. Put its `bin` directory on `PATH` so that `initdb`, `pg_ctl`, `psql` and `createdb` are available.

Run these commands in PowerShell from the project root. The [launcher](scripts/run_local.py) uses the pre-trained weights included in this project.

```powershell
python -m venv ai-inference/.venv
$python = ".\ai-inference\.venv\Scripts\python.exe"
& $python -m pip install -r ai-inference/requirements-docker.txt httpx==0.28.1
mvn -f backend/pom.xml package
npm.cmd --prefix frontend ci
& $python scripts/run_local.py --kit
```

Open [AquaSmart](http://127.0.0.1:5173/) when the launcher prints the address. The first run imports **46,026 hourly records** from the bundled KIT snapshot. On later runs, the launcher reuses the database and skips the import if that dataset is already present.

The launcher starts a dedicated PostgreSQL cluster on port `55433`. Data and logs stay in `%LOCALAPPDATA%\AquaSmart\demo`. Press **Ctrl+C** in the launcher's terminal to stop the stack, or use `--stop` from a second terminal.

```powershell
# Stop the local stack
.\ai-inference\.venv\Scripts\python.exe scripts/run_local.py --stop

# Start it again
.\ai-inference\.venv\Scripts\python.exe scripts/run_local.py --kit
```

The local dashboard uses a temporary operator account. Keep this development server on loopback because the browser receives the demo credentials.

### Run your first forecast

1. Open **Series** and select **Consumption** under *Hourly Water Demand of a Mixed District*.
2. Click **Forecast this series**. Choose **TCN**, **48 steps** and **Series history**.
3. Click **Run forecast**. The result estimates demand one hour after the last observation.
4. Open **Predictions** to inspect the saved result. A comparison becomes available when a reading exists for the forecast timestamp.

### Docker configuration

The [Compose definition](docker-compose.yml) describes PostgreSQL, the three Java services, inference and an Nginx frontend. Its [environment template](.env.example) lists the container settings. The current frontend Dockerfile contains invalid filenames, and the build contexts for Java and Python need to match the directory layout. Use the local launcher above for this checkout.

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

The [model integration guide](docs/MODEL_INTEGRATION.md) explains how the trained weights reach the application. Persistence and Random Forest serve as research baselines. The application serves LSTM and TCN from the bundled weights, so running the dashboard requires no training step.

## Project structure

```text
AquaSmart/
├── frontend/                React dashboard and API proxy
├── backend/                 Maven parent and shared Java module
├── measurement-service/     Imports, series and statistics
├── forecast-service/        Model registry, predictions and comparisons
├── alert-service/           Threshold rules and notification history
├── ai-inference/            FastAPI, model files and reference data
├── report/                  Project report and LaTeX source
├── docker-compose.yml       Container configuration
├── scripts/                 Local launcher
└── docs/                    Architecture, API guide and screenshots
```

## Tests

From the project root, use the same Python environment as the launcher. The full Python test suite needs the additional packages in [requirements.txt](ai-inference/requirements.txt). Some research checks also use the companion `AquaSmart_DL` project when it is available.

```powershell
mvn -f backend/pom.xml test
npm.cmd --prefix frontend test
$python = ".\ai-inference\.venv\Scripts\python.exe"
& $python -m pip install -r ai-inference/requirements.txt
& $python -m pytest ai-inference/tests
```

## Screenshots

The following screens come from a local run with all three snapshots, six historical forecasts and two example alert rules. A fresh `--kit` run starts with the water demand dataset alone.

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

[Project report](report/rapport-de-realisation.pdf) by **Ahmed Benidar**, **Mohamed Dani** and **Hamza Simou**.

Technology icons in the architecture diagram come from [Devicon](https://github.com/devicons/devicon) under the [MIT license](docs/assets/DEVICON-LICENSE.txt).
