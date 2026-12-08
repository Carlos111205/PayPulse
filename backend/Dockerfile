# ---- Build stage -------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY .mvn .mvn 2>/dev/null || true
COPY mvnw mvnw 2>/dev/null || true
# Prime the dependency cache (best-effort; ignored when offline).
RUN mvn -q -B -DskipTests dependency:go-offline || true
COPY src src
RUN mvn -q -B -DskipTests package

# ---- Runtime stage -----------------------------------------------------------
FROM eclipse-temurin:21-jre AS runtime
RUN groupadd --system paypulse && useradd --system --gid paypulse --home /app paypulse
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
RUN mkdir -p /app/config/keys /app/config/firebase && chown -R paypulse:paypulse /app
USER paypulse
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
