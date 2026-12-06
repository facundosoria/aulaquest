package ar.edu.utn.frc.tup.p4.common.integration;

import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Unit tests of the source of RestClient builders for outbound clients (04-T1).
 */
@Tag("unit")
public class ManagedRestClientBuildersTest {

    @Test
    @DisplayName("create returns the builder managed by Spring and wires the observation registry")
    void create_managedBuilderAndRegistry_returnsManagedBuilderWithRegistry() {
        // GIVEN
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        RestClient.Builder managed = mock(RestClient.Builder.class);
        ObservationRegistry registry = ObservationRegistry.create();
        beans.addBean("restClientBuilder", managed);
        beans.addBean("observationRegistry", registry);
        ManagedRestClientBuilders builders = new ManagedRestClientBuilders(
                beans.getBeanProvider(RestClient.Builder.class), beans.getBeanProvider(ObservationRegistry.class));

        // WHEN
        RestClient.Builder builder = builders.create();

        // THEN
        assertSame(managed, builder);
        verify(managed).observationRegistry(registry);
    }

    @Test
    @DisplayName("create falls back to a plain builder when Spring manages none")
    void create_noManagedBuilder_returnsPlainBuilder() {
        // GIVEN
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        ManagedRestClientBuilders builders = new ManagedRestClientBuilders(
                beans.getBeanProvider(RestClient.Builder.class), beans.getBeanProvider(ObservationRegistry.class));

        // WHEN
        RestClient.Builder builder = builders.create();

        // THEN
        assertNotNull(builder.build());
    }
}
