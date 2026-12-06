package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttemptTemplateBindingRefactoringTest {

    @Mock
    private BugFixBaselineService bugFixBaselines;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private ReferenceSolutionJpaRepository references;
    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private AttemptTemplateBindingJpaRepository bindings;
    @Mock
    private EvaluationRubricService rubrics;

    @Test
    void readsTheFrozenTestsCommit() {
        AttemptTemplateBindingService service = new AttemptTemplateBindingService(bugFixBaselines, challenges,
                references, attempts, bindings, rubrics);
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();
        AttemptTemplateBindingEntity binding = AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").refactoringBaselineId(UUID.randomUUID())
                .refactoringTestsCommitSha("b".repeat(40)).build();
        when(bindings.findById("attempt-1")).thenReturn(Optional.of(binding));

        assertThat(service.refactoringTestsCommitSha(attempt)).isEqualTo("b".repeat(40));
    }
}
