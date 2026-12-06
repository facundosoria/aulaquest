package ar.edu.utn.frc.tup.p4.community.attachments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * POST /posts/{id}/attachments/upload-url and POST /posts/{id}/attachments against PostgreSQL 16, with the
 * storage mocked: only the author attaches, the type and size are checked before and after the upload, and
 * the object is promoted out of pending/ only once it is registered.
 */
class AttachmentUploadEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community/posts/{postId}/attachments";

    @Autowired
    private AttachmentJpaRepository attachments;

    private final UUID author = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();

    @BeforeEach
    void seed() {
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'Adjuntos', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, author);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
    }

    @Test
    void theAuthorGetsASignedUrlOnAPendingKey() throws Exception {
        when(storagePort.presignPut(any(), eq("application/pdf"), eq(2048L), eq(Duration.ofMinutes(1))))
                .thenReturn(new PresignedUrlDto("http://garage/put?sig=1", Instant.now().plusSeconds(60)));

        uploadUrl(author, "tp1.pdf", "application/pdf", 2048)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_url").value("http://garage/put?sig=1"))
                .andExpect(jsonPath("$.content_type").value("application/pdf"))
                .andExpect(jsonPath("$.required_headers['Content-Type']").value("application/pdf"))
                .andExpect(jsonPath("$.upload_id").isNotEmpty())
                .andExpect(jsonPath("$.expires_at").isNotEmpty());

        final ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storagePort).presignPut(key.capture(), any(), anyLong(), any());
        assertThat(key.getValue()).startsWith("pending/" + cohortId + "/" + postId + "/");
    }

    @Test
    void theRequestIsRejectedBeforeSigningAnything() throws Exception {
        uploadUrl(author, "virus.exe", "application/octet-stream", 100)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attachment-type-not-allowed"));
        uploadUrl(author, "big.zip", "application/zip", 5L * 1024 * 1024 + 1)
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attachment-too-large"));
        uploadUrl(UUID.randomUUID(), "tp1.pdf", "application/pdf", 100)
                .andExpect(status().isForbidden());
        uploadUrl(author, "../etc/passwd.txt", "text/plain", 100)
                .andExpect(status().isUnprocessableContent());

        jdbc.update("UPDATE posts SET status = 'LOCKED' WHERE id = ?", postId);
        uploadUrl(author, "tp1.pdf", "application/pdf", 100).andExpect(status().isConflict());
        jdbc.update("UPDATE posts SET status = 'OPEN' WHERE id = ?", postId);

        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        uploadUrl(author, "tp1.pdf", "application/pdf", 100)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));

        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
    }

    @Test
    void confirmingPromotesTheObjectAndStoresTheRow() throws Exception {
        final UUID uploadId = UUID.randomUUID();
        final String pending = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        final String promoted = "attachments/" + cohortId + "/" + postId + "/" + uploadId;
        when(storagePort.head(pending)).thenReturn(Optional.of(new StoredObject(2048, "application/pdf")));

        register(author, uploadId, "tp1.pdf")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value("tp1.pdf"))
                .andExpect(jsonPath("$.file_size").value(2048))
                .andExpect(jsonPath("$.content_type").value("application/pdf"))
                .andExpect(jsonPath("$.post_id").value(postId.toString()));

        verify(storagePort).promote(pending, promoted);
        assertThat(attachments.findByPostId(postId)).singleElement()
                .satisfies(row -> assertThat(row.getS3ObjectKey()).isEqualTo(promoted));
    }

    @Test
    void confirmingAnObjectThatWasNeverUploadedOrIsTooBigStoresNothing() throws Exception {
        final UUID missing = UUID.randomUUID();
        when(storagePort.head(any())).thenReturn(Optional.empty());
        register(author, missing, "tp1.pdf")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        final UUID big = UUID.randomUUID();
        final String bigKey = "pending/" + cohortId + "/" + postId + "/" + big;
        when(storagePort.head(bigKey)).thenReturn(Optional.of(new StoredObject(6L * 1024 * 1024, "application/zip")));
        register(author, big, "big.zip").andExpect(status().isContentTooLarge());

        verify(storagePort).delete(bigKey);
        verify(storagePort, never()).promote(any(), any());
        assertThat(attachments.findByPostId(postId)).isEmpty();
    }

    @Test
    void aPostCannotHoldMoreThanTenAttachments() throws Exception {
        for (int i = 0; i < 10; i++) {
            jdbc.update("INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, "
                    + "s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, 1, 'text/plain', ?, ?)",
                    UUID.randomUUID(), postId, "f" + i + ".txt", "attachments/k" + i, author);
        }

        uploadUrl(author, "one-more.txt", "text/plain", 10).andExpect(status().isConflict());
        register(author, UUID.randomUUID(), "one-more.txt").andExpect(status().isConflict());
    }

    @Test
    void someoneOutsideTheCohortCannotLearnThatAnAnswerOrCommentExists() throws Exception {
        final UUID answerId = UUID.randomUUID();
        final UUID commentId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) "
                + "VALUES (?, ?, ?, 'Respuesta')", answerId, postId, author);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, 'Comentario')", commentId, cohortId, postId, answerId, author);
        final UUID outsider = UUID.randomUUID();
        final UUID classmate = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, outsider)).thenReturn(Optional.empty());

        assertOutsiderCannotTellItExists("answers", answerId, "Resource not found", outsider, classmate);
        assertOutsiderCannotTellItExists("comments", commentId, "Resource not found", outsider, classmate);
        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
    }

    private void assertOutsiderCannotTellItExists(final String kind, final UUID replyId, final String detail,
                                                  final UUID outsider, final UUID classmate) throws Exception {
        final String existing = "/api/community/" + kind + "/" + replyId + "/attachments/upload-url";
        final String missing = "/api/community/" + kind + "/" + UUID.randomUUID() + "/attachments/upload-url";
        replyUploadUrl(missing, outsider).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(detail));
        replyUploadUrl(existing, outsider).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(detail));
        replyUploadUrl(existing, classmate).andExpect(status().isForbidden());
    }

    private ResultActions replyUploadUrl(final String path, final UUID caller) throws Exception {
        return mvc.perform(post(path)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"filename\":\"tp1.pdf\",\"content_type\":\"application/pdf\",\"size\":100}"));
    }

    private ResultActions uploadUrl(final UUID caller, final String filename, final String contentType,
                                    final long size) throws Exception {
        return mvc.perform(post(BASE + "/upload-url", postId)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"filename\":\"" + filename + "\",\"content_type\":\"" + contentType
                        + "\",\"size\":" + size + "}"));
    }

    private ResultActions register(final UUID caller, final UUID uploadId, final String filename)
            throws Exception {
        return mvc.perform(post(BASE, postId)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"upload_id\":\"" + uploadId + "\",\"filename\":\"" + filename + "\"}"));
    }
}
