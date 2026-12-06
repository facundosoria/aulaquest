package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EgressWatchProperties;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Blocked egress becomes one flag per host; AI and code sites are a review signal, the rest a technical note. */
class EgressSignalServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID FIRST = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final EgressSignalService service = new EgressSignalService(events, new EgressWatchlist(
            new EgressWatchProperties(List.of("chatgpt.com", " Stackoverflow.com ", " "))));

    @Test
    void blockedEgressToAnAiOrCodeSiteIsAReviewSignalAndTheRestStaysATechnicalNote() {
        when(events.findEgressBlockedEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.EgressEvent(FIRST, "api.chatgpt.com"),
                new AssessmentEventReadRepository.EgressEvent(UUID.randomUUID(), "stackoverflow.com"),
                new AssessmentEventReadRepository.EgressEvent(UUID.randomUUID(), "notchatgpt.com"),
                new AssessmentEventReadRepository.EgressEvent(UUID.randomUUID(), null)));

        List<TimelineFlag> flags = service.analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code).containsExactly(
                "EGRESS_TO_WATCHED_HOST", "EGRESS_TO_WATCHED_HOST", "EGRESS_BLOCKED", "EGRESS_BLOCKED");
        assertThat(flags).extracting(TimelineFlag::category).containsExactly(
                "REVIEW_SIGNAL", "REVIEW_SIGNAL", "TECHNICAL_NOTE", "TECHNICAL_NOTE");
    }

    @Test
    void aggregatesEgressBlockedPerHostWithTheirEventIds() {
        UUID second = UUID.randomUUID();
        when(events.findEgressBlockedEvents(ATTEMPT)).thenReturn(List.of(
                new AssessmentEventReadRepository.EgressEvent(FIRST, "evil.example"),
                new AssessmentEventReadRepository.EgressEvent(second, "evil.example"),
                new AssessmentEventReadRepository.EgressEvent(UUID.randomUUID(), "other.example")));

        List<TimelineFlag> flags = service.analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code).containsOnly("EGRESS_BLOCKED");
        assertThat(flags.get(0).detail().get("host").asString()).isEqualTo("evil.example");
        assertThat(flags.get(0).detail().get("count").asInt()).isEqualTo(2);
        assertThat(flags.get(0).evidenceEventIds()).containsExactly(FIRST, second);
    }

    @Test
    void noBlockedEgressMeansNoFlags() {
        when(events.findEgressBlockedEvents(ATTEMPT)).thenReturn(List.of());

        assertThat(service.analyze(ATTEMPT)).isEmpty();
    }
}
