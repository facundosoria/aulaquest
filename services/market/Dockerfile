# Stage 1: Build the JAR inside a Maven container with layer caching
FROM maven:3.9.9-eclipse-temurin-21 AS builder

WORKDIR /build

# Pre-fetch dependencies using layer caching
COPY .mvn .mvn
COPY pom.xml .
RUN mvn -B dependency:go-offline

# Copy source code and package jar without running tests
COPY src ./src
RUN mvn -B clean package -DskipTests

# Stage 2: Minimal runtime image
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Run as an unprivileged user: the app only needs to read its jar.
RUN addgroup -S market && adduser -S -G market market

# Copy the packaged JAR from the builder stage. It stays owned by root and
# read-only for the runtime user: the app never writes next to it.
COPY --from=builder /build/target/*.jar app.jar

# The heap keeps the JVM default (25% of the container memory). To size it, set
# JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75 together with a container memory
# limit (see docs/configuration.md); without a limit it is a share of the host.

USER market

EXPOSE 8084 8085

ENTRYPOINT ["java", "-jar", "app.jar"]