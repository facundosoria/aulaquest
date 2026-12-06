package com.utn.tpi.roadmap.common.web;

/**
 * Extrae el {@code traceId} de los headers W3C {@code traceparent} /
 * {@code X-Request-Id} (#214), para el handler HTTP y los handlers de seguridad.
 */
public final class TraceId {

    private TraceId() {
    }

    /**
     * traceId del header W3C {@code traceparent}, o el X-Request-Id si no vino.
     * @param traceparent header W3C, o null
     * @param requestId header {@code X-Request-Id}, o null
     * @return el traceId, o null si no hay ninguno
     */
    public static String from(String traceparent, String requestId) {
        String[] parts = traceparent == null ? new String[0] : traceparent.split("-");
        return parts.length > 1 ? parts[1] : requestId;
    }
}
