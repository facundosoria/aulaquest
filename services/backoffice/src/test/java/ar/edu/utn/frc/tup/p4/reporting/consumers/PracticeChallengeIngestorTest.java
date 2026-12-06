package ar.edu.utn.frc.tup.p4.reporting.consumers;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PracticeChallengeIngestorTest {

    private static final ConsumerRecord<String, String> RECORD =
            new ConsumerRecord<>("challenges.events", 0, 0L, "alu-1", "{}");

    private static final Set<String> AGREED_TYPES = Set.of("PRACTICE_GRADED");

    @Mock
    private RawEnvelopeIngestor rawEnvelopeIngestor;

    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();

    private PracticeChallengeIngestor ingestor(boolean enabled, Set<String> eventTypes) {
        return new PracticeChallengeIngestor(rawEnvelopeIngestor, enabled, eventTypes, meterRegistry);
    }

    private double dropped(String reason) {
        return meterRegistry.get(PracticeChallengeIngestor.DROPPED_METRIC)
                .tag("source", "T05").tag("reason", reason).counter().count();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tema-05-practice-service", "THEME-05-PRACTICE-SERVICE", " tema-05-practicos "})
    @DisplayName("A tema-05 or THEME-05 producer is practice-service, in any case and with spaces around")
    void isPracticeProducer_t05Producer_returnsTrue(String producer) {
        // GIVEN
        PracticeChallengeIngestor ingestor = ingestor(true, AGREED_TYPES);

        // WHEN
        boolean practice = ingestor.isPracticeProducer(producer);

        // THEN
        assertThat(practice).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"THEME-02-CHALLENGE-ENGINE", "tema-03-desafios", "tema-050-other", "tema-05-",
        "my-tema-05-service"})
    @DisplayName("Any other producer, or none, is not practice-service")
    void isPracticeProducer_otherProducer_returnsFalse(String producer) {
        // GIVEN
        PracticeChallengeIngestor ingestor = ingestor(true, AGREED_TYPES);

        // WHEN
        boolean practice = ingestor.isPracticeProducer(producer);

        // THEN
        assertThat(practice).isFalse();
    }

    @Test
    @DisplayName("With the T05 flag on the record is stored with its team, consumer name and only the agreed types")
    void ingest_enabledWithAgreedTypes_delegatesWithTheTypes() {
        // GIVEN
        PracticeChallengeIngestor ingestor = ingestor(true, Set.of(" PRACTICE_GRADED ", ""));

        // WHEN
        ingestor.ingest(RECORD);

        // THEN
        verify(rawEnvelopeIngestor).ingest(RECORD, PracticeChallengeIngestor.SOURCE_TEAM,
                PracticeChallengeIngestor.CONSUMER_NAME, AGREED_TYPES);
    }

    @Test
    @DisplayName("With the T05 flag on but no agreed type nothing is stored, and the drop is counted")
    void ingest_enabledWithoutAgreedTypes_dropsAndCounts() {
        // GIVEN
        PracticeChallengeIngestor ingestor = ingestor(true, Set.of());

        // WHEN
        ingestor.ingest(RECORD);

        // THEN
        verifyNoInteractions(rawEnvelopeIngestor);
        assertThat(dropped(PracticeChallengeIngestor.REASON_NO_AGREED_TYPES)).isEqualTo(1.0);
        assertThat(dropped(PracticeChallengeIngestor.REASON_SOURCE_OFF)).isZero();
    }

    @Test
    @DisplayName("With the T05 flag off every record is dropped and counted")
    void ingest_disabled_dropsAndCountsEveryRecord() {
        // GIVEN
        PracticeChallengeIngestor ingestor = ingestor(false, AGREED_TYPES);

        // WHEN: up to the second INFO line, on the 101st drop
        for (int i = 0; i < PracticeChallengeIngestor.LOG_EVERY + 1; i++) {
            ingestor.ingest(RECORD);
        }

        // THEN
        verifyNoInteractions(rawEnvelopeIngestor);
        assertThat(dropped(PracticeChallengeIngestor.REASON_SOURCE_OFF))
                .isEqualTo(PracticeChallengeIngestor.LOG_EVERY + 1.0);
    }
}
