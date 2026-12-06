package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengeHistoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeHistoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * H-63 - El snapshot de una entrada del historial que no sirve para restaurar: 422 con su codigo, nunca un 500.
 */
class ChallengeHistoryServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("0f1e2d3c-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE = UUID.fromString("0f1e2d3c-0000-4000-8000-000000000002");
    private static final UUID CONTENT = UUID.fromString("0f1e2d3c-0000-4000-8000-000000000003");
    private static final long ENTRY = 9L;

    private final ChallengeHistoryRepository history = mock(ChallengeHistoryRepository.class);
    private final ChallengeHistoryService service = new ChallengeHistoryService(history, null, null, null,
            JsonMapper.builder().build(), Clock.systemUTC(), null, mock(TransactionTemplate.class));

    @Test
    @DisplayName("H-63: un snapshot completo devuelve el puntaje de cada pregunta")
    void aCompleteSnapshotGivesThePointsOfEachItem() {
        givenDetail("{\"after\":{\"items\":[{\"item_version_id\":11,\"points\":50.00},"
                + "{\"item_version_id\":12,\"points\":\"30\"}]}}");

        // Un numero del JSON llega como double: se compara el valor, no la escala.
        final Map<Long, BigDecimal> points = service.pointsAfter(ORGANIZATION, CHALLENGE, CONTENT, ENTRY);
        assertThat(points).containsOnlyKeys(11L, 12L);
        assertThat(points.get(11L)).isEqualByComparingTo("50");
        assertThat(points.get(12L)).isEqualByComparingTo("30");
    }

    @Test
    @DisplayName("H-63: un item sin points es 422 history.snapshot.invalid, no un NumberFormatException")
    void anItemWithoutPointsIsRejected() {
        givenDetail("{\"after\":{\"items\":[{\"item_version_id\":11}]}}");

        assertInvalid();
    }

    @Test
    @DisplayName("H-63: un item sin item_version_id es 422, no un 0 que se ignora en silencio")
    void anItemWithoutItemVersionIdIsRejected() {
        givenDetail("{\"after\":{\"items\":[{\"points\":50}]}}");

        assertInvalid();
    }

    @Test
    @DisplayName("H-63: un item_version_id que no es entero es 422")
    void anItemVersionIdThatIsNotAnIntegerIsRejected() {
        givenDetail("{\"after\":{\"items\":[{\"item_version_id\":\"abc\",\"points\":50}]}}");

        assertInvalid();
    }

    @Test
    @DisplayName("H-63: un points que no es un numero es 422")
    void pointsThatAreNotANumberAreRejected() {
        givenDetail("{\"after\":{\"items\":[{\"item_version_id\":11,\"points\":\"mucho\"}]}}");

        assertInvalid();
    }

    @Test
    @DisplayName("H-63: un detalle que no es JSON es 422, no un 500")
    void aMalformedDetailIsRejected() {
        givenDetail("{\"after\":{\"items\":[");

        assertInvalid();
    }

    @Test
    @DisplayName("H-63: una entrada sin items en el snapshot es 422")
    void anEntryWithoutItemsIsRejected() {
        givenDetail("{\"after\":{\"config\":{}}}");

        assertInvalid();
    }

    private void givenDetail(final String detail) {
        final ChallengeHistoryEntity entry = new ChallengeHistoryEntity();
        entry.setOrganizationId(ORGANIZATION);
        entry.setChallengeId(CHALLENGE);
        entry.setContentId(CONTENT);
        entry.setDetail(detail);
        when(history.findById(ENTRY)).thenReturn(Optional.of(entry));
    }

    private void assertInvalid() {
        assertThatThrownBy(() -> service.pointsAfter(ORGANIZATION, CHALLENGE, CONTENT, ENTRY))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_HISTORY_SNAPSHOT_INVALID);
                    assertThat(ex.getStatusCode().value()).isEqualTo(422);
                });
    }
}
