package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rules of {@link ProfileEnvironmentGuard} (US-9727 T02/T03/T05) over a simulated environment.
 */
class ProfileEnvironmentGuardTest {

    private static final String ACCOUNTING_CLIENT = "market.accounting.client";
    private static final String TRANSPORT = "market.messaging.transport";
    private static final String ORDER_HOLDS_TRANSPORT = "market.holds.orders.transport";
    private static final String AI_CREDITS_CLIENT = "market.ai-credits.client";

    /**
     * Builds a {@code prod} environment with every mandatory property set.
     *
     * @return the complete prod environment
     */
    private static MockEnvironment completeProd() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://market-db:5432/market")
                .withProperty("spring.datasource.username", "market")
                .withProperty("spring.datasource.password", "s3cret")
                .withProperty("spring.kafka.bootstrap-servers", "event-bus:29092")
                .withProperty("eureka.client.service-url.defaultZone", "http://eureka:8761/eureka/")
                .withProperty("app.gateway-url", "http://api-gateway:8080")
                .withProperty("app.jwks-url", "http://api-gateway:8080/.well-known/jwks.json")
                .withProperty("app.client-secret", "client-secret")
                .withProperty(ACCOUNTING_CLIENT, "gateway")
                .withProperty(TRANSPORT, "kafka");
        environment.setActiveProfiles(ProfileEnvironmentGuard.PROD_PROFILE);
        return environment;
    }

    @Test
    @DisplayName("prod with every mandatory variable and real collaborators starts")
    void check_shouldPass_whenProdIsComplete() {
        assertThatCode(() -> ProfileEnvironmentGuard.check(completeProd())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("prod with blank and missing variables stops naming every one of them")
    void check_shouldNameEveryMissingVariable_whenProdVariablesAreBlankOrMissing() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.url", "")
                .withProperty("spring.datasource.password", "   ")
                .withProperty(ACCOUNTING_CLIENT, "gateway")
                .withProperty(TRANSPORT, "kafka");
        environment.setActiveProfiles(ProfileEnvironmentGuard.PROD_PROFILE);

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_URL")
                .hasMessageContaining("SPRING_DATASOURCE_USERNAME")
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD")
                .hasMessageContaining("SPRING_KAFKA_BOOTSTRAP_SERVERS")
                .hasMessageContaining("EUREKA_URL")
                .hasMessageContaining("GATEWAY_URL")
                .hasMessageContaining("JWKS_URL")
                .hasMessageContaining("APP_CLIENT_SECRET");
    }

    @Test
    @DisplayName("an unresolvable placeholder counts as missing instead of escaping as another error")
    void check_shouldTreatUnresolvablePlaceholderAsMissing() {
        MockEnvironment environment = completeProd().withProperty("app.jwks-url", "${JWKS_URL}");

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("JWKS_URL");
    }

    @Test
    @DisplayName("prod rejects the mock Accounting client even if a variable overrides the profile file")
    void check_shouldRejectMockAccounting_whenProfileIsProd() {
        MockEnvironment environment = completeProd().withProperty(ACCOUNTING_CLIENT, "mock");

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ACCOUNTING_CLIENT);
    }

    @Test
    @DisplayName("any explicit profile other than dev rejects the mock transport")
    void check_shouldRejectMockTransport_whenProfileIsNotDev() {
        MockEnvironment environment = new MockEnvironment().withProperty(TRANSPORT, " MOCK ");
        environment.setActiveProfiles("staging");

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TRANSPORT);
    }

    @Test
    @DisplayName("any explicit profile other than dev rejects mock order holds transport")
    void check_shouldRejectMockOrderHoldsTransport_whenProfileIsNotDev() {
        MockEnvironment environment = completeProd().withProperty(ORDER_HOLDS_TRANSPORT, "mock");
        environment.setActiveProfiles(ProfileEnvironmentGuard.PROD_PROFILE);

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ORDER_HOLDS_TRANSPORT);
    }

    @Test
    @DisplayName("prod rejects the mock AI credits client even if a variable overrides the profile file")
    void check_shouldRejectMockAiCreditsClient_whenProfileIsProd() {
        MockEnvironment environment = completeProd().withProperty(AI_CREDITS_CLIENT, "mock");

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(AI_CREDITS_CLIENT);
    }

    @Test
    @DisplayName("dev accepts every mock and needs no prod variable")
    void check_shouldAcceptMocks_whenProfileIsDev() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ACCOUNTING_CLIENT, "mock")
                .withProperty(TRANSPORT, "mock")
                .withProperty(ORDER_HOLDS_TRANSPORT, "mock")
                .withProperty(AI_CREDITS_CLIENT, "mock");
        environment.setActiveProfiles(ProfileEnvironmentGuard.DEV_PROFILE);

        assertThatCode(() -> ProfileEnvironmentGuard.check(environment)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("no active profile (unit and slice tests) is not checked")
    void check_shouldSkip_whenNoProfileIsActive() {
        MockEnvironment environment = new MockEnvironment().withProperty(ACCOUNTING_CLIENT, "mock");

        assertThatCode(() -> ProfileEnvironmentGuard.check(environment)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("dev and prod together are rejected")
    void check_shouldReject_whenDevAndProdAreBothActive() {
        MockEnvironment environment = completeProd();
        environment.setActiveProfiles(ProfileEnvironmentGuard.DEV_PROFILE, ProfileEnvironmentGuard.PROD_PROFILE);

        assertThatThrownBy(() -> ProfileEnvironmentGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot be active together");
    }
}
