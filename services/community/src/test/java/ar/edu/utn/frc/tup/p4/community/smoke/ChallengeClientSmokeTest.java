package ar.edu.utn.frc.tup.p4.community.smoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClient;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Smoke test de sanidad y carga básica para {@link ChallengeClient}.
 */
class ChallengeClientSmokeTest {

    @Test
    @DisplayName("El cliente debe estar anotado con @Component e implementar ChallengeClientPort")
    void componentStructureSmoke() {
        assertThat(ChallengeClient.class.isAnnotationPresent(Component.class)).isTrue();
        assertThat(ChallengeClientPort.class.isAssignableFrom(ChallengeClient.class)).isTrue();
    }

    @Test
    @DisplayName("El constructor debe instanciar correctamente con dependencias válidas")
    void constructorInstantiationSmoke() {
        final RestClient restClient = RestClient.builder().baseUrl("http://gateway.test").build();
        final ServiceTokenProvider serviceTokenProvider = mock(ServiceTokenProvider.class);

        final ChallengeClient client = new ChallengeClient(restClient, serviceTokenProvider);
        assertThat(client).isNotNull();
    }

    @Test
    @DisplayName("El constructor debe rechazar parámetros nulos (fail-fast)")
    void constructorNullRejectionSmoke() {
        final RestClient restClient = RestClient.builder().baseUrl("http://gateway.test").build();
        final ServiceTokenProvider serviceTokenProvider = mock(ServiceTokenProvider.class);

        assertThatThrownBy(() -> new ChallengeClient(null, serviceTokenProvider))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("gatewayRestClient");

        assertThatThrownBy(() -> new ChallengeClient(restClient, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("serviceTokenProvider");
    }

    @Test
    @DisplayName("El constructor principal debe estar anotado con @Autowired para resolver ambigüedades")
    void constructorAutowiredSmoke() throws NoSuchMethodException {
        final var constructor = ChallengeClient.class.getConstructor(
                RestClient.class, ServiceTokenProvider.class, OrganizationPolicy.class);
        assertThat(constructor.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class))
                .isTrue();
    }
}
