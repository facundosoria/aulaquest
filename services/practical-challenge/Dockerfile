# musl build: the default (glibc) busybox aborts inside distroless with "GLIBC_2.38 not found", so no
# healthcheck that calls /bin/busybox could ever pass.
FROM busybox:stable-musl AS tools

FROM gcr.io/distroless/java21-debian12:nonroot
COPY --from=tools /bin/busybox /bin/busybox
# The SQL challenges run in this JVM (docs/app_doc/sql-challenges.md): the heap is a share of the container
# memory limit (mem_limit in the compose files), app.sql.max-allocation-mb is sized from it, and a JVM that
# runs out of memory exits so the restart policy of the container brings a clean one.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError"
ARG JAR_FILE=target/*.jar
COPY ${JAR_FILE} /app.jar
CMD ["/app.jar"]
