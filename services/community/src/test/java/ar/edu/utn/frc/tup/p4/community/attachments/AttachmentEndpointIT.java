package ar.edu.utn.frc.tup.p4.community.attachments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeClosureEntity;
import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class AttachmentEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private AttachmentJpaRepository attachmentRepository;

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private ChallengeClosureJpaRepository closureRepository;

    private UUID cohortId;
    private UUID authorUserId;
    private UUID otherStudentId;
    private UUID challengeId;
    private UUID postId;
    private UUID resolutionPostId;
    private UUID attachmentId;
    private UUID resolutionAttachmentId;
    private String s3ObjectKey;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        otherStudentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        postId = UUID.randomUUID();
        resolutionPostId = UUID.randomUUID();
        attachmentId = UUID.randomUUID();
        resolutionAttachmentId = UUID.randomUUID();
        s3ObjectKey = "attachments/" + cohortId + "/" + postId + "/" + UUID.randomUUID() + ".pdf";
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        // 1. Cohort Community
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));

        // Forum
        UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorUserId);

        // 2. Regular Question Post
        PostEntity questionPost = ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Question Title", "Question content", false);
        postRepository.save(questionPost);

        // 3. Challenge Resolution Post
        PostEntity resolutionPost = ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory.createWithForum(
                resolutionPostId, cohortId, forumId, authorUserId, "CHALLENGE_RESOLUTION",
                challengeId, "Resolution Title", "Resolution content", false);
        postRepository.save(resolutionPost);

        // 4. Attachments
        attachmentRepository.save(new AttachmentEntity(
                attachmentId, postId, "solution.pdf", 2048L, "application/pdf",
                s3ObjectKey, authorUserId));

        attachmentRepository.save(new AttachmentEntity(
                resolutionAttachmentId, resolutionPostId, "code.java", 1024L, "text/x-java",
                "attachments/" + cohortId + "/" + resolutionPostId + "/code.java",
                authorUserId));
    }

    @Test
    @DisplayName("IT: Miembro de la cohorte obtiene URL firmada de descarga (200 OK)")
    void getDownloadUrlReturns200WithPresignedUrl() throws Exception {
        String expectedUrl = "http://localhost:3900/community-attachments/" + s3ObjectKey + "?sig=123";
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));

        when(storagePort.presignGet(eq(s3ObjectKey), eq(Duration.ofHours(1)), eq("solution.pdf")))
                .thenReturn(new PresignedUrlDto(expectedUrl, expiresAt));
        when(cohortMembershipPort.findRole(cohortId, otherStudentId))
                .thenReturn(Optional.of("STUDENT"));

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(expectedUrl))
                .andExpect(jsonPath("$.expires_at").isNotEmpty());
    }

    @Test
    @DisplayName("IT: Admin global obtiene URL de descarga sin pertenecer a la cohorte (200 OK)")
    void adminGetsDownloadUrlWithoutCohortMembership() throws Exception {
        UUID adminId = UUID.randomUUID();
        String expectedUrl = "http://localhost:3900/community-attachments/" + s3ObjectKey + "?sig=admin";
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));

        when(storagePort.presignGet(eq(s3ObjectKey), eq(Duration.ofHours(1)), eq("solution.pdf")))
                .thenReturn(new PresignedUrlDto(expectedUrl, expiresAt));

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(expectedUrl));
    }

    @Test
    @DisplayName("IT: PROFESSOR global sin membresia en la cohorte no obtiene URL de descarga (404, issue #20)")
    void globalProfessorWithoutCohortMembershipGetsNotFound() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, professorId)).thenReturn(Optional.empty());

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        verify(storagePort, org.mockito.Mockito.never()).presignGet(any(), any(), any());
    }

    @Test
    @DisplayName("IT: Usuario de otra cohorte no obtiene URL de descarga (404)")
    void getDownloadUrlFromAnotherCohortReturns404() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, otherStudentId)).thenReturn(Optional.empty());

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        verify(storagePort, org.mockito.Mockito.never()).presignGet(any(), any(), any());
    }

    @Test
    @DisplayName("IT: Solicitud sin cabecera X-User-Id responde 401 Not Authenticated ProblemDetail")
    void getDownloadUrlWithoutIdentityHeaderReturns401() throws Exception {
        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"));
    }

    @Test
    @DisplayName("IT: Con el desafio sin liberar, ni su propio cierre habilita el adjunto de resolucion (404, D18)")
    void getResolutionAttachmentBeforeTheReleaseReturns404() throws Exception {
        closureRepository.save(new ChallengeClosureEntity(
                otherStudentId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID,
                "CHALLENGE_COMPLETED", Instant.now()));
        when(cohortMembershipPort.findRole(cohortId, otherStudentId))
                .thenReturn(Optional.of("STUDENT"));

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", resolutionAttachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("IT: Con el desafio liberado en la cohorte el alumno ve el adjunto de resolucion (200, D18)")
    void getResolutionAttachmentOnceReleasedReturns200() throws Exception {
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) VALUES (?, ?, now())",
                cohortId, challengeId);

        String presignedUrl = "http://localhost:3900/community-attachments/code.java?sig=xyz";
        when(storagePort.presignGet(any(), eq(Duration.ofHours(1)), any()))
                .thenReturn(new PresignedUrlDto(presignedUrl, Instant.now().plus(Duration.ofHours(1))));
        when(cohortMembershipPort.findRole(cohortId, otherStudentId))
                .thenReturn(Optional.of("STUDENT"));

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", resolutionAttachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(presignedUrl));
    }

    @Test
    @DisplayName("IT: Fallo en almacenamiento S3 responde 503 RFC 9457 ProblemDetail")
    void storageFailureReturns503ProblemDetail() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, otherStudentId))
                .thenReturn(Optional.of("STUDENT"));
        when(storagePort.presignGet(any(), any(), any()))
                .thenThrow(CommunityException.serviceUnavailable(
                        "El almacenamiento de adjuntos no esta disponible", null));

        mvc.perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
    }

    @Test
    @DisplayName("IT: Autor elimina su propio adjunto (204 No Content, borra S3 y BD)")
    void authorDeletesOwnAttachmentReturns204() throws Exception {
        mvc.perform(delete("/api/community/attachments/{attachmentId}", attachmentId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT")))
                .andExpect(status().isNoContent());

        verify(storagePort).delete(s3ObjectKey);
        assertThat(attachmentRepository.findById(attachmentId)).isEmpty();
    }

    @Test
    @DisplayName("IT: Alumno no autor intenta borrar y recibe 403 Access Denied ProblemDetail")
    void nonAuthorAttemptingDeleteReturns403() throws Exception {
        mvc.perform(delete("/api/community/attachments/{attachmentId}", attachmentId)
                        .with(IdentityRequests.asUser(otherStudentId, "STUDENT"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        assertThat(attachmentRepository.findById(attachmentId)).isPresent();
    }

    @Test
    @DisplayName("IT: Intentar borrar adjunto en comunidad READ_ONLY responde 409 Conflict ProblemDetail")
    void deleteInReadOnlyCommunityReturns409() throws Exception {
        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.save(community);

        mvc.perform(delete("/api/community/attachments/{attachmentId}", attachmentId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }
}
