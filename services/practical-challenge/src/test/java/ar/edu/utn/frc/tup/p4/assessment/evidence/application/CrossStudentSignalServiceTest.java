package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCategory;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CrossStudentReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CrossStudentReadRepository.SharedPaste;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.SharedSignalProperties;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The flags built from what two students of a course share. */
class CrossStudentSignalServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID PASTE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PASTE_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final CrossStudentReadRepository repository = mock(CrossStudentReadRepository.class);
    private final CrossStudentSignalService service = new CrossStudentSignalService(repository,
            new SharedSignalProperties(200, 2));

    @Test
    void oneFlagPerSharedPasteListsTheOtherAttemptsOnceWithTheCaveat() {
        when(repository.findSharedPastes(ATTEMPT, 200)).thenReturn(List.of(
                new SharedPaste(PASTE_A, "h1", 500, "attempt-2"), new SharedPaste(PASTE_A, "h1", 500, "attempt-3"),
                new SharedPaste(PASTE_A, "h1", 500, "attempt-2"), new SharedPaste(PASTE_B, "h2", 300, "attempt-2")));
        when(repository.findSharedDeviceAttempts(ATTEMPT)).thenReturn(List.of());

        List<TimelineFlag> flags = service.analyze(ATTEMPT);

        assertThat(flags).hasSize(2);
        assertThat(flags).extracting(TimelineFlag::code).containsOnly("SHARED_EXTERNAL_PASTE");
        assertThat(flags).extracting(TimelineFlag::category).containsOnly(FlagCategory.REVIEW_SIGNAL.name());
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(PASTE_A);
        assertThat(flags.get(0).detail().path("otherAttempts").asInt()).isEqualTo(2);
        assertThat(flags.get(0).detail().path("chars").asLong()).isEqualTo(500);
        assertThat(flags.get(0).detail().path("note").asString()).contains("does not say who copied");
        assertThat(flags.get(1).evidenceEventIds()).containsExactly(PASTE_B);
    }

    @Test
    void aSharedDeviceIsOneFlagThatSaysTwoStudentsMayShareAComputer() {
        when(repository.findSharedPastes(ATTEMPT, 200)).thenReturn(List.of());
        when(repository.findSharedDeviceAttempts(ATTEMPT)).thenReturn(List.of("attempt-2", "attempt-3", "attempt-4"));

        List<TimelineFlag> flags = service.analyze(ATTEMPT);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SHARED_DEVICE");
            assertThat(flag.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL.name());
            assertThat(flag.evidenceEventIds()).isEmpty();
            assertThat(flag.detail().path("otherAttempts").asInt()).isEqualTo(3);
            assertThat(flag.detail().path("otherAttemptIds")).hasSize(2);
            assertThat(flag.detail().path("note").asString()).contains("legitimately share a computer");
        });
    }

    @Test
    void nothingSharedMeansNoFlags() {
        when(repository.findSharedPastes(ATTEMPT, 200)).thenReturn(List.of());
        when(repository.findSharedDeviceAttempts(ATTEMPT)).thenReturn(List.of());

        assertThat(service.analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void thePasteListIsCappedButTheFullCountStays() {
        when(repository.findSharedPastes(ATTEMPT, 200)).thenReturn(IntStream.range(0, 5)
                .mapToObj(index -> new SharedPaste(PASTE_A, "h", 500, "attempt-" + index)).toList());
        when(repository.findSharedDeviceAttempts(ATTEMPT)).thenReturn(List.of());

        TimelineFlag flag = service.analyze(ATTEMPT).get(0);

        assertThat(flag.detail().path("otherAttemptIds")).hasSize(2);
        assertThat(flag.detail().path("otherAttempts").asInt()).isEqualTo(5);
    }

    @Test
    void thresholdsMustBePositive() {
        assertThatThrownBy(() -> new SharedSignalProperties(0, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SharedSignalProperties(200, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
