# Dos etapas: la primera compila el jar y la segunda es la imagen que se
# publica. Antes este archivo tenia solo la segunda y copiaba target/*.jar, con
# lo cual `docker compose up --build` fallaba en un clon limpio salvo que
# alguien se acordara de correr mvn package primero. La HU03 promete un solo
# comando, asi que el build entra a la imagen.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# El pom solo, y las dependencias antes del codigo: mientras el pom no cambie,
# Docker reusa esta capa y el build de todos los dias no vuelve a bajar medio
# Maven Central.
COPY .mvn .mvn
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src src
# Sin tests y sin Checkstyle ni PMD. No es para ir mas rapido: el test de
# permisos de HU06 levanta un contenedor con Testcontainers y no hay Docker
# adentro de esta etapa. El control de calidad es `./mvnw verify` y el CI; una
# imagen que no compila por una violacion de estilo solo deja a un companero
# sin entorno.
RUN mvn -B -DskipTests -Dcheckstyle.skip -Dpmd.skip package

FROM gcr.io/distroless/java21-debian12:nonroot
# Issue #94: el compose elige SPRING_PROFILES_ACTIVE. Sin perfil, RequiredProfile
# impide arrancar; los eventos se habilitan por defecto en application-prod.properties.
COPY --from=build /build/target/*.jar /app.jar
CMD ["/app.jar"]
