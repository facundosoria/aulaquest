# ---- Etapa 1: build ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

# ---- Etapa 2: runtime ----
FROM gcr.io/distroless/java21-debian12:nonroot
ARG JAR_FILE=target/*.jar
# due_date/opens_at are stored as Argentina wall-clock time (V38 backfills them
# with AT TIME ZONE 'America/Argentina/Buenos_Aires') and the engine rebuilds
# instants from its JVM zone, so an image run outside the compose must not
# default to UTC or those comparisons shift by three hours. The JRE ships its
# own tz database, so this resolves without the OS tzdata distroless omits.
ENV TZ=America/Argentina/Buenos_Aires
COPY --from=build /workspace/${JAR_FILE} /app.jar
CMD ["/app.jar"]
