package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiCodeFragmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SubmittedSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** La similitud del código final cuenta las respuestas del tutor y las del asistente. */
class FinalCodeAiSimilarityServiceTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String CODE = "int total = items.stream().mapToInt(Item::price).sum(); return total;";

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AiCodeFragmentRepository attempts = mock(AiCodeFragmentRepository.class);
    private final SubmittedSourcePort port = mock(SubmittedSourcePort.class);

    @SuppressWarnings("unchecked")
    private FinalCodeAiSimilarityService service() {
        ObjectProvider<SubmittedSourcePort> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(port);
        when(attempts.organizationOf(ATTEMPT_ID)).thenReturn(Optional.of(ORGANIZATION));
        when(port.read(ATTEMPT_ID, ORGANIZATION)).thenReturn(Optional.of(new SubmittedSourcePort.Sources(
                List.of(new SourceText("Main.java", CODE)), List.of())));
        return new FinalCodeAiSimilarityService(events, provider, attempts, JsonMapper.builder().build());
    }

    private static AttemptEvent response(String state) {
        return new AttemptEvent(UUID.randomUUID(), UUID.randomUUID(), 1L, "AI_RESPONSE", Instant.now(), null,
                "{\"state\":\"" + state + "\",\"message\":\"" + CODE + "\"}");
    }

    @Test
    void anAssistantAnsweredResponseCountsAsAnAnswer() {
        for (String state : List.of("completed", "ANSWERED", "answered")) {
            when(events.findAiServerEvents(ATTEMPT_ID)).thenReturn(List.of(response(state)));

            assertThat(service().similarity(ATTEMPT_ID)).contains(1.0);
        }
    }

    @Test
    void aFailedResponseDoesNotCount() {
        when(events.findAiServerEvents(ATTEMPT_ID)).thenReturn(List.of(response("FAILED")));

        assertThat(service().similarity(ATTEMPT_ID)).isEmpty();
    }
}
