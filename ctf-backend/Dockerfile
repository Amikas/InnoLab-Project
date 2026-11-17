# Stage 1: Build
FROM maven:3.9.6-eclipse-temurin-21 AS builder
WORKDIR /app

COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp dependency:go-offline

COPY src /app/src
RUN --mount=type=cache,target=/root/.m2 \
    mkdir -p src/main/resources/files \
    && mvn -B -ntp clean package -DskipTests=true -Dcheckstyle.skip=true

# Stage 2: Runtime with Docker
FROM eclipse-temurin:21-jre
WORKDIR /app

# Install Docker CLI
RUN apt-get update && apt-get install -y \
    docker.io \
    curl \
    ca-certificates \
    && update-ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# Copy built JAR
COPY --from=builder /app/target/ctfbackend-*.jar app.jar

# Legacy file assets are optional; current challenge downloads use mounted storage.
COPY --from=builder /app/src/main/resources/files /app/files

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
