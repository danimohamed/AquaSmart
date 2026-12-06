# AquaSmart Java service image — multi-stage: Maven build, then a slim JRE runtime.
#
# Build context is the AquaSmart project root: the Maven reactor lives in
# backend/ (parent POM + shared `aquasmart-common`); services are siblings.
#
#   docker build -f measurement-service/Dockerfile -t aquasmart/measurement-service .
#
# The module to package is selected at build time (see infrastructure/docker-compose.yml).
ARG MODULE=measurement-service

# ---------- build stage ----------
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /build

# Dependency resolution layer: only the POMs are copied first so the Maven cache
# survives changes to the Java sources.
COPY backend/pom.xml ./pom.xml
COPY backend/aquasmart-common/pom.xml ./aquasmart-common/pom.xml
COPY measurement-service/pom.xml ./measurement-service/pom.xml
COPY forecast-service/pom.xml ./forecast-service/pom.xml
COPY alert-service/pom.xml ./alert-service/pom.xml
RUN mvn -B -q -pl ".,aquasmart-common,${MODULE}" -am dependency:go-offline -DskipTests || true

COPY backend/aquasmart-common ./aquasmart-common
COPY ${MODULE} ./${MODULE}
RUN mvn -B -pl ".,aquasmart-common,${MODULE}" -am -DskipTests package \
 && cp "${MODULE}/target/${MODULE}-"*.jar /build/app.jar

# ---------- runtime stage ----------
FROM eclipse-temurin:21-jre-alpine

RUN addgroup -S aquasmart && adduser -S -G aquasmart -u 10001 aquasmart
WORKDIR /app
COPY --from=build /build/app.jar /app/app.jar
USER aquasmart

# Non-sensitive defaults; every value can be overridden through the environment
# (see infrastructure/.env.example). Secrets are never baked into the image.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=container

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=10 \
    CMD wget -q -O - http://localhost:8080/actuator/health/liveness >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
