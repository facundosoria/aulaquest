package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The reviewer archive is a ZIP of the safe frozen files, with the hash the desktop verifies. */
class ReviewArchiveServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";

    private AttemptSubmissionQueryService submissions;
    private AttemptJpaRepository attempts;
    private WorkspaceService workspace;
    private ReviewArchiveJpaRepository archives;
    private ReviewArchiveService service;

    @BeforeEach
    void setUp() {
        submissions = mock(AttemptSubmissionQueryService.class);
        attempts = mock(AttemptJpaRepository.class);
        workspace = mock(WorkspaceService.class);
        archives = mock(ReviewArchiveJpaRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workspace);
        when(attempts.findByIdWithEvaluationContext(ATTEMPT))
                .thenReturn(java.util.Optional.of(AttemptEntity.builder().id(ATTEMPT).build()));
        service = new ReviewArchiveService(submissions, attempts, provider, archives);
    }

    @Test
    void packsTheFrozenFilesAndPublishesTheirHashAndSize() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"),
                new WorkspaceFile("README.md", "# Project")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        assertThat(archive.sha256()).hasSize(64);
        assertThat(archive.byteLength()).isEqualTo(archive.bytes().length);
        assertThat(entriesOf(archive.bytes()))
                .containsEntry("src/Main.java", "class Main {}")
                .containsEntry("README.md", "# Project");
    }

    @Test
    void authorizesTheReviewWithoutThePublicRequestOrganization() {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/Main.java", "class Main {}")));

        service.build(ATTEMPT, TEACHER);

        verify(submissions).metadataForReview(ATTEMPT, TEACHER);
        verify(submissions, org.mockito.Mockito.never())
                .metadata(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void keepsTheBuildWrapperAndDropsSecretsAndRepositoryMetadata() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"),
                new WorkspaceFile("src/test/java/MainTest.java", "class MainTest {}"),
                new WorkspaceFile(".mvn/wrapper/maven-wrapper.properties", "distributionUrl=..."),
                new WorkspaceFile(".env", "TOKEN=secret"),
                new WorkspaceFile("config/app.key", "secret"),
                new WorkspaceFile(".github/workflows/ci.yml", "on: push")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        assertThat(entriesOf(archive.bytes())).containsOnlyKeys(
                "src/Main.java", "src/test/java/MainTest.java", ".mvn/wrapper/maven-wrapper.properties");
    }

    @Test
    void letsTheBuildDotfilesTravelAndKeepsTheCredentialLinesOutOfTheNpmrc() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"),
                new WorkspaceFile(".nvmrc", "24"),
                new WorkspaceFile(".dockerignore", "node_modules"),
                new WorkspaceFile(".npmrc", String.join("\n",
                        "registry=https://registry.npmjs.org/",
                        "//npm.pkg.github.com/:_authToken=ghp_secret",
                        "legacy-peer-deps=true",
                        "_auth=Zm9vOmJhcg==",
                        "//registry.example/:_password=hunter2")),
                new WorkspaceFile(".github/workflows/ci.yml", "on: push")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        Map<String, String> entries = entriesOf(archive.bytes());
        assertThat(entries).containsOnlyKeys("src/Main.java", ".nvmrc", ".dockerignore", ".npmrc");
        assertThat(entries.get(".npmrc"))
                .contains("registry=https://registry.npmjs.org/", "legacy-peer-deps=true")
                .doesNotContain("ghp_secret", "_auth=", "_password", "hunter2");
    }

    @Test
    void dropsAnNpmrcThatOnlyCarriedCredentials() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile(".npmrc", "//npm.pkg.github.com/:_authToken=ghp_secret"),
                new WorkspaceFile("src/Main.java", "class Main {}")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        assertThat(entriesOf(archive.bytes())).containsOnlyKeys("src/Main.java");
    }

    @Test
    void reusesTheArchiveOfTheSameFrozenSubmissionAndPolicy() {
        java.util.UUID source = java.util.UUID.randomUUID();
        when(archives.findFirstByAttemptIdAndSubmittedShaAndPolicyVersionOrderByCreatedAtDesc(
                ATTEMPT, "a".repeat(40), ReviewArchiveService.ARCHIVE_POLICY_VERSION))
                .thenReturn(java.util.Optional.of(ReviewArchiveEntity.of(source,
                        new byte[] {1, 2, 3}, "f".repeat(64), java.time.Instant.EPOCH,
                        ATTEMPT, "a".repeat(40), ReviewArchiveService.ARCHIVE_POLICY_VERSION)));

        ReviewArchiveService.Archive archive = service.reusableArchive(ATTEMPT, "a".repeat(40)).orElseThrow();

        assertThat(archive.bytes()).containsExactly(1, 2, 3);
        assertThat(archive.sha256()).isEqualTo("f".repeat(64));
        assertThat(archive.byteLength()).isEqualTo(3);
        assertThat(archive.sourceReviewId()).isEqualTo(source);
    }

    @Test
    void keepsSourceFilesWhoseNamesContainSecretOrCredential() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/CredentialService.java", "class CredentialService {}"),
                new WorkspaceFile("src/SecretController.java", "class SecretController {}")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        assertThat(entriesOf(archive.bytes())).containsOnlyKeys(
                "src/CredentialService.java", "src/SecretController.java");
    }

    @Test
    void dropsExactCredentialFilesAndBinaryBuildArtifacts() throws IOException {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"),
                new WorkspaceFile("config/credentials.json", "{}"),
                new WorkspaceFile("secrets.yml", "token: x"),
                new WorkspaceFile("id_rsa", "-----BEGIN PRIVATE KEY-----"),
                new WorkspaceFile("server.pem", "-----BEGIN CERTIFICATE-----"),
                new WorkspaceFile(".mvn/wrapper/maven-wrapper.jar", "PK\u0000jar")));

        ReviewArchiveService.Archive archive = service.build(ATTEMPT, TEACHER);

        assertThat(entriesOf(archive.bytes())).containsOnlyKeys("src/Main.java");
    }

    @Test
    void refusesAnEmptySubmission() {
        when(workspace.getFrozenSubmissionFiles(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.build(ATTEMPT, TEACHER))
                .isInstanceOf(ReviewNotAvailableException.class);
    }

    private static Map<String, String> entriesOf(byte[] zip) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
