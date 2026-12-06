package com.utn.tpi.roadmap.graph.resilience;

import org.neo4j.driver.exceptions.AuthenticationException;
import org.neo4j.driver.exceptions.Neo4jException;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.neo4j.driver.exceptions.SessionExpiredException;
import org.neo4j.driver.exceptions.TransientException;
import org.springframework.transaction.TransactionSystemException;

import java.util.concurrent.TimeoutException;

/**
 * Distingue una falla de disponibilidad de Neo4j de un error de datos de un
 * roadmap puntual. Solo las primeras abren el circuito.
 */
public final class GraphFailures {

    /** Prefijo de los errores transitorios del driver. */
    private static final String TRANSIENT_PREFIX = "Neo.TransientError.";

    /** Código de un seguidor que todavía no ve al líder. */
    private static final String NOT_A_LEADER = "Neo.ClientError.Cluster.NotALeader";

    private GraphFailures() {
    }

    /**
     * Indica si la falla representa que Neo4j no está disponible o no responde.
     *
     * @param failure error original
     * @return true si conviene abrir el circuito
     */
    public static boolean isUnavailable(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ServiceUnavailableException
                    || current instanceof TransientException
                    || current instanceof SessionExpiredException
                    || current instanceof AuthenticationException
                    || current instanceof TimeoutException
                    || current instanceof TransactionSystemException && current.getCause() == null) {
                return true;
            }
            if (current instanceof Neo4jException neo4j && isTransient(neo4j)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isTransient(Neo4jException failure) {
        String code = failure.code();
        return code != null && (code.startsWith(TRANSIENT_PREFIX) || NOT_A_LEADER.equals(code));
    }
}
