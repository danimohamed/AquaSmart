FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY target/measurement-service-local.jar app.jar
USER 10001
ENTRYPOINT ["java","-XX:ActiveProcessorCount=2","-Xmx384m","-jar","app.jar"]
