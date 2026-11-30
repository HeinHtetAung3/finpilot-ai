# syntax=docker/dockerfile:1
#
# FinPilot AI: one image with the React app and the Spring Boot API on one origin (Phase 11).
# Build:  docker build -t finpilot .
# Run:    see docs/deployment.md (needs DATABASE_URL, DB_USERNAME, DB_PASSWORD, CSRF_SECRET).
# Base images are official images pinned to exact versions at least two weeks old when chosen (2026-11-28).

# --- 1. The React app ---------------------------------------------------------------------------------------------
FROM node:24.22.3-alpine AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
# Type-check and build into dist/ (index.html and content-hashed assets).
RUN npm run build

# --- 2. The Spring Boot jar, with the app inside --------------------------------------------------------------------
FROM eclipse-temurin:21.0.13_9-jdk-alpine AS backend
WORKDIR /build/backend
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY backend/src src
# SinglePageAppConfig serves classpath:/static/; the tests ran in CI, not here.
COPY --from=frontend /build/frontend/dist src/main/resources/static
RUN ./mvnw -q -B -DskipTests package && cp target/finpilot-*.jar /build/app.jar

# --- 3. The runtime: a JRE only, as a non-root user ------------------------------------------------------------------
FROM eclipse-temurin:21.0.13_9-jre-alpine
RUN addgroup -S finpilot && adduser -S -G finpilot -h /app finpilot \
    && mkdir -p /app/var/documents && chown -R finpilot:finpilot /app/var
WORKDIR /app
COPY --from=backend --chown=finpilot:finpilot /build/app.jar /app/app.jar
USER finpilot
# A small instance (512 MB): heap as a share of the container's memory, the serial collector, small thread stacks,
# and exit (so the host restarts it) instead of limping on after running out of memory.
ENV SPRING_PROFILES_ACTIVE=prod \
    PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s --retries=3 \
    CMD wget -qO- "http://localhost:${PORT}/actuator/health/readiness" > /dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
