package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryInfo;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryEntryType;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryEntryRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryRuleRepository;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryRule;
import ar.edu.utn.frc.tup.p4.entities.RepositoryRuleType;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pinning a repository: which commit, which part of the tree, and what each GitHub failure means. */
class RepositorySnapshotServiceTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String URL = "https://github.com/utn/tp-final";

    private static final String TOKEN = "github_pat_" + "a".repeat(40);

    private GitHubRepositoryClient github;

    private CourseContentRepository contents;

    private CourseContentRepositoryEntryRepository entries;

    private CourseContentRepositoryRuleRepository rules;

    private ObjectStorageService storage;

    private RepositoryRefreshGate gate;

    private PrivateRepositoryCache privateCache;

    private RepositorySnapshotService service;

    @BeforeEach
    void setUp() {
        github = mock(GitHubRepositoryClient.class);
        contents = mock(CourseContentRepository.class);
        entries = mock(CourseContentRepositoryEntryRepository.class);
        rules = mock(CourseContentRepositoryRuleRepository.class);
        storage = mock(ObjectStorageService.class);
        gate = mock(RepositoryRefreshGate.class);
        privateCache = mock(PrivateRepositoryCache.class);
        when(contents.save(any(CourseContent.class))).thenAnswer(call -> call.getArgument(0));
        service = withLimit(5000);
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("UTN", "TP-Final", "main", "Trabajo final"));
        when(github.commitSha(anyString(), anyString(), anyString(), isNull())).thenReturn(SHA);
    }

    @Test
    void pinsTheDefaultBranchWithTheNamesAsGitHubSpellsThem() {
        tree(false, file("README.md"));

        RepositorySnapshot snapshot = service.resolve(URL);

        assertThat(snapshot.version()).isEqualTo(
                new RepositoryVersion("UTN", "TP-Final", "main", SHA, "Trabajo final", false));
        verify(github).commitSha("UTN", "TP-Final", "main", null);
        verify(github).tree("UTN", "TP-Final", SHA, null);
    }

    @Test
    void pinsTheRefTheTeacherChose() {
        tree(false);

        RepositorySnapshot snapshot = service.resolve(URL + "/tree/feature/login");

        assertThat(snapshot.version().ref()).isEqualTo("feature/login");
        verify(github).commitSha("UTN", "TP-Final", "feature/login", null);
    }

    @Test
    void keepsTheTreeInPathOrder() {
        tree(false, file("src/Main.java"), dir("src"), file("README.md"));

        assertThat(service.resolve(URL).entries()).extracting(GitHubTree.Entry::path)
                .containsExactly("README.md", "src", "src/Main.java");
    }

    @Test
    void aTreeOverTheLimitIsCutWithItsFoldersFirstAndMarkedTruncated() {
        service = withLimit(2);
        tree(false, file("src/Main.java"), dir("src"), file("z.txt"));

        RepositorySnapshot snapshot = service.resolve(URL);

        assertThat(snapshot.entries()).extracting(GitHubTree.Entry::path).containsExactly("src", "src/Main.java");
        assertThat(snapshot.version().treeTruncated()).isTrue();
    }

    @Test
    void aPathLongerThanItsColumnIsDroppedAndTheTreeMarkedTruncated() {
        tree(false, file("ok.txt"), file("a/".repeat(300) + "x.txt"));

        RepositorySnapshot snapshot = service.resolve(URL);

        assertThat(snapshot.entries()).extracting(GitHubTree.Entry::path).containsExactly("ok.txt");
        assertThat(snapshot.version().treeTruncated()).isTrue();
    }

    @Test
    void aTreeGitHubTruncatedStaysTruncated() {
        tree(true, file("README.md"));

        assertThat(service.resolve(URL).version().treeTruncated()).isTrue();
    }

    @Test
    void aLongDescriptionIsCutToItsColumn() {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", "d".repeat(500)));
        tree(false);

        assertThat(service.resolve(URL).version().description()).hasSize(350);
    }

    @Test
    void anInvalidUrlNeverReachesGitHub() {
        assertThatThrownBy(() -> service.resolve("https://gitlab.com/utn/tp"))
                .isInstanceOf(CourseException.class);

        verify(github, never()).repository(anyString(), anyString(), isNull());
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_FOUND, UNPROCESSABLE_ENTITY, COURSE_REPOSITORY_NOT_FOUND",
            "REF_NOT_FOUND, UNPROCESSABLE_ENTITY, COURSE_REPOSITORY_REF_NOT_FOUND",
            "UNAVAILABLE, SERVICE_UNAVAILABLE, COURSE_GITHUB_UNAVAILABLE",
            "TOKEN_REJECTED, UNPROCESSABLE_ENTITY, COURSE_REPOSITORY_TOKEN_REJECTED",
            "TOO_LARGE, UNPROCESSABLE_ENTITY, COURSE_REPOSITORY_TOO_LARGE"})
    void eachGitHubFailureHasItsCode(Reason reason, HttpStatus status, CourseErrorCodeDto code) {
        when(github.repository(anyString(), anyString(), isNull())).thenThrow(new GitHubRepositoryException(reason));

        assertThatThrownBy(() -> service.resolve(URL)).isInstanceOfSatisfying(CourseException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(status);
            assertThat(e.getCode()).isEqualTo(code);
            assertThat(e.getParams()).isEmpty();
        });
    }

    @Test
    void aPrivateRepositoryIsReadWithTheTokenAndItsFilesAreStored() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.repository("utn", "tp-final", token))
                .thenReturn(new GitHubRepositoryInfo("UTN", "TP-Final", "main", null, true));
        when(github.commitSha("UTN", "TP-Final", "main", token)).thenReturn(SHA);
        when(github.tree("UTN", "TP-Final", SHA, token))
                .thenReturn(new GitHubTree(List.of(file("README.md")), false));

        RepositorySnapshot snapshot = service.resolve(URL, token);

        assertThat(snapshot.version().isPrivate()).isTrue();
        verify(privateCache).fill(snapshot, token);
    }

    @Test
    void aPublicRepositoryPublishedWithATokenStaysPublic() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.repository("utn", "tp-final", token))
                .thenReturn(new GitHubRepositoryInfo("UTN", "TP-Final", "main", null));
        when(github.commitSha("UTN", "TP-Final", "main", token)).thenReturn(SHA);
        when(github.tree("UTN", "TP-Final", SHA, token)).thenReturn(new GitHubTree(List.of(), false));

        assertThat(service.resolve(URL, token).version().isPrivate()).isFalse();
        verify(privateCache, never()).fill(any(), any());
    }

    @Test
    void aPrivateRepositoryTooLargeToStoreIsRejected() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.repository("utn", "tp-final", token))
                .thenReturn(new GitHubRepositoryInfo("UTN", "TP-Final", "main", null, true));
        when(github.commitSha("UTN", "TP-Final", "main", token)).thenReturn(SHA);
        when(github.tree("UTN", "TP-Final", SHA, token)).thenReturn(new GitHubTree(List.of(), false));
        doThrow(new GitHubRepositoryException(Reason.TOO_LARGE)).when(privateCache).fill(any(), any());

        assertThatThrownBy(() -> service.resolve(URL, token)).isInstanceOfSatisfying(CourseException.class,
                e -> assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_TOO_LARGE));
    }

    @Test
    void aSpentQuotaSaysWhenToRetry() {
        when(github.repository(anyString(), anyString(), isNull()))
                .thenThrow(new GitHubRepositoryException(Reason.RATE_LIMITED, 90L, null));

        assertThatThrownBy(() -> service.resolve(URL)).isInstanceOfSatisfying(CourseException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_GITHUB_RATE_LIMITED);
            assertThat(e.getParams()).containsEntry("retry_after_seconds", 90L);
        });
    }

    @Test
    void savesTheContentAndOneRowPerEntryWithItsFolder() {
        CourseContent content = repositoryContent();

        service.save(content, List.of(dir("src"), file("src/Main.java"), file("README.md")));

        List<CourseContentRepositoryEntry> rows = savedRows();
        assertThat(rows).extracting(CourseContentRepositoryEntry::getPath)
                .containsExactly("src", "src/Main.java", "README.md");
        assertThat(rows).extracting(CourseContentRepositoryEntry::getParentPath).containsExactly("", "src", "");
        assertThat(rows).extracting(CourseContentRepositoryEntry::getEntryType).containsExactly(
                RepositoryEntryType.DIRECTORY, RepositoryEntryType.FILE, RepositoryEntryType.FILE);
        assertThat(rows).allSatisfy(row -> assertThat(row.getCourseContent()).isSameAs(content));
        verify(contents).save(content);
    }

    @Test
    void aCopyKeepsTheSourceTreeWithoutCallingGitHub() {
        UUID sourceId = UUID.randomUUID();
        CourseContent source = repositoryContent();
        when(entries.findByCourseContentIdOrderByPathAsc(sourceId)).thenReturn(List.of(
                new CourseContentRepositoryEntry(source, "docs", RepositoryEntryType.DIRECTORY, null),
                new CourseContentRepositoryEntry(source, "docs/guia.md", RepositoryEntryType.FILE, 42L)));
        CourseContent copy = repositoryContent();

        service.copy(copy, sourceId);

        List<CourseContentRepositoryEntry> rows = savedRows();
        assertThat(rows).extracting(CourseContentRepositoryEntry::getPath).containsExactly("docs", "docs/guia.md");
        assertThat(rows).extracting(CourseContentRepositoryEntry::getSizeBytes).containsExactly(null, 42L);
        assertThat(rows).allSatisfy(row -> assertThat(row.getCourseContent()).isSameAs(copy));
        verify(github, never()).tree(anyString(), anyString(), anyString(), isNull());
    }

    @Test
    void aCopyKeepsTheSelectionOfTheSource() {
        UUID sourceId = UUID.randomUUID();
        when(rules.findByCourseContentId(sourceId)).thenReturn(List.of(
                new CourseContentRepositoryRule(repositoryContent(), RepositoryRuleType.EXCLUDE, "soluciones")));
        CourseContent copy = repositoryContent();

        service.copy(copy, sourceId);

        List<CourseContentRepositoryRule> saved = savedRules();
        assertThat(saved).extracting(CourseContentRepositoryRule::getPath).containsExactly("soluciones");
        assertThat(saved).allSatisfy(rule -> assertThat(rule.getCourseContent()).isSameAs(copy));
    }

    @Test
    void keepsOnlyTheSelectedFilesAndTheFoldersThatHoldThem() {
        tree(false, dir("docs"), file("docs/guia.md"), dir("src"), file("src/Main.java"), dir("src/tests"),
                file("src/tests/MainTest.java"), file("README.md"));

        RepositorySnapshot snapshot = service.resolve(URL, null,
                new RepositorySelection(List.of("src"), List.of("src/tests")));

        assertThat(snapshot.entries()).extracting(GitHubTree.Entry::path).containsExactly("src", "src/Main.java");
        assertThat(snapshot.version().treeTruncated()).isFalse();
    }

    @Test
    void aSelectionThatLeavesNoFileIsRejected() {
        tree(false, dir("src"), file("src/Main.java"));

        assertThatThrownBy(() -> service.resolve(URL, null, new RepositorySelection(List.of("docs"), List.of())))
                .isInstanceOfSatisfying(CourseException.class, e ->
                        assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_SELECTION_EMPTY));
    }

    @Test
    void savingAContentKeepsItsSelection() {
        CourseContent content = repositoryContent();

        service.save(content, List.of(file("README.md")),
                new RepositorySelection(List.of("README.md"), List.of("docs")));

        assertThat(savedRules()).extracting(CourseContentRepositoryRule::getRuleType, CourseContentRepositoryRule::getPath)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(RepositoryRuleType.INCLUDE, "README.md"),
                        org.assertj.core.groups.Tuple.tuple(RepositoryRuleType.EXCLUDE, "docs"));
    }

    @Test
    void theWholeRepositorySavesNoRule() {
        service.save(repositoryContent(), List.of(file("README.md")));

        verify(rules, never()).saveAll(any());
    }

    @Test
    void aPreviewOfAPrivateRepositoryStoresNothing() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.repository("utn", "tp-final", token))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null, true));
        when(github.commitSha("utn", "tp-final", "main", token)).thenReturn(SHA);
        when(github.tree("utn", "tp-final", SHA, token))
                .thenReturn(new GitHubTree(List.of(dir("src"), file("src/Main.java")), false));

        RepositorySnapshot preview = service.preview(URL, token);

        assertThat(preview.entries()).hasSize(2);
        assertThat(preview.version().isPrivate()).isTrue();
        verify(privateCache, never()).fill(any(), any());
        verify(gate, never()).claim(any());
    }

    @Test
    void aRefreshAppliesTheSavedSelectionToTheNewCommit() {
        UUID contentId = UUID.randomUUID();
        when(rules.findByCourseContentId(contentId)).thenReturn(List.of(
                new CourseContentRepositoryRule(repositoryContent(), RepositoryRuleType.EXCLUDE, "soluciones")));
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        tree(false, file("README.md"), dir("soluciones"), file("soluciones/tp1.java"));

        RepositorySnapshot latest = service.resolveLatest(contentId,
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false));

        assertThat(latest.entries()).extracting(GitHubTree.Entry::path).containsExactly("README.md");
    }

    @Test
    void aNewSelectionStaysAtThePinnedCommit() {
        when(github.tree("utn", "tp-final", SHA, null)).thenReturn(new GitHubTree(List.of(
                file("README.md"), dir("soluciones"), file("soluciones/tp1.java")), false));
        UUID contentId = UUID.randomUUID();

        RepositorySnapshot snapshot = service.resolveSelection(contentId,
                new RepositoryVersion("utn", "tp-final", "main", SHA, "TP", true),
                null, new RepositorySelection(List.of(), List.of("soluciones")));

        assertThat(snapshot.entries()).extracting(GitHubTree.Entry::path).containsExactly("README.md");
        assertThat(snapshot.version().commitSha()).isEqualTo(SHA);
        assertThat(snapshot.version().description()).isEqualTo("TP");
        assertThat(snapshot.version().treeTruncated()).isFalse();
        verify(gate).claim(contentId);
        verify(github, never()).commitSha(anyString(), anyString(), anyString(), any());
    }

    @Test
    void aNewSelectionOfAPrivateRepositoryStoresItsFilesAgain() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.tree("utn", "tp-final", SHA, token)).thenReturn(new GitHubTree(List.of(
                dir("src"), file("src/Main.java")), false));

        RepositorySnapshot snapshot = service.resolveSelection(UUID.randomUUID(),
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false, true),
                token, new RepositorySelection(List.of("src"), List.of()));

        assertThat(snapshot.version().isPrivate()).isTrue();
        verify(privateCache).fill(snapshot, token);
    }

    @Test
    void reselectingReplacesTheRulesAndTheTree() {
        CourseContent content = repositoryContent();
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        RepositorySnapshot snapshot = new RepositorySnapshot(content.getRepository(), List.of(file("README.md")));
        RepositorySelection selection = new RepositorySelection(List.of("README.md"), List.of());

        service.reselect(content, snapshot, selection, UUID.randomUUID());

        var order = org.mockito.Mockito.inOrder(entries, rules);
        order.verify(entries).deleteTree(content.getId());
        order.verify(rules).deleteRules(content.getId());
        order.verify(rules).saveAll(any());
        order.verify(entries).saveAll(any());
    }

    @Test
    void resolvingTheLatestVersionFollowsTheSavedRefWithoutParsingAUrl() {
        when(github.repository("UTN", "TP-Final", null))
                .thenReturn(new GitHubRepositoryInfo("UTN", "TP-Final", "main", null));
        tree(false);

        UUID contentId = UUID.randomUUID();
        service.resolveLatest(contentId, new RepositoryVersion("UTN", "TP-Final", "rama+rara", SHA, null, false));

        verify(gate).claim(contentId);
        verify(github).commitSha("UTN", "TP-Final", "rama+rara", null);
    }

    @Test
    void refreshingAPrivateRepositoryStoresItsFilesAgainWithTheToken() {
        GitHubToken token = new GitHubToken(TOKEN);
        when(github.repository("utn", "tp-final", token))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null, true));
        when(github.commitSha("utn", "tp-final", "main", token)).thenReturn(SHA);
        when(github.tree("utn", "tp-final", SHA, token)).thenReturn(new GitHubTree(List.of(), false));
        UUID contentId = UUID.randomUUID();

        RepositorySnapshot latest = service.resolveLatest(contentId,
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false, true), token);

        verify(gate).claim(contentId);
        verify(privateCache).fill(latest, token);
    }

    @Test
    void aRefreshInsideTheCooldownNeverReachesGitHub() {
        UUID contentId = UUID.randomUUID();
        doThrow(RepositoryErrors.refreshTooSoon(30)).when(gate).claim(contentId);

        assertThatThrownBy(() -> service.resolveLatest(contentId,
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false)))
                .isInstanceOf(CourseException.class);

        verify(github, never()).repository(anyString(), anyString(), isNull());
    }

    @Test
    void repinningReplacesTheTreeAfterDeletingTheOldOne() {
        CourseContent content = repositoryContent();
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        String newSha = "fedcba9876543210fedcba9876543210fedcba98";
        RepositorySnapshot latest = new RepositorySnapshot(
                new RepositoryVersion("utn", "tp-final", "main", newSha, null, false), List.of(file("NEW.md")));

        CourseContent saved = service.repin(content, latest, UUID.randomUUID());

        assertThat(saved.getRepository().commitSha()).isEqualTo(newSha);
        assertThat(saved.getExternalUrl()).endsWith("/tree/" + newSha);
        var order = org.mockito.Mockito.inOrder(entries, contents);
        order.verify(entries).deleteTree(content.getId());
        order.verify(contents).save(content);
        order.verify(entries).saveAll(any());
        assertThat(savedRows()).extracting(CourseContentRepositoryEntry::getPath).containsExactly("NEW.md");
    }

    @Test
    void theCacheOfACommitIsRemovedOnlyWhenNoOtherContentUsesIt() {
        RepositoryVersion version = new RepositoryVersion("utn", "tp-final", "main", SHA, null, false);
        UUID contentId = UUID.randomUUID();
        when(contents.countOtherUsesOfCommit(contentId, "utn", "tp-final", SHA)).thenReturn(1L, 0L);

        service.releaseCache(version, contentId);
        verify(storage, never()).deletePrefix(anyString());

        service.releaseCache(version, contentId);
        verify(storage).deletePrefix("repositories/utn/tp-final/" + SHA + "/");
    }

    @Test
    void aStorageFailureWhileReleasingTheCacheIsOnlyLogged() {
        when(contents.countOtherUsesOfCommit(any(), anyString(), anyString(), anyString())).thenReturn(0L);
        org.mockito.Mockito.doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .when(storage).deletePrefix(anyString());

        service.releaseCache(new RepositoryVersion("utn", "tp-final", "main", SHA, null, false), UUID.randomUUID());

        verify(storage).deletePrefix(anyString());
    }

    private RepositorySnapshotService withLimit(int maxEntries) {
        return new RepositorySnapshotService(github, contents, new RepositoryTrees(entries, rules), storage,
                new GitHubRepositoryProperties("https://api.github.test", null, null, null, maxEntries, null, null),
                gate, privateCache);
    }

    private void tree(boolean truncated, GitHubTree.Entry... items) {
        when(github.tree(anyString(), anyString(), anyString(), isNull()))
                .thenReturn(new GitHubTree(List.of(items), truncated));
    }

    @SuppressWarnings("unchecked")
    private List<CourseContentRepositoryRule> savedRules() {
        ArgumentCaptor<List<CourseContentRepositoryRule>> saved = ArgumentCaptor.forClass(List.class);
        verify(rules).saveAll(saved.capture());
        return saved.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<CourseContentRepositoryEntry> savedRows() {
        ArgumentCaptor<List<CourseContentRepositoryEntry>> rows = ArgumentCaptor.forClass(List.class);
        verify(entries).saveAll(rows.capture());
        return rows.getValue();
    }

    private static CourseContent repositoryContent() {
        CourseCohort cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        return CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp-final", "main", SHA, null, false), UUID.randomUUID());
    }

    private static GitHubTree.Entry file(String path) {
        return new GitHubTree.Entry(path, false, 1L);
    }

    private static GitHubTree.Entry dir(String path) {
        return new GitHubTree.Entry(path, true, null);
    }
}
