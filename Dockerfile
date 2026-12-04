# syntax=docker/dockerfile:1

# ---- build stage -------------------------------------------------------------
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle lombok.config ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true
COPY config config
COPY src src
# bootJar does not run tests or lint: those run in CI (tests need Docker for Testcontainers).
RUN ./gradlew --no-daemon bootJar \
    && java -Djarmode=tools -jar build/libs/*-SNAPSHOT.jar extract --layers --destination /extracted

# ---- runtime stage -----------------------------------------------------------
FROM eclipse-temurin:25-jre-alpine
# Pull in fixes for the OS packages that are newer than the base image (Trivy flags them in CI).
RUN apk upgrade --no-cache && addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER app
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
    CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"UP"' || exit 1
ENTRYPOINT ["java", "-jar", "field_service_platform-0.0.1-SNAPSHOT.jar"]
