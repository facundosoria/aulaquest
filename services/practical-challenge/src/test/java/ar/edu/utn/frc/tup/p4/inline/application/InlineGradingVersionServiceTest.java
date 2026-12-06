package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InlineGradingVersionServiceTest {

    private static final String CHALLENGE = "challenge-1";

    private static final String SOURCE = "a\nb\nc\n";

    private static final String KEY = """
            schema_version: 1
            type: BUG_HUNTING
            bugs:
              - id: b1
                lines: { from: 2, to: 3 }
            """;

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    private final InlineGradingVersionJpaRepository repository = mock(InlineGradingVersionJpaRepository.class);

    private final InlineGradingVersionService service = new InlineGradingVersionService(workspace, repository);

    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE).build();

    @Test
    void createsAVersionWithTheSourceAndTheParsedKey() {
        snapshot(SOURCE, KEY);
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        InlineGradingVersionEntity version = service.resolve(challenge, ChallengeType.BUG_HUNTING);

        assertThat(version.getSource()).isEqualTo(SOURCE);
        assertThat(version.getTemplateCommitSha()).isEqualTo("sha-1");
        AnswerKey key = service.answerKey(version);
        assertThat(key.type()).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(key.bugs().get(0).lines()).isEqualTo(new LineRange(2, 3));
    }

    @Test
    void readsTheMainSourceOfTheLanguageWhenTheKeyNamesNone() {
        when(workspace.readInlineTemplate(CHALLENGE)).thenReturn(new InlineTemplateSnapshot("sha-1",
                List.of(new WorkspaceFile(AnswerKey.DEFAULT_SOURCE, "java"), new WorkspaceFile("src/Exercise/Solution.cs",
                        SOURCE)), List.of(new WorkspaceFile(AnswerKey.PATH, KEY)), "src/Exercise/Solution.cs"));
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        InlineGradingVersionEntity version = service.resolve(challenge, ChallengeType.BUG_HUNTING);

        assertThat(version.getSource()).isEqualTo(SOURCE);
        assertThat(service.answerKey(version).source()).isEqualTo("src/Exercise/Solution.cs");
    }

    @Test
    void anSqlVersionStartsWithTheStarterTextOfTheTemplate() {
        String sqlKey = """
                schema_version: 1
                type: SQL_QUERY
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                reference: "SELECT a FROM t"
                """;
        when(workspace.readInlineTemplate(CHALLENGE)).thenReturn(new InlineTemplateSnapshot("sha-1",
                List.of(new WorkspaceFile("README.md", "readme"),
                        new WorkspaceFile("starter.sql", "-- start here\nSELECT\n")),
                List.of(new WorkspaceFile(AnswerKey.PATH, sqlKey))));
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        InlineGradingVersionEntity version = service.resolve(challenge, ChallengeType.SQL_QUERY);

        assertThat(version.getSource()).isEqualTo("-- start here\nSELECT\n");
        assertThat(service.answerKey(version).source()).isEqualTo("starter.sql");
    }

    @Test
    void reusesTheVersionOfTheSameTemplateCommit() {
        snapshot(SOURCE, KEY);
        InlineGradingVersionEntity existing = InlineGradingVersionEntity.builder().id(UUID.randomUUID())
                .practicalChallengeId(CHALLENGE).templateCommitSha("sha-1").source(SOURCE).answerKey("{}")
                .createdAt(Instant.now()).build();
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1"))
                .thenReturn(Optional.of(existing));

        assertThat(service.resolve(challenge, ChallengeType.BUG_HUNTING)).isSameAs(existing);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void reusesTheVersionOfTheSameMainAndTestsCommits() {
        sqlSnapshot("sha-1", "tests-1", false);
        InlineGradingVersionEntity existing = InlineGradingVersionEntity.builder().id(UUID.randomUUID())
                .practicalChallengeId(CHALLENGE).templateCommitSha("sha-1").testsCommitSha("tests-1")
                .source("SELECT 1").answerKey("{}").createdAt(Instant.now()).build();
        when(repository.findByPracticalChallengeIdAndTemplateCommitShaAndTestsCommitSha(CHALLENGE, "sha-1", "tests-1"))
                .thenReturn(Optional.of(existing));

        assertThat(service.resolve(challenge, ChallengeType.SQL_QUERY)).isSameAs(existing);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void createsANewVersionWhenOnlyTheTestsCommitChanges() {
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.findByPracticalChallengeIdAndTemplateCommitShaAndTestsCommitSha(any(), any(), any()))
                .thenReturn(Optional.empty());

        // The first attempt reads a key without the answer file: it stays in the browser.
        sqlSnapshot("sha-1", "tests-1", false);
        InlineGradingVersionEntity first = service.resolve(challenge, ChallengeType.SQL_QUERY);
        assertThat(first.getTemplateCommitSha()).isEqualTo("sha-1");
        assertThat(first.getTestsCommitSha()).isEqualTo("tests-1");
        assertThat(service.answerKey(first).source()).isEqualTo("starter.sql");

        // The professor adds the answer file: only the tests branch moves, and the key must apply.
        sqlSnapshot("sha-1", "tests-2", true);
        InlineGradingVersionEntity second = service.resolve(challenge, ChallengeType.SQL_QUERY);

        assertThat(second.getTemplateCommitSha()).isEqualTo("sha-1");
        assertThat(second.getTestsCommitSha()).isEqualTo("tests-2");
        assertThat(service.answerKey(second).source()).isEqualTo("solution.sql");
        assertThat(second).isNotSameAs(first);
    }

    @Test
    void readsTheVersionAConcurrentStartCreated() {
        snapshot(SOURCE, KEY);
        InlineGradingVersionEntity concurrent = InlineGradingVersionEntity.builder().id(UUID.randomUUID()).build();
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1"))
                .thenReturn(Optional.empty(), Optional.of(concurrent));
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThat(service.resolve(challenge, ChallengeType.BUG_HUNTING)).isSameAs(concurrent);
    }

    @Test
    void refusesAMissingAMalformedOrAnInconsistentKey() {
        when(repository.findByPracticalChallengeIdAndTemplateCommitSha(any(), any())).thenReturn(Optional.empty());

        snapshot(SOURCE, null);
        assertThatThrownBy(() -> service.resolve(challenge, ChallengeType.BUG_HUNTING))
                .isInstanceOf(InlineAttemptConflictException.class).hasMessageContaining("has no answer key");

        snapshot(SOURCE, "schema_version: 1");
        assertThatThrownBy(() -> service.resolve(challenge, ChallengeType.BUG_HUNTING))
                .isInstanceOf(InlineAttemptConflictException.class).hasMessageContaining("type is required");

        snapshot("one line", KEY);
        assertThatThrownBy(() -> service.resolve(challenge, ChallengeType.BUG_HUNTING))
                .isInstanceOf(InlineAttemptConflictException.class).hasMessageContaining("outside the source");
    }

    @Test
    void failsLoudlyForAnUnknownVersion() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.find(id)).isInstanceOf(IllegalStateException.class);
    }

    private void snapshot(String source, String key) {
        List<WorkspaceFile> hidden = key == null ? List.of() : List.of(new WorkspaceFile(AnswerKey.PATH, key));
        when(workspace.readInlineTemplate(CHALLENGE)).thenReturn(new InlineTemplateSnapshot("sha-1",
                List.of(new WorkspaceFile(AnswerKey.DEFAULT_SOURCE, source)), hidden));
    }

    /**
     * Snapshot of an SQL challenge read at both commits. With the answer file declared, the key points
     * at {@code solution.sql}, which is what moves the attempt to the desktop app.
     */
    private void sqlSnapshot(String mainSha, String testsSha, boolean withAnswerFile) {
        String key = """
                schema_version: 1
                type: SQL_QUERY
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                reference: "SELECT a FROM t"
                """ + (withAnswerFile ? "source: solution.sql\n" : "");
        List<WorkspaceFile> main = List.of(new WorkspaceFile("README.md", "readme"),
                new WorkspaceFile("starter.sql", "-- start here\nSELECT\n"),
                new WorkspaceFile("solution.sql", "SELECT a FROM t\n"));
        when(workspace.readInlineTemplate(CHALLENGE)).thenReturn(
                new InlineTemplateSnapshot(mainSha, testsSha, main, List.of(new WorkspaceFile(AnswerKey.PATH, key)), null));
    }
}
