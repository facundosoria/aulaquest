package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.IntNode;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Cold-start reconciliation is optional for availability and cannot overwrite newer events. */
class DynamicParameterBootstrapTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ParameterCatalog catalog = new ParameterCatalog();
    private final ParameterDiagnostics diagnostics = mock(ParameterDiagnostics.class);
    private final DynamicParameterCache cache = new DynamicParameterCache(catalog, diagnostics);

    @Test
    void lateHttpResponseCannotOverwriteANewerKafkaValue() throws Exception {
        var snapshot = mapper.readTree("""
                [{"key":"t10.rules.max_depth","parameter_type":"SYSTEM","value":3,"version":2,"status":"ACTIVE"}]
                """);
        DynamicParameterClient client = () -> {
            cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(7), 3, true);
            return snapshot;
        };
        new DynamicParameterBootstrap(client, catalog, cache, diagnostics).reconcileOnStartup();
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 5)).isEqualTo(7);
    }

    @Test
    void unavailableBackofficeDoesNotPreventStartupOrOverrideLocalConfiguration() {
        DynamicParameterClient client = () -> {
            throw new ParUnavailableException("unavailable");
        };
        var bootstrap = new DynamicParameterBootstrap(client, catalog, cache, diagnostics);
        assertThatCode(bootstrap::reconcileOnStartup).doesNotThrowAnyException();
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(8);
        verify(diagnostics).warn("reconcile-failed");
    }

    @Test
    void reconcilesKnownActiveValuesAndIgnoresUnknownOrUnversionedRows() throws Exception {
        var snapshot = mapper.readTree("""
                [{"key":"PAR-09"},
                 {"key":"t10.rules.max_depth","parameter_type":"SYSTEM","value":2},
                 {"key":"t10.mandatory_availability.batch_size","parameter_type":"SYSTEM","value":10,"version":4,"status":"ACTIVE"}]
                """);
        new DynamicParameterBootstrap(() -> snapshot, catalog, cache, diagnostics).reconcileOnStartup();
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 5)).isEqualTo(5);
        assertThat(cache.integer(ParameterCatalog.BATCH_SIZE, 200)).isEqualTo(10);
        verify(diagnostics).warn("snapshot-invalid", ParameterCatalog.MAX_DEPTH);
    }
}
