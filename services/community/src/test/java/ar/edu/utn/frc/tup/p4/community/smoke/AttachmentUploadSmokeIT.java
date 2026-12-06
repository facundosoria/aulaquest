package ar.edu.utn.frc.tup.p4.community.smoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.controllers.PostAttachmentController;
import ar.edu.utn.frc.tup.p4.community.attachments.services.AttachmentUploadService;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Smoke test que valida la carga del contexto Spring, la configuracion de los
 * clientes S3 (S3Client y S3Presigner) y el aseguramiento de los endpoints de
 * subida de adjuntos (requieren autenticacion 401).
 */
class AttachmentUploadSmokeIT extends AbstractIntegrationTest {

    @Autowired
    private PostAttachmentController postAttachmentController;

    @Autowired
    private AttachmentUploadService attachmentUploadService;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Test
    @DisplayName("Beans de subida de adjuntos y clientes S3 inicializados en el contexto")
    void attachmentAndS3ComponentsAreWired() {
        assertThat(postAttachmentController).isNotNull();
        assertThat(attachmentUploadService).isNotNull();
        assertThat(storagePort).isNotNull();
        assertThat(s3Client).isNotNull();
        assertThat(s3Presigner).isNotNull();
    }

    @Test
    @DisplayName("Peticiones anonimas a endpoints de adjuntos son rechazadas con 401 Unauthorized")
    void anonymousRequestsAreRejectedWithUnauthorized() throws Exception {
        final UUID postId = UUID.randomUUID();

        mvc.perform(post("/api/community/posts/{postId}/attachments/upload-url", postId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"test.java\",\"content_type\":\"text/x-java\",\"size\":100}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/community/posts/{postId}/attachments", postId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"upload_id\":\"" + UUID.randomUUID() + "\",\"filename\":\"test.java\"}"))
                .andExpect(status().isUnauthorized());
    }
}
