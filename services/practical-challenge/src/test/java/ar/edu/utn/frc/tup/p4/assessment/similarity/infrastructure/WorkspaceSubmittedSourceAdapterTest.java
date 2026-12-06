package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SubmittedSourcePort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The adapter reads only attempts of the job's organization that have a delivered commit. */
@SuppressWarnings("unchecked")
class WorkspaceSubmittedSourceAdapterTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final WorkspaceService workspace = mock(WorkspaceService.class);
    private final ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);
    private final AttemptTemplateBindingJpaRepository bindings = mock(AttemptTemplateBindingJpaRepository.class);
    private final WorkspaceSubmittedSourceAdapter adapter = new WorkspaceSubmittedSourceAdapter(attempts, bindings,
            provider);

    private static AttemptEntity attempt(UUID organization, String sha) {
        return AttemptEntity.builder().id("attempt-1").organizationId(organization).submittedSha(sha).build();
    }

    @Test
    void readsTheFrozenFilesAndTheStarterOfAnAttemptOfTheOrganization() {
        AttemptEntity attempt = attempt(ORGANIZATION, "a".repeat(40));
        when(provider.getIfAvailable()).thenReturn(workspace);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(workspace.getFrozenSubmissionFiles(attempt)).thenReturn(List.of(new WorkspaceFile("A.java", "own")));
        when(workspace.getStarterFilesForAttempt(attempt, null))
                .thenReturn(List.of(new WorkspaceFile("S.java", "start")));

        Optional<SubmittedSourcePort.Sources> sources = adapter.read("attempt-1", ORGANIZATION);

        assertThat(sources).isPresent();
        assertThat(sources.get().files()).extracting(file -> file.path() + ":" + file.content())
                .containsExactly("A.java:own");
        assertThat(sources.get().starter()).extracting(file -> file.path()).containsExactly("S.java");
    }

    @Test
    void theStarterIsReadAtTheSanitizedCommitPinnedInTheAttemptBinding() {
        AttemptEntity attempt = attempt(ORGANIZATION, "a".repeat(40));
        when(provider.getIfAvailable()).thenReturn(workspace);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(bindings.findById("attempt-1")).thenReturn(Optional.of(AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").templateCommitSha("t".repeat(40)).sanitizedTemplateCommitSha("s".repeat(40))
                .build()));
        when(workspace.getStarterFilesForAttempt(attempt, "s".repeat(40)))
                .thenReturn(List.of(new WorkspaceFile("S.java", "pinned")));

        assertThat(adapter.read("attempt-1", ORGANIZATION).orElseThrow().starter())
                .extracting(file -> file.content()).containsExactly("pinned");
    }

    @Test
    void aBindingWithoutASanitizedCommitFallsBackToItsTemplateCommit() {
        AttemptEntity attempt = attempt(ORGANIZATION, "a".repeat(40));
        when(provider.getIfAvailable()).thenReturn(workspace);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(bindings.findById("attempt-1")).thenReturn(Optional.of(AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").templateCommitSha("t".repeat(40)).build()));
        when(workspace.getStarterFilesForAttempt(attempt, "t".repeat(40)))
                .thenReturn(List.of(new WorkspaceFile("S.java", "template")));

        assertThat(adapter.read("attempt-1", ORGANIZATION).orElseThrow().starter())
                .extracting(file -> file.content()).containsExactly("template");
    }

    @Test
    void anAttemptOfAnotherOrganizationOrWithoutACommitIsNeverRead() {
        when(provider.getIfAvailable()).thenReturn(workspace);
        when(attempts.findByIdWithChallenge("other")).thenReturn(Optional.of(attempt(UUID.randomUUID(),
                "a".repeat(40))));
        when(attempts.findByIdWithChallenge("open")).thenReturn(Optional.of(attempt(ORGANIZATION, null)));
        when(attempts.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThat(adapter.read("other", ORGANIZATION)).isEmpty();
        assertThat(adapter.read("open", ORGANIZATION)).isEmpty();
        assertThat(adapter.read("missing", ORGANIZATION)).isEmpty();
    }

    @Test
    void withoutAWorkspaceReaderThereIsNothingToRead() {
        when(provider.getIfAvailable()).thenReturn(null);

        assertThat(adapter.read("attempt-1", ORGANIZATION)).isEmpty();
    }
}
