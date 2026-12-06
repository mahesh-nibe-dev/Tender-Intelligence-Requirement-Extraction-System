# Multi-stage Dockerfile for Tender Intelligence System (Java 21 / Spring Boot 3.5.16)
# Stage 1: Build packaged Spring Boot fat JAR using Maven + Temurin JDK 21
FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /build

COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests \
    && find target -maxdepth 1 -type f -name "*.jar" ! -name "*.original" ! -name "*sources*" -exec cp {} /build/app.jar \;

# Stage 2: Minimal JRE 21 runtime with optional Tesseract OCR runtime
FROM eclipse-temurin:21-jre-jammy AS runtime

ARG INSTALL_OCR=true

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates fonts-liberation \
    && if [ "$INSTALL_OCR" = "true" ]; then \
         apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-eng; \
       fi \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd -r -g 1001 tis \
    && useradd -r -g tis -u 1001 -m -d /home/tis tis \
    && mkdir -p /app /var/lib/tis/uploads \
    && chown -R tis:tis /app /var/lib/tis

WORKDIR /app

COPY --from=build --chown=tis:tis /build/app.jar /app/app.jar

USER tis:tis

ENV SERVER_PORT=8080 \
    SPRING_PROFILES_ACTIVE=prod \
    TIS_STORAGE_BASE_PATH=/var/lib/tis/uploads \
    JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0 -Djava.awt.headless=true -Dfile.encoding=UTF-8"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health | grep -q '"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
