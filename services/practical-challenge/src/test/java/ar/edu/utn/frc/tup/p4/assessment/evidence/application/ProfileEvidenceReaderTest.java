package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository.AttemptFacts;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The profile reads the questions of the student, not the steps the agent took by itself. */
class ProfileEvidenceReaderTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AiUsageProfileRepository profiles = mock(AiUsageProfileRepository.class);
    private final CodeProvenanceService provenance = mock(CodeProvenanceService.class);
    private final FinalCodeAiSimilarityService similarity = mock(FinalCodeAiSimilarityService.class);

    private ProfileEvidenceReader reader() {
        AiEvidenceProperties evidence = new AiEvidenceProperties(
                new AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5),
                        Duration.ofSeconds(10)), null, new AiEvidenceProperties.Usage(Duration.ofMinutes(10), 0.7), null);
        AiUsageProfileProperties properties = new AiUsageProfileProperties(Duration.ofMinutes(5),
                Duration.ofMinutes(10), Duration.ofSeconds(5), null, null);
        return new ProfileEvidenceReader(events, profiles, new AgentEditCorrelationService(events, evidence, MAPPER),
                provenance, similarity, properties, MAPPER);
    }

    private static AttemptEvent server(String type, int offset, String payload) {
        return new AttemptEvent(UUID.randomUUID(), SESSION, offset, type, T0.plusSeconds(offset),
                T0.plusSeconds(offset), payload);
    }

    @Test
    void anEmptyContinuationIsNotAPromptAndTheEditorBlockIsNotPartOfTheQuestion() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(profiles.findWorkEvents(ATTEMPT)).thenReturn(List.of());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"aiPolicy\":\"AGENT\",\"initiator\":\"STUDENT\","
                        + "\"message\":\"[Active file in the editor: src/A.java, line 3]\\n[Content of src/A.java,"
                        + " lines 1-1; use it:]\\n```\\nclass A {}\\n```\\nexplicame esto\",\"intentLabel\":\"other\"}"),
                server("AI_REQUEST", 5, "{\"interactionKey\":\"k2\",\"aiPolicy\":\"AGENT\",\"initiator\":\"AGENT\","
                        + "\"message\":\"\",\"continuation\":true}"),
                server("AI_REQUEST", 9, "{\"interactionKey\":\"k3\",\"aiPolicy\":\"AGENT\",\"message\":\"\"}")));

        ProfileEvidence evidence = reader().read(ATTEMPT, new AttemptFacts(UUID.randomUUID(), "AGENT", T0));

        assertThat(evidence.prompts()).singleElement().satisfies(prompt -> {
            assertThat(prompt.message()).isEqualTo("explicame esto");
            assertThat(prompt.hasContext()).isTrue();
        });
    }
}
