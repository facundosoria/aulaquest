package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubRawClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryEntryType;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryEntryRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Browsing the saved tree and reading files: what is shown, from where, and what is cached. */
class RepositoryFilesTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String CACHE = "repositories/utn/tp/" + SHA + "/";

    private static final long LIMIT = 100;

    private CourseContentRepositoryEntryRepository entries;

    private GitHubRawClient raw;

    private ObjectStorageService storage;

    private RepositoryFiles files;

    private CourseContent content;

    @BeforeEach
    void setUp() {
        entries = mock(CourseContentRepositoryEntryRepository.class);
        raw = mock(GitHubRawClient.class);
        storage = mock(ObjectStorageService.class);
        files = new RepositoryFiles(entries, raw, storage,
                new GitHubRepositoryProperties("https://api.github.test", null, null, null, null, LIMIT, null));
        CourseCohort cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        content = CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", SHA, null, false), UUID.randomUUID());
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        when(storage.read(anyString())).thenReturn(Optional.empty());
    }

    // ---------------------------------------------------------------- folders

    @Test
    void theRootListsFoldersFirstAndNamesItsReadme() {
        children("", file("README.md"), dir("src"), file("build.gradle"), dir("docs"));

        RepositoryFolder folder = files.folder(content, null);

        assertThat(folder.path()).isEmpty();
        assertThat(folder.readmePath()).isEqualTo("README.md");
        assertThat(folder.version()).isEqualTo(content.getRepository());
        assertThat(folder.entries()).extracting(CourseContentRepositoryEntry::getPath)
                .containsExactly("docs", "src", "build.gradle", "README.md");
    }

    @Test
    void aSubfolderIsListedWithoutItsOuterSlashes() {
        folderExists("src/main");
        children("src/main", file("src/main/App.java"));

        RepositoryFolder folder = files.folder(content, " /src/main/ ");

        assertThat(folder.path()).isEqualTo("src/main");
        assertThat(folder.readmePath()).isNull();
        assertThat(folder.entries()).extracting(CourseContentRepositoryEntry::getPath)
                .containsExactly("src/main/App.java");
    }

    @Test
    void aFolderTheTreeDoesNotHaveIsNotFound() {
        assertPathNotFound(() -> files.folder(content, "../etc"));
    }

    @Test
    void aFileIsNotAFolder() {
        when(entries.findByCourseContentIdAndPath(content.getId(), "README.md"))
                .thenReturn(Optional.of(file("README.md")));

        assertPathNotFound(() -> files.folder(content, "README.md"));
    }

    @Test
    void aPathLongerThanAnySavedOneIsNotFound() {
        assertPathNotFound(() -> files.folder(content, "a".repeat(513)));
    }

    // ---------------------------------------------------------------- files

    @Test
    void aFileIsReadFromGitHubOnceAndCachedUnderItsCommit() {
        saved(file("src/Main.java", 12L));
        when(raw.file("utn", "tp", SHA, "src/Main.java")).thenReturn(bytes("class Main {}"));

        RepositoryFileView view = files.file(content, "src/Main.java");

        assertThat(view.previewable()).isTrue();
        assertThat(view.content()).isEqualTo("class Main {}");
        assertThat(view.reason()).isNull();
        assertThat(view.size()).isEqualTo(13L);
        assertThat(view.htmlUrl()).isEqualTo("https://github.com/utn/tp/blob/" + SHA + "/src/Main.java");
        verify(storage).put(CACHE + "src/Main.java", bytes("class Main {}"), "application/octet-stream");
    }

    @Test
    void aCachedFileNeverReachesGitHub() {
        saved(file("README.md", 5L));
        when(storage.read(CACHE + "README.md")).thenReturn(Optional.of(bytes("# Hola")));

        assertThat(files.file(content, "README.md").content()).isEqualTo("# Hola");

        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
        verify(storage, never()).put(anyString(), any(), anyString());
    }

    @Test
    void aFileOverTheLimitIsNeverDownloaded() {
        saved(file("data.csv", LIMIT + 1));

        RepositoryFileView view = files.file(content, "data.csv");

        assertThat(view.previewable()).isFalse();
        assertThat(view.reason()).isEqualTo(RepositoryFileView.Reason.TOO_LARGE);
        assertThat(view.content()).isNull();
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aFileLargerThanTheTreeSaidIsNotShownNorCached() {
        saved(file("grande.txt", 10L));
        when(raw.file("utn", "tp", SHA, "grande.txt")).thenReturn(new byte[(int) LIMIT + 1]);

        assertThat(files.file(content, "grande.txt").reason()).isEqualTo(RepositoryFileView.Reason.TOO_LARGE);
        verify(storage, never()).put(anyString(), any(), anyString());
    }

    @Test
    void aFileWithANulByteIsBinary() {
        saved(file("logo.png", 4L));
        when(raw.file("utn", "tp", SHA, "logo.png")).thenReturn(new byte[] {(byte) 0x89, 'P', 0, 'G'});

        RepositoryFileView view = files.file(content, "logo.png");

        assertThat(view.previewable()).isFalse();
        assertThat(view.reason()).isEqualTo(RepositoryFileView.Reason.BINARY);
    }

    @Test
    void aFileThatIsNotUtf8IsBinary() {
        saved(file("latin1.txt", 3L));
        when(raw.file("utn", "tp", SHA, "latin1.txt")).thenReturn(new byte[] {'a', (byte) 0xE9, 'b'});

        assertThat(files.file(content, "latin1.txt").reason()).isEqualTo(RepositoryFileView.Reason.BINARY);
    }

    @Test
    void theAddressOnGitHubEncodesTheName() {
        saved(file("docs/guía de uso.md", 2L));
        when(raw.file("utn", "tp", SHA, "docs/guía de uso.md")).thenReturn(bytes("ok"));

        assertThat(files.file(content, "docs/guía de uso.md").htmlUrl())
                .endsWith("/blob/" + SHA + "/docs/gu%C3%ADa%20de%20uso.md");
    }

    @Test
    void withTheStorageDownGitHubIsReadDirectlyAndNothingIsCached() {
        saved(file("README.md", 2L));
        when(storage.read(anyString())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        when(raw.file("utn", "tp", SHA, "README.md")).thenReturn(bytes("ok"));

        assertThat(files.file(content, "README.md").content()).isEqualTo("ok");
        verify(storage, never()).put(anyString(), any(), anyString());
    }

    @Test
    void aPrivateRepositoryIsReadOnlyFromTheStorage() {
        makePrivate();
        saved(file("README.md", 6L));
        when(storage.read(CACHE + "README.md")).thenReturn(Optional.of(bytes("# Hola")));

        assertThat(files.file(content, "README.md").content()).isEqualTo("# Hola");
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aPrivateFileMissingFromTheStorageIsNeverAskedToGitHub() {
        makePrivate();
        saved(file("README.md", 6L));

        assertThatThrownBy(() -> files.file(content, "README.md"))
                .isInstanceOfSatisfying(CourseException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_PRIVATE_FILE_UNAVAILABLE);
                });
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void withTheStorageDownAPrivateFileIsUnavailable() {
        makePrivate();
        saved(file("README.md", 6L));
        when(storage.read(anyString())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> files.file(content, "README.md")).isInstanceOf(ResponseStatusException.class)
                .isNotInstanceOf(CourseException.class);
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aFailedCacheWriteStillShowsTheFile() {
        saved(file("README.md", 2L));
        when(raw.file("utn", "tp", SHA, "README.md")).thenReturn(bytes("ok"));
        org.mockito.Mockito.doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .when(storage).put(anyString(), any(), anyString());

        assertThat(files.file(content, "README.md").content()).isEqualTo("ok");
    }

    @Test
    void aFileGitHubNoLongerHasIsGone() {
        saved(file("README.md", 2L));
        when(raw.file(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new GitHubRepositoryException(Reason.NOT_FOUND));

        assertThatThrownBy(() -> files.file(content, "README.md")).isInstanceOfSatisfying(CourseException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_SOURCE_GONE);
        });
    }

    @Test
    void aSpentQuotaWhileReadingAFileSaysWhenToRetry() {
        saved(file("README.md", 2L));
        when(raw.file(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new GitHubRepositoryException(Reason.RATE_LIMITED, 30L, null));

        assertThatThrownBy(() -> files.file(content, "README.md")).isInstanceOfSatisfying(CourseException.class,
                e -> assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_GITHUB_RATE_LIMITED));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/", "no-existe.txt", "src"})
    void onlyAFileOfTheTreeCanBeRead(String path) {
        when(entries.findByCourseContentIdAndPath(content.getId(), "src")).thenReturn(Optional.of(dir("src")));

        assertPathNotFound(() -> files.file(content, path));
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    private void makePrivate() {
        ReflectionTestUtils.setField(content, "repository",
                new RepositoryVersion("utn", "tp", "main", SHA, null, false, true));
    }

    private void children(String parent, CourseContentRepositoryEntry... items) {
        when(entries.findByCourseContentIdAndParentPathOrderByPathAsc(content.getId(), parent))
                .thenReturn(List.of(items));
    }

    private void folderExists(String path) {
        when(entries.findByCourseContentIdAndPath(content.getId(), path)).thenReturn(Optional.of(dir(path)));
    }

    private void saved(CourseContentRepositoryEntry entry) {
        when(entries.findByCourseContentIdAndPath(content.getId(), entry.getPath())).thenReturn(Optional.of(entry));
    }

    private CourseContentRepositoryEntry file(String path) {
        return file(path, 1L);
    }

    private CourseContentRepositoryEntry file(String path, long size) {
        return new CourseContentRepositoryEntry(content, path, RepositoryEntryType.FILE, size);
    }

    private CourseContentRepositoryEntry dir(String path) {
        return new CourseContentRepositoryEntry(content, path, RepositoryEntryType.DIRECTORY, null);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertPathNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CourseException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(e.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_REPOSITORY_PATH_NOT_FOUND);
        });
    }
}
