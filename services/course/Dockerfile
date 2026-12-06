FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# 1. Copiar archivos de configuración de dependencias
COPY .mvn .mvn
COPY pom.xml .
COPY .code_quality .code_quality
RUN mvn -B dependency:go-offline

# 2. Copiar código fuente y compilar
COPY src src
RUN mvn -B -DskipTests package

FROM gcr.io/distroless/java21-debian12:nonroot
COPY --from=build /workspace/target/*.jar /app.jar
CMD ["/app.jar"]