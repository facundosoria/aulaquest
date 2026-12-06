package ar.edu.utn.frc.tup.p4.shared.integration.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReconciliationRequiredException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationInput;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;

/** Opt-in contract against a disposable Accounting and its isolated database. */
@EnabledIfEnvironmentVariable(named = "ACCOUNTING_ISOLATED_CONTRACT_TEST", matches = "true")
class AccountingLiveContractTest {
    private static final String PATH = "/api/accounting/courses/{courseId}/challenge-reservations";
    private static final String SCOPE = "accounting.reservation.write";

    @Test
    void actualHttpPeerPreservesRoundsAndRejectsLegacyAmbiguity() {
        URI base = URI.create(required("ACCOUNTING_ISOLATED_BASE_URL"));
        assertThat(base.getHost()).isEqualTo("127.0.0.1");
        UUID organization = uuid("ACCOUNTING_ISOLATED_ORGANIZATION");
        UUID student = uuid("ACCOUNTING_ISOLATED_STUDENT");
        UUID course = uuid("ACCOUNTING_ISOLATED_COURSE");
        UUID attempt = UUID.randomUUID();
        GatewayServiceTokenProvider tokens = mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("accounting-service", SCOPE, organization)).thenReturn("isolated-token");
        RestClient client = RestClient.builder().baseUrl(base.toString()).requestInterceptor((request, body, next) -> {
            request.getHeaders().set("X-Principal-Type", "service");
            request.getHeaders().set("X-Service-Id", "challenges-engine");
            request.getHeaders().set("X-Service-Scopes", "MS," + SCOPE);
            request.getHeaders().set("X-Organization-Id", organization.toString());
            return next.execute(request, body);
        }).build();
        GatewayChallengeReservationClient gateway = new GatewayChallengeReservationClient(
                client, tokens, PATH, "accounting-service", SCOPE);
        ReservationInput input = new ReservationInput(attempt, student, course, ChallengeCategory.NORMAL,
                ChallengeType.PRACTICAL, true, ItemReservationPolicy.unrestricted(), false, organization);

        ReservationOutcome first = gateway.reserve(input, List.of(), 1);
        assertThat(first.lifeHoldId()).isNotBlank();
        UUID releaseKey = UUID.randomUUID();
        assertThat(gateway.release(input, 1, releaseKey).alreadyReleased()).isFalse();
        assertThat(gateway.release(input, 1, releaseKey).alreadyReleased()).isTrue();
        ReservationOutcome second = gateway.reserve(input, List.of(), 2);
        assertThat(second.lifeHoldId()).isNotBlank().isNotEqualTo(first.lifeHoldId());
        assertThat(gateway.release(input, 2, UUID.randomUUID()).alreadyReleased()).isFalse();
        assertThatThrownBy(() -> gateway.reserve(input, List.of(), 1))
                .isInstanceOfSatisfying(AccountingReservationRejectedException.class,
                        failure -> assertThat(failure.getReason()).isEqualTo("RESERVATION_GENERATION_INVALID"));

        ReservationInput legacy = new ReservationInput(uuid("ACCOUNTING_ISOLATED_LEGACY_ATTEMPT"),
                student, course, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, true,
                ItemReservationPolicy.unrestricted(), false, organization);
        assertThatThrownBy(() -> gateway.release(legacy, 1, UUID.randomUUID()))
                .isInstanceOf(AccountingReconciliationRequiredException.class);
        assertThatThrownBy(() -> gateway.reserve(legacy, List.of(), 1))
                .isInstanceOfSatisfying(AccountingReservationRejectedException.class,
                        failure -> assertThat(failure.getReason()).isEqualTo("RESERVATION_RECONCILIATION_REQUIRED"));
    }

    private static UUID uuid(String name) {
        return UUID.fromString(required(name));
    }

    private static String required(String name) {
        return java.util.Objects.requireNonNull(System.getenv(name), name + " is required for the isolated test");
    }
}
