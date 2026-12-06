package ar.edu.utn.frc.tup.p4.community.regression;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlResponse;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Regression tests for the HTTP error contracts and wire payload invariants of
 * the two-step attachment upload flow (HU-C3.1 / Taiga #9620, #9622, #9623, #9625).
 */
class AttachmentUploadRegressionTest {

    @Test
    @DisplayName("Contratos RFC 9457 de errores de adjuntos mantienen los codigos HTTP y slugs de plataforma")
    void attachmentExceptionStatusAndTypeContractsRegression() {
        final CommunityException tooLarge = CommunityException.attachmentTooLarge("exceeds 5 MB");
        assertThat(tooLarge.getStatus()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(tooLarge.getType()).isEqualTo(ErrorTypes.ATTACHMENT_TOO_LARGE);

        final CommunityException badType = CommunityException.attachmentTypeNotAllowed("disallowed extension");
        assertThat(badType.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(badType.getType()).isEqualTo(ErrorTypes.ATTACHMENT_TYPE_NOT_ALLOWED);

        final CommunityException missingPending = CommunityException.conflict("not in pending");
        assertThat(missingPending.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(missingPending.getType()).isEqualTo(ErrorTypes.CONFLICT);

        final CommunityException readOnly = CommunityException.communityReadOnly("read-only community");
        assertThat(readOnly.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(readOnly.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY);

        final CommunityException forbidden = CommunityException.accessDenied("not the author");
        assertThat(forbidden.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbidden.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED);

        final CommunityException storageDown = CommunityException.serviceUnavailable("storage down", null, "storage");
        assertThat(storageDown.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(storageDown.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("UploadUrlResponse popula automaticamente required_headers con el Content-Type firmado")
    void uploadUrlResponseAlwaysPopulatesRequiredContentTypeHeader() {
        final UUID uploadId = UUID.randomUUID();
        final Instant expiresAt = Instant.parse("2026-10-23T12:00:00Z");

        final UploadUrlResponse response = new UploadUrlResponse(
                uploadId, "http://garage:3900/community-attachments/pending/k", "text/x-java", expiresAt);

        assertThat(response.uploadId()).isEqualTo(uploadId);
        assertThat(response.contentType()).isEqualTo("text/x-java");
        assertThat(response.requiredHeaders()).containsExactlyEntriesOf(
                java.util.Map.of("Content-Type", "text/x-java"));
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
    }
}
