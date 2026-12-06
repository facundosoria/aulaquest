package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Guards the agnostic catalog (G09-HU39): no recovery marker lives on the
 * challenge definition. Recovery depends only on the Roadmap node and the
 * attempt type sent when opening the attempt.
 */
class ChallengeCatalogAgnosticTest {

    private static final Set<String> FORBIDDEN = Set.of("is_recovery", "recovery", "recovery_allowed");

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void catalogRequestsExposeNoRecoveryMarker() {
        ChallengeCreateRequest create = new ChallengeCreateRequest(
                "Title", "Statement", "THEORETICAL", "MEDIUM", 2, 60, null, null, null, null);
        ChallengeUpdateRequest update = new ChallengeUpdateRequest(
                "Title", "Statement", "MEDIUM", 2, 60, null, null, null, 1);

        assertThat(wireNames(create)).doesNotContainAnyElementsOf(FORBIDDEN);
        assertThat(wireNames(update)).doesNotContainAnyElementsOf(FORBIDDEN);
        assertThat(recordNames(ChallengeSettingsBody.class)).doesNotContainAnyElementsOf(FORBIDDEN);
    }

    @Test
    void recoveryTravelsOnTheAttemptOpeningInstead() {
        AttemptStartRequest opening = new AttemptStartRequest(
                UUID.randomUUID(), UUID.randomUUID(), AttemptType.LIVES, true);

        assertThat(wireNames(opening)).contains("is_mandatory", "attempt_type");
        assertThat(opening.attemptType()).isEqualTo(AttemptType.LIVES);
    }

    private Set<String> wireNames(Object request) {
        Map<?, ?> body = json.convertValue(request, Map.class);
        return body.keySet().stream().map(String::valueOf).collect(Collectors.toSet());
    }

    private static Set<String> recordNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());
    }
}
