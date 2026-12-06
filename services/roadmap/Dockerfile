FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY pom.xml .
COPY .code_quality .code_quality
COPY src src
RUN mvn -B -DskipTests package

FROM gcr.io/distroless/java21-debian12:nonroot
COPY --from=build /workspace/target/tpi-roadmap-*.jar /app.jar
CMD ["/app.jar"]
