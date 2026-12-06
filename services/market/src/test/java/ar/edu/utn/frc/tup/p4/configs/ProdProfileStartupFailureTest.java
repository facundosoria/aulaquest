package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.Application;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Starts the real application with {@code SPRING_PROFILES_ACTIVE=prod} (US-9727 T05): with the
 * mandatory variables empty, or with a mock forced by a variable, it does not start. Both fail while
 * the environment is prepared, before any bean or connection, so no infrastructure is needed.
 */
class ProdProfileStartupFailureTest {

    /**
     * Every mandatory prod variable, passed empty: what the compose sends for an unset {@code ${X:-}}.
     */
    private static final String[] EMPTY_VARIABLES = {
        "--SPRING_DATASOURCE_URL=",
        "--SPRING_DATASOURCE_USERNAME=",
        "--SPRING_DATASOURCE_PASSWORD=",
        "--SPRING_KAFKA_BOOTSTRAP_SERVERS=",
        "--KAFKA_SERVERS=",
        "--EUREKA_URL=",
        "--GATEWAY_URL=",
        "--JWKS_URL=",
        "--APP_CLIENT_SECRET=",
        "--server.port=0",
        "--management.server.port=0"
    };

    /**
     * Every mandatory prod variable with a value, plus the mock Accounting client.
     */
    private static final String[] MOCK_ACCOUNTING = {
        "--SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:1/market",
        "--SPRING_DATASOURCE_USERNAME=market",
        "--SPRING_DATASOURCE_PASSWORD=market",
        "--SPRING_KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:1",
        "--EUREKA_URL=http://127.0.0.1:1/eureka/",
        "--GATEWAY_URL=http://127.0.0.1:1",
        "--JWKS_URL=http://127.0.0.1:1/.well-known/jwks.json",
        "--APP_CLIENT_SECRET=secret",
        "--market.accounting.client=mock",
        "--server.port=0",
        "--management.server.port=0"
    };

    @Test
    @DisplayName("prod with the mandatory variables empty does not start and names all of them")
    void prodShouldNotStart_whenVariablesAreEmpty() {
        SpringApplicationBuilder application = new SpringApplicationBuilder(Application.class)
                .profiles(ProfileEnvironmentGuard.PROD_PROFILE);

        assertThatThrownBy(() -> application.run(EMPTY_VARIABLES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("The prod profile requires these environment variables")
                .hasMessageContaining("SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME, SPRING_DATASOURCE_PASSWORD, "
                        + "SPRING_KAFKA_BOOTSTRAP_SERVERS (or KAFKA_SERVERS), EUREKA_URL, GATEWAY_URL, JWKS_URL, "
                        + "APP_CLIENT_SECRET");
    }

    @Test
    @DisplayName("prod with the mock Accounting client forced by a variable does not start")
    void prodShouldNotStart_whenAccountingIsMock() {
        SpringApplicationBuilder application = new SpringApplicationBuilder(Application.class)
                .profiles(ProfileEnvironmentGuard.PROD_PROFILE);

        assertThatThrownBy(() -> application.run(MOCK_ACCOUNTING))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mock is only allowed with the dev profile")
                .hasMessageContaining("market.accounting.client");
    }
}
