FROM eclipse-temurin:21-jre-alpine
ARG JAR_FILE=notificaciones/target/tpi-notifications-*.jar
RUN addgroup -S app && adduser -S app -G app \
    && mkdir -p /var/lib/notificaciones/chat-audio \
    && chown -R app:app /var/lib/notificaciones
COPY ${JAR_FILE} /app.jar
USER app
EXPOSE 8080 8093
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=10 \
    CMD wget -qO- "http://localhost:${MANAGEMENT_PORT:-${SERVER_PORT:-8080}}/actuator/health/readiness" || exit 1
ENTRYPOINT ["java", "-jar", "/app.jar"]
