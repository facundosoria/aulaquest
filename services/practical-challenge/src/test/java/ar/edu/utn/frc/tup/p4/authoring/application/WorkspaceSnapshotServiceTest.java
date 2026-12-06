package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.BaseRevisionUnavailableException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.InvalidSnapshotException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceSnapshotServiceTest {

    private static final String CHALLENGE_ID = "33333333-3333-3333-3333-333333333333";
    private static final String TEACHER_ID = "44444444-4444-4444-4444-444444444444";
    private static final String REVISION = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String SHA_A = "559aead08264d5795d3909718cdd05abd49572e84fe55590eef31a88a08fdffd";
    private static final String SHA_B = "df7e70e5021544f4834bbee64a9e3789febc4be81470df629cad6ddb03320a5c";
    private static final String MANIFEST_SHA = "b1366c90d360deb7dff9eaf591d464be57820e686cae0a156248cfeb93d3e1c9";
    private static final String EMPTY_MANIFEST_SHA =
            "4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945";
    private static final String UNICODE_CONTENT = "l\u00ednea\n\t\"cita\" \\ \uD83D\uDE00 \u0001";
    private static final String UNICODE_MANIFEST_SHA =
            "2b6aaca31946cd299e7c7da25a2c50c351e62c967f420407d55485925a8dd755";
    private static final String DRAFT_README_SHA =
            "0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df";
    private static final String DRAFT_MAIN_SHA =
            "f8b132af13b2e8abb8980c8ea6849991b91dfa190147ee5d1c9a3f3281318bb0";
    private static final String DRAFT_EMPTY_SHA =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final String DRAFT_MANIFEST_SHA =
            "e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d";
    private static final String DRAFT_MAIN_CONTENT = "class Main {\r\n  String label = \"\u00e1\";\r\n}\r\n";
    private static final String DRAFT_MANIFEST = "[{\"path\":\"README.md\",\"content\":\"Draft only\\n\","
            + "\"sha256\":\"" + DRAFT_README_SHA + "\"},"
            + "{\"path\":\"src/main/java/ar/edu/utn/Main.java\",\"content\":"
            + "\"class Main {\\r\\n  String label = \\\"\u00e1\\\";\\r\\n}\\r\\n\","
            + "\"sha256\":\"" + DRAFT_MAIN_SHA + "\"},"
            + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java\",\"content\":\"\","
            + "\"sha256\":\"" + DRAFT_EMPTY_SHA + "\"}]";

    private final ChallengeProvisioningService provisioning = mock(ChallengeProvisioningService.class);
    private final WorkspaceSnapshotService service =
            new WorkspaceSnapshotService(provisioning, new AuthoringProperties());

    @Test
    void hashesEachFileAndTheManifestInCanonicalPathOrder() {
        WorkspaceSnapshot snapshot = service.of(REVISION,
                List.of(new WorkspaceFile("b.txt", "B"), new WorkspaceFile("a.txt", "A")));

        String expectedManifest = "[{\"path\":\"a.txt\",\"content\":\"A\",\"sha256\":\"" + SHA_A
                + "\"},{\"path\":\"b.txt\",\"content\":\"B\",\"sha256\":\"" + SHA_B + "\"}]";
        assertThat(snapshot.baseRevision()).isEqualTo(REVISION);
        assertThat(snapshot.files()).extracting(SnapshotFile::path).containsExactly("a.txt", "b.txt");
        assertThat(snapshot.files()).extracting(SnapshotFile::sha256).containsExactly(SHA_A, SHA_B);
        assertThat(snapshot.manifestJson()).isEqualTo(expectedManifest);
        assertThat(snapshot.manifestBytes()).isEqualTo(expectedManifest.getBytes(StandardCharsets.UTF_8));
        assertThat(snapshot.sha256()).isEqualTo(MANIFEST_SHA);
    }

    @Test
    void hashesAnEmptyManifest() {
        WorkspaceSnapshot snapshot = service.of(REVISION, List.of());

        assertThat(snapshot.files()).isEmpty();
        assertThat(snapshot.manifestJson()).isEqualTo("[]");
        assertThat(snapshot.sha256()).isEqualTo(EMPTY_MANIFEST_SHA);
    }

    @Test
    void sortsPathsByUtf8ByteOrderNotUtf16() {
        WorkspaceSnapshot snapshot = service.of(REVISION, List.of(
                new WorkspaceFile("\uD800\uDC00.txt", "supplementary"),
                new WorkspaceFile("\uE000.txt", "bmp")));

        assertThat(snapshot.files()).extracting(SnapshotFile::path)
                .containsExactly("\uE000.txt", "\uD800\uDC00.txt");
    }

    @Test
    void hashesUnicodeAndControlContentWithTheAgreedBytes() {
        WorkspaceSnapshot snapshot = service.of(REVISION, List.of(
                new WorkspaceFile("unicode.txt", UNICODE_CONTENT),
                new WorkspaceFile("z.txt", "z")));

        assertThat(snapshot.sha256()).isEqualTo(UNICODE_MANIFEST_SHA);
        assertThat(snapshot.manifestJson()).contains("\uD83D\uDE00").contains("\\u0001");
    }

    @Test
    void agreesWithTheLlmCrossRepositoryFixture() {
        String content = "l\u00ednea\n\"x\"\\\u0001\uD83D\uDE00";
        WorkspaceSnapshot snapshot = service.of(REVISION, List.of(
                new WorkspaceFile("\uD83D\uDE00.txt", "ok"),
                new WorkspaceFile("\uE000.txt", content)));

        assertThat(snapshot.sha256())
                .isEqualTo("bba204f54adfb31666c55567131185beba1281c9eced042b49d4293e89ffc4f1");
    }

    @Test
    void rejectsDuplicateTemplatePaths() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("pom.xml", "a"), new WorkspaceFile("pom.xml", "b"));

        assertThatThrownBy(() -> service.of(REVISION, files))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("duplicate path");
    }

    @Test
    void rejectsGitMetadataAndUnsafeTemplatePaths() {
        assertThatThrownBy(() -> service.of(REVISION, List.of(new WorkspaceFile(".git/config", "[core]"))))
                .isInstanceOf(InvalidSnapshotException.class);
        assertThatThrownBy(() -> service.of(REVISION, List.of(new WorkspaceFile("../outside.txt", "x"))))
                .isInstanceOf(InvalidSnapshotException.class);
    }

    @Test
    void rejectsNullContent() {
        assertThatThrownBy(() -> service.of(REVISION, List.of(new WorkspaceFile("README.md", null))))
                .isInstanceOf(InvalidSnapshotException.class);
    }

    @Test
    void readsTheTemplateAtThePinnedRevision() {
        when(provisioning.professorTemplateFiles(CHALLENGE_ID, TEACHER_ID, REVISION))
                .thenReturn(new TemplateFilesRead(List.of(new WorkspaceFile("pom.xml", "<project/>")), null));
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .versionCommitSha(REVISION)
                .build();

        WorkspaceSnapshot snapshot = service.snapshotFor(challenge, TEACHER_ID);

        assertThat(snapshot.baseRevision()).isEqualTo(REVISION);
        assertThat(snapshot.files()).extracting(SnapshotFile::path).containsExactly("pom.xml");
        verify(provisioning).professorTemplateFiles(CHALLENGE_ID, TEACHER_ID, REVISION);
    }

    @Test
    void refusesAChallengeWithoutAPinnedRevisionBeforeReadingTheTemplate() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE_ID).build();

        assertThatThrownBy(() -> service.snapshotFor(challenge, TEACHER_ID))
                .isInstanceOf(BaseRevisionUnavailableException.class);
        verifyNoInteractions(provisioning);
    }

    @Test
    void refusesABlankRevisionBeforeReadingTheTemplate() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .versionCommitSha(" ")
                .build();

        assertThatThrownBy(() -> service.snapshotFor(challenge, TEACHER_ID))
                .isInstanceOf(BaseRevisionUnavailableException.class);
        verifyNoInteractions(provisioning);
    }

    @Test
    void buildsTheDraftSnapshotFromTheExactContractFixture() {
        WorkspaceSnapshot snapshot = service.draftSnapshot(REVISION, List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", DRAFT_MAIN_CONTENT),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java", ""),
                new WorkspaceFile("README.md", "Draft only\n")));

        assertThat(snapshot.baseRevision()).isEqualTo(REVISION);
        assertThat(snapshot.manifestJson()).isEqualTo(DRAFT_MANIFEST);
        assertThat(snapshot.sha256()).isEqualTo(DRAFT_MANIFEST_SHA);
        assertThat(snapshot.files()).extracting(SnapshotFile::path)
                .containsExactly("README.md", "src/main/java/ar/edu/utn/Main.java",
                        "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java");
        assertThat(snapshot.files()).extracting(SnapshotFile::sha256)
                .containsExactly(DRAFT_README_SHA, DRAFT_MAIN_SHA, DRAFT_EMPTY_SHA);
        assertThat(snapshot.files().get(1).content()).isEqualTo(DRAFT_MAIN_CONTENT);
        verifyNoInteractions(provisioning);
    }

    @Test
    void treatsAnEmptyDraftListAsACompleteEmptySnapshot() {
        WorkspaceSnapshot snapshot = service.draftSnapshot(REVISION, List.of());

        assertThat(snapshot.files()).isEmpty();
        assertThat(snapshot.manifestJson()).isEqualTo("[]");
        assertThat(snapshot.sha256()).isEqualTo(EMPTY_MANIFEST_SHA);
        verifyNoInteractions(provisioning);
    }

    @Test
    void acceptsEmptyContentAndPreservesCrlfAndUnicodeBytes() {
        WorkspaceSnapshot snapshot = service.draftSnapshot(REVISION, List.of(
                new WorkspaceFile("crlf.txt", "uno\r\ndos\r\n"),
                new WorkspaceFile("empty.txt", ""),
                new WorkspaceFile("unicode-\u00e1.txt", "\uD83D\uDE00\n")));

        assertThat(snapshot.files()).extracting(SnapshotFile::content)
                .containsExactly("uno\r\ndos\r\n", "", "\uD83D\uDE00\n");
        assertThat(snapshot.files()).extracting(SnapshotFile::sha256)
                .containsExactly(AuthoringWireJson.sha256("uno\r\ndos\r\n"),
                        DRAFT_EMPTY_SHA, AuthoringWireJson.sha256("\uD83D\uDE00\n"));
        assertThat(snapshot.manifestJson()).contains("\\r\\n").contains("\uD83D\uDE00");
        verifyNoInteractions(provisioning);
    }

    @Test
    void rejectsDraftOverTheFileCountLimit() {
        List<WorkspaceFile> files = IntStream.range(0, 101)
                .mapToObj(index -> new WorkspaceFile("file-" + index + ".txt", "x")).toList();

        assertThatThrownBy(() -> service.draftSnapshot(REVISION, files))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("100");
    }

    @Test
    void rejectsDraftOverTheAggregateContentLimit() {
        String chunk = "x".repeat(60_000);
        List<WorkspaceFile> files = IntStream.range(0, 5)
                .mapToObj(index -> new WorkspaceFile("file-" + index + ".txt", chunk)).toList();

        assertThatThrownBy(() -> service.draftSnapshot(REVISION, files))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("262144");
    }

    @Test
    void acceptsADraftFileAboveTheModelOutputLimitUpToTheDraftLimit() {
        // A real template ships a frontend lockfile well above max-file-bytes;
        // the draft mirrors the editor, so it must pass under the defaults.
        WorkspaceSnapshot snapshot = service.draftSnapshot(REVISION,
                List.of(new WorkspaceFile("frontend/package-lock.json", "x".repeat(192_814))));

        assertThat(snapshot.files()).hasSize(1);
        assertThat(snapshot.files().get(0).path()).isEqualTo("frontend/package-lock.json");
    }

    @Test
    void rejectsDraftFileOverTheConfiguredDraftLimit() {
        AuthoringProperties properties = new AuthoringProperties();
        properties.setMaxDraftFileBytes(1_024);
        WorkspaceSnapshotService limited = new WorkspaceSnapshotService(provisioning, properties);

        assertThatThrownBy(() -> limited.draftSnapshot(REVISION,
                List.of(new WorkspaceFile("big.txt", "x".repeat(1_025)))))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("1024");
    }

    @Test
    void rejectsDraftOverTheDefaultPerFileLimit() {
        assertThatThrownBy(() -> service.draftSnapshot(REVISION,
                List.of(new WorkspaceFile("big.txt", "x".repeat(262_145)))))
                .isInstanceOf(InvalidSnapshotException.class);
    }

    @Test
    void rejectsDraftPathLongerThanTheBound() {
        assertThatThrownBy(() -> service.draftSnapshot(REVISION,
                List.of(new WorkspaceFile("a".repeat(1_001), "x"))))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("1000");
    }

    @Test
    void rejectsCaseInsensitiveDuplicateDraftPaths() {
        assertThatThrownBy(() -> service.draftSnapshot(REVISION, List.of(
                new WorkspaceFile("A.txt", "a"), new WorkspaceFile("a.txt", "b"))))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("duplicate");
    }

    @Test
    void rejectsFileDirectoryCollisions() {
        assertThatThrownBy(() -> service.draftSnapshot(REVISION, List.of(
                new WorkspaceFile("dir", "file"), new WorkspaceFile("dir/file.txt", "nested"))))
                .isInstanceOf(InvalidSnapshotException.class)
                .hasMessageContaining("file-directory");
    }

    @Test
    void rejectsUnsafeDraftPaths() {
        for (String path : List.of("../outside.txt", "/absolute.txt", "C:\\absolute.txt",
                ".git/config", "dir\\file.txt", "trailing/", "double//slash.txt")) {
            assertThatThrownBy(() -> service.draftSnapshot(REVISION,
                    List.of(new WorkspaceFile(path, "x"))))
                    .as(path)
                    .isInstanceOf(InvalidSnapshotException.class);
        }
    }

    @Test
    void rejectsNullDraftFilesOrContent() {
        assertThatThrownBy(() -> service.draftSnapshot(REVISION,
                Arrays.asList(new WorkspaceFile("ok.txt", "x"), null)))
                .isInstanceOf(InvalidSnapshotException.class);
        assertThatThrownBy(() -> service.draftSnapshot(REVISION,
                List.of(new WorkspaceFile("ok.txt", null))))
                .isInstanceOf(InvalidSnapshotException.class);
    }
}
