#!/usr/bin/env bash
# Local backend for desktop testing (dev only, NOT for production).
# Needs: target/tpi-practical-challenge-*.jar (mvn -DskipTests package) and Postgres on 127.0.0.1:55432:
#   docker run -d --name tpi-pg-local -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=practical_challenges -p 55432:5432 postgres:18
#   then apply src/main/resources/db/migration/V*.sql in version order (see scripts/local-desktop/README.md).
cd "$(dirname "$0")/../.." || exit 1
export SERVER_PORT=8094 MANAGEMENT_PORT=8087 SPRING_PROFILES_ACTIVE=dev
export APP_DEMO_ENABLED=true APP_CLIENT_SECRET=local-dev-secret
export GIT_IDENTITY_SOURCE=mock APP_GIT_STUDENT_RECORD_NUMBER_MOCK_ENABLED=true
export ASSESSMENT_ENABLED=true ASSESSMENT_MOCK_ENABLED=true ASSESSMENT_MOCK_IN_MEMORY_EVENTS=false
export GATEWAY_URL=${GATEWAY_URL:-http://127.0.0.1:8095}
export APP_DEMO_GIT_UPSTREAM_BASE_URL=${APP_DEMO_GIT_UPSTREAM_BASE_URL:-http://127.0.0.1:8096}
export ASSESSMENT_PAIRING_PEPPER=local-dev-pepper-not-a-secret EUREKA_CLIENT_ENABLED=false
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:55432/practical_challenges
export SPRING_DATASOURCE_USERNAME=postgres SPRING_DATASOURCE_PASSWORD=postgres
export SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.postgresql.Driver
export ASSESSMENT_STACK_LAYER_ROOT=${ASSESSMENT_STACK_LAYER_ROOT:-/tmp/tpi-stack-layers}
export SPRING_FLYWAY_ENABLED=false SPRING_JPA_HIBERNATE_DDL_AUTO=validate
export SPRING_JPA_DATABASE_PLATFORM=org.hibernate.dialect.PostgreSQLDialect
exec java -jar target/tpi-practical-challenge-*.jar
