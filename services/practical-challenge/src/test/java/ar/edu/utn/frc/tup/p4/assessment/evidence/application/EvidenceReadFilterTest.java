package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter.SourceFilter;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvidenceReadFilterTest {
    @Test
    void normalizesMultipleTypesWithoutRequiringADateRange() {
        assertThat(EvidenceReadFilter.normalizeTypes(" HEARTBEAT,FILE_CHANGED,HEARTBEAT "))
                .isEqualTo("FILE_CHANGED,HEARTBEAT");
        assertThat(EvidenceReadFilter.normalizeTypes(" FUTURE_EVENT ")).isEqualTo("FUTURE_EVENT");
        assertThat(EvidenceReadFilter.normalizeTypes(null)).isNull();
        assertThat(EvidenceReadFilter.normalizeTypes(" ")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"HEARTBEAT,", ",FILE_CHANGED", "HEARTBEAT,,FILE_CHANGED", "heartbeat",
        "HEARTBEAT,FILE-CHANGED", "HEARTBEAT') OR 1=1 --"})
    void rejectsMalformedTypeSelections(String value) {
        assertThatThrownBy(() -> EvidenceReadFilter.normalizeTypes(value))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void boundsTypeIdentifiersAndTheSizeOfASelection() {
        String maximum = String.join(",", IntStream.range(0, 64).mapToObj(index -> "TYPE_" + index).toList());
        assertThat(EvidenceReadFilter.normalizeTypes(maximum).split(",")).hasSize(64);
        assertThat(EvidenceReadFilter.normalizeTypes("A".repeat(80))).hasSize(80);
        assertThatThrownBy(() -> EvidenceReadFilter.normalizeTypes(maximum + ",TYPE_64"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EvidenceReadFilter.normalizeTypes("A".repeat(81)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EvidenceReadFilter.normalizeTypes("A".repeat(5185)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void preservesExactHalfOpenBoundsAndSourceIdentity() {
        String id = UUID.randomUUID().toString();
        var filter = EvidenceReadFilter.parse("2026-10-01T10:00:00.123Z", "2026-10-01T10:01:00Z",
                SourceFilter.parse("CLIENT", "AGENT", id, id));
        assertThat(filter.fromTs()).isEqualTo(Instant.parse("2026-10-01T10:00:00.123Z"));
        assertThat(filter.toTs()).isEqualTo(Instant.parse("2026-10-01T10:01:00Z"));
        assertThat(filter.stream()).isEqualTo("CLIENT");
        assertThat(filter.origin()).isEqualTo("AGENT");
        assertThat(filter.sessionId()).isEqualTo(UUID.fromString(id));
        assertThat(filter.eventId()).isEqualTo(UUID.fromString(id));
        assertThat(EvidenceReadFilter.parse(null, null, SourceFilter.NONE)).isEqualTo(EvidenceReadFilter.NONE);
        assertThat(EvidenceReadFilter.parse(null, null, null)).isEqualTo(EvidenceReadFilter.NONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "invalid", "2026-10-01T10:01:00+01:00", "2026-10-01T10:00:00Z",
            "2026-10-01T09:59:00Z", "2026-10-02T10:00:01Z"})
    void rejectsInvalidRange(String end) {
        assertThatThrownBy(() -> EvidenceReadFilter.parse("2026-10-01T10:00:00Z", end,
                SourceFilter.NONE)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnpairedBoundsAndUncontrolledSourceCodes() {
        assertThatThrownBy(() -> EvidenceReadFilter.parse(null, "2026-10-01T10:00:00Z", SourceFilter.NONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceFilter.parse("CLIENT' OR true", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceFilter.parse(null, "A".repeat(81), null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceFilter.parse(null, null, "invalid", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
