package com.utn.tpi.roadmap.graph.resilience;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.springframework.transaction.TransactionSystemException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Solo las fallas de disponibilidad abren el circuito; los errores de datos de
 * un roadmap no bloquean a los demás.
 */
@DisplayName("GraphFailures")
class GraphFailuresTest {

    @Test
    void serviceUnavailableIsAnAvailabilityFailure() {
        assertThat(GraphFailures.isUnavailable(new ServiceUnavailableException("down"))).isTrue();
    }

    @Test
    void dataErrorIsNotAnAvailabilityFailure() {
        assertThat(GraphFailures.isUnavailable(new IllegalStateException("bad roadmap data"))).isFalse();
    }

    @Test
    void wrappedAvailabilityFailureIsDetectedThroughTheCause() {
        assertThat(GraphFailures.isUnavailable(
                new TransactionSystemException("tx", new ServiceUnavailableException("down")))).isTrue();
    }

    @Test
    void wrappedDataErrorIsNotAnAvailabilityFailure() {
        assertThat(GraphFailures.isUnavailable(
                new TransactionSystemException("tx", new IllegalStateException("bad roadmap data")))).isFalse();
    }
}
