package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.fasterxml.jackson.databind.node.DoubleNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Checks actual fallback and out-of-order behavior, not only transport fixtures. */
class DynamicParameterCacheTest {

    private final ParameterDiagnostics diagnostics = mock(ParameterDiagnostics.class);
    private final DynamicParameterCache cache = new DynamicParameterCache(new ParameterCatalog(), diagnostics);

    @Test
    void preservesDeploymentConfigurationUntilARemoteRevisionIsSeen() {
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(8);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(3), 2, true);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(3);
    }

    @Test
    void ignoresOlderAndDuplicateValuesIncludingALateHttpSnapshot() {
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(3), 5, true);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(9), 4, true);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(10), 5, true);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(3);
    }

    @Test
    void invalidNewerValueUsesFactoryAndStillRejectsOlderValidValues() {
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(3), 2, true);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(21), 4, true);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(7), 3, true);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(5);
        verify(diagnostics).warn("invalid-value", ParameterCatalog.MAX_DEPTH, 4L);
    }

    @Test
    void doesNotCoerceStringsOrFloatingPointToIntegers() {
        cache.apply(ParameterCatalog.MAX_DEPTH, TextNode.valueOf("2"), 1, true);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(5);
        cache.apply(ParameterCatalog.MAX_DEPTH, DoubleNode.valueOf(2.0), 2, true);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(5);
    }

    @Test
    void inactiveRevisionRestoresFactoryWithoutAllowingAStaleReactivation() {
        cache.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(10), 1, true);
        cache.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(10), 3, false);
        cache.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(20), 2, true);
        assertThat(cache.integer(ParameterCatalog.BATCH_SIZE, 200)).isEqualTo(200);
    }

    @Test
    void unknownKeysAndNonPositiveVersionsCannotPopulateTheCache() {
        cache.apply("t10.unknown.value", IntNode.valueOf(3), 1, true);
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(3), 0, true);
        assertThat(cache.integer("t10.unknown.value", 8)).isEqualTo(8);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(8);
    }

    @Test
    void missingValueUsesFactoryAndBoundsAreInclusive() {
        cache.apply(ParameterCatalog.BATCH_SIZE, null, 1, true);
        assertThat(cache.integer(ParameterCatalog.BATCH_SIZE, 200)).isEqualTo(200);
        cache.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(1), 2, true);
        assertThat(cache.integer(ParameterCatalog.BATCH_SIZE, 200)).isEqualTo(1);
        cache.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(1000), 3, true);
        assertThat(cache.integer(ParameterCatalog.BATCH_SIZE, 200)).isEqualTo(1000);
    }

    @Test
    void organizationOverridesAreIsolatedAndFallBackToThePlatformDefault() {
        java.util.UUID orgA = java.util.UUID.fromString("00000000-0000-4000-8000-0000000000a1");
        java.util.UUID orgB = java.util.UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        cache.apply(ParameterCatalog.MAX_DEPTH, IntNode.valueOf(4), 1, true);
        cache.apply(orgA, ParameterCatalog.MAX_DEPTH, IntNode.valueOf(9), 1, true);

        assertThat(read(orgA)).isEqualTo(9);
        assertThat(read(orgB)).isEqualTo(4);
        assertThat(cache.integer(ParameterCatalog.MAX_DEPTH, 8)).isEqualTo(4);

        cache.apply(orgA, ParameterCatalog.MAX_DEPTH, IntNode.valueOf(9), 2, false);
        assertThat(read(orgA)).as("a removed override falls back to the platform default, not the factory").isEqualTo(4);
    }

    @Test
    void anOrganizationWithoutAnyRevisionUsesTheLocalValueUntilThePlatformDefaultArrives() {
        java.util.UUID orgA = java.util.UUID.fromString("00000000-0000-4000-8000-0000000000a1");

        assertThat(read(orgA)).isEqualTo(8);
    }

    private int read(java.util.UUID organizationId) {
        return com.utn.tpi.roadmap.common.organization.OrganizationContext.withOrganization(organizationId,
                () -> cache.integer(ParameterCatalog.MAX_DEPTH, 8));
    }
}
