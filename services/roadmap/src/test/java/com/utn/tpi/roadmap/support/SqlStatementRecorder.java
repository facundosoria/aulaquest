package com.utn.tpi.roadmap.support;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Cuenta las sentencias SQL que Hibernate manda a la base mientras corre un bloque. Se activa con
 * {@code spring.jpa.properties.hibernate.session_factory.statement_inspector}; Hibernate lo instancia
 * por reflexión, por eso el registro es estático.
 */
public class SqlStatementRecorder implements StatementInspector {

    private static final List<String> RECORDED = new CopyOnWriteArrayList<>();

    private static volatile boolean recording;

    @Override
    public String inspect(String sql) {
        if (recording) {
            RECORDED.add(sql);
        }
        return sql;
    }

    /**
     * Corre el bloque y devuelve las sentencias que mandó, de cualquier hilo.
     *
     * @param block código a observar
     * @return las sentencias, en orden
     */
    public static synchronized List<String> capture(Runnable block) {
        RECORDED.clear();
        recording = true;
        try {
            block.run();
        } finally {
            recording = false;
        }
        return List.copyOf(RECORDED);
    }

    /**
     * Si la sentencia lee las tablas de reglas de desbloqueo.
     *
     * @param sql sentencia capturada
     * @return true si toca árboles, operandos o prerrequisitos planos
     */
    public static boolean readsRules(String sql) {
        String lower = sql.toLowerCase(Locale.ROOT);
        return lower.contains("unlock_rule_") || lower.contains("node_prerequisite")
                || lower.contains("section_prerequisite");
    }
}
