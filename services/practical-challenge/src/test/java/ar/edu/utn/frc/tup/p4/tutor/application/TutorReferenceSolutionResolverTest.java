package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException.Reason;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TutorReferenceSolutionResolverTest {
    private static final String PRIVATE_CONTENT = "Private reviewed answer\nreturn 42;";
    private final UUID revisionId = UUID.randomUUID();
    private final TutorMessageCommand command = new TutorMessageCommand("attempt", "challenge", "cohort",
            "student", ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH, "Question", null, null);
    private AttemptTemplateBindingJpaRepository bindings;
    private ReferenceSolutionJpaRepository references;
    private TutorReferenceSolutionResolver resolver;

    @BeforeEach
    void setUp() {
        bindings = mock(AttemptTemplateBindingJpaRepository.class);
        references = mock(ReferenceSolutionJpaRepository.class);
        resolver = new TutorReferenceSolutionResolver(bindings, references);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void legacyAndUnconfiguredAttemptsNeverLookUpTheLatestReference(boolean legacy) {
        when(bindings.findById("attempt")).thenReturn(legacy ? Optional.empty()
                : Optional.of(binding(null)));
        assertThat(resolver.resolve(command)).isSameAs(command);
        verifyNoInteractions(references);
    }

    @Test
    void privateContentIsTransientAndRedactedFromCommandDiagnostics() {
        when(bindings.findById("attempt")).thenReturn(Optional.of(binding(revisionId)));
        when(references.findById(revisionId)).thenReturn(Optional.of(reference().build()));
        TutorMessageCommand enriched = resolver.resolve(command);
        assertThat(enriched.expectedSolution()).isEqualTo(PRIVATE_CONTENT);
        assertThat(enriched.toString()).contains("[REDACTED]").doesNotContain(PRIVATE_CONTENT);
        assertThat(command.expectedSolution()).isNull();
        assertThat(new TutorInteractionContext(enriched).command()).isEqualTo(command);
    }

    @ParameterizedTest
    @CsvSource({"missing,MISSING_REVISION", "challenge,CHALLENGE_MISMATCH", "commit,TEMPLATE_MISMATCH",
        "statement,STATEMENT_MISMATCH", "null-content,EMPTY_CONTENT", "blank-content,EMPTY_CONTENT"})
    void rejectsBrokenBindingsWithoutReturningPrivateContent(String mismatch, Reason reason) {
        when(bindings.findById("attempt")).thenReturn(Optional.of(binding(revisionId)));
        var reference = reference();
        switch (mismatch) {
            case "challenge" -> reference.challengeId("other-challenge");
            case "commit" -> reference.templateCommitSha("other-commit");
            case "statement" -> reference.statementHash("other-statement");
            case "null-content" -> reference.content(null);
            case "blank-content" -> reference.content(" ");
            default -> { /* A missing revision is represented by the empty lookup below. */ }
        }
        when(references.findById(revisionId)).thenReturn("missing".equals(mismatch)
                ? Optional.empty() : Optional.of(reference.build()));
        assertThatThrownBy(() -> resolver.resolve(command))
                .isInstanceOfSatisfying(TutorReferenceInvalidException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(reason))
                .hasMessage("The tutor could not respond due to a server error. Please try again later.");
    }

    private AttemptTemplateBindingEntity binding(UUID referenceId) {
        return AttemptTemplateBindingEntity.builder().attemptId("attempt").templateCommitSha("fixed-commit")
                .statementHash("fixed-statement").referenceRevisionId(referenceId).build();
    }

    private ReferenceSolutionEntity.ReferenceSolutionEntityBuilder reference() {
        return ReferenceSolutionEntity.builder().id(revisionId).challengeId("challenge")
                .templateCommitSha("fixed-commit").statementHash("fixed-statement").content(PRIVATE_CONTENT);
    }
}
