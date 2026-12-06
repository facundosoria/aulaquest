FROM maven:3.9-eclipse-temurin-21 AS build
# authz-starter (libreria de permisos) se compila desde su codigo en libs/ del repo.
# Compose lo entrega como contexto adicional "libs" (ver compose.yaml).
COPY --from=libs . /libs/authz-starter
RUN mvn -q -f /libs/authz-starter/boot3/pom.xml -DskipTests install
WORKDIR /build
COPY . ./
RUN mvn -q -pl app -am -DskipTests package

FROM eclipse-temurin:21-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends wget \
        tesseract-ocr tesseract-ocr-spa tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*
# tessdata de Tesseract: sin esto el OCR busca en el CWD, no carga idiomas y
# Tesseract hace SIGSEGV y mata la JVM al reconocer una imagen.
ENV TESSDATA_PREFIX=/usr/share/tesseract-ocr/5/tessdata
WORKDIR /app
COPY --from=build /build/app/target/llm-service-1.3.0.jar app.jar
EXPOSE 8086 8087
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
