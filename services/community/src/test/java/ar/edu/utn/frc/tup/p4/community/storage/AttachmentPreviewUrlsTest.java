package ar.edu.utn.frc.tup.p4.community.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AttachmentPreviewUrlsTest {

    private StoragePort storagePort;
    private AttachmentPreviewUrls previewUrls;

    @BeforeEach
    void setUp() {
        storagePort = mock(StoragePort.class);
        previewUrls = new AttachmentPreviewUrls(storagePort);
    }

    @Test
    @DisplayName("image signs preview URL only for png and jpg")
    void imageSignsOnlyForImages() {
        when(storagePort.presignGet(eq("key1"), eq(Duration.ofHours(1)), eq("photo.png")))
                .thenReturn(new PresignedUrlDto("https://storage/photo.png", Instant.now()));
        when(storagePort.presignGet(eq("key2"), eq(Duration.ofHours(1)), eq("photo.jpg")))
                .thenReturn(new PresignedUrlDto("https://storage/photo.jpg", Instant.now()));

        assertThat(previewUrls.image("key1", "photo.png")).isEqualTo("https://storage/photo.png");
        assertThat(previewUrls.image("key2", "photo.jpg")).isEqualTo("https://storage/photo.jpg");
        assertThat(previewUrls.image("key3", "document.pdf")).isNull();
        assertThat(previewUrls.image("key4", "code.java")).isNull();
    }

    @Test
    @DisplayName("imageOrText signs inline preview for PDF documents")
    void imageOrTextSignsInlineForPdf() {
        when(storagePort.presignGetInline(eq("pdf-key"), eq(Duration.ofHours(1)), eq("handout.pdf"), eq("application/pdf")))
                .thenReturn(new PresignedUrlDto("https://storage/handout.pdf?inline=true", Instant.now()));

        String url = previewUrls.imageOrText("pdf-key", "handout.pdf");

        assertThat(url).isEqualTo("https://storage/handout.pdf?inline=true");
        verify(storagePort).presignGetInline("pdf-key", Duration.ofHours(1), "handout.pdf", "application/pdf");
    }

    @Test
    @DisplayName("imageOrText signs preview for images and text files")
    void imageOrTextSignsImagesAndTexts() {
        when(storagePort.presignGet(eq("img-key"), eq(Duration.ofHours(1)), eq("diag.PNG")))
                .thenReturn(new PresignedUrlDto("https://storage/diag.png", Instant.now()));
        when(storagePort.presignGet(eq("txt-key"), eq(Duration.ofHours(1)), eq("script.sql")))
                .thenReturn(new PresignedUrlDto("https://storage/script.sql", Instant.now()));

        assertThat(previewUrls.imageOrText("img-key", "diag.PNG")).isEqualTo("https://storage/diag.png");
        assertThat(previewUrls.imageOrText("txt-key", "script.sql")).isEqualTo("https://storage/script.sql");
    }

    @Test
    @DisplayName("imageOrText returns null for unsupported extensions like zip or null filename")
    void imageOrTextReturnsNullForOthers() {
        assertThat(previewUrls.imageOrText("zip-key", "archive.zip")).isNull();
        assertThat(previewUrls.imageOrText("noext-key", "noextension")).isNull();
        assertThat(previewUrls.imageOrText("null-key", null)).isNull();
        verifyNoInteractions(storagePort);
    }

    @Test
    @DisplayName("a storage that cannot sign gives no preview instead of failing")
    void unsignedObjectsHaveNoPreview() {
        when(storagePort.presignGetInline(any(), any(Duration.class), any(), any())).thenReturn(null);
        when(storagePort.presignGet(any(), any(Duration.class), any())).thenReturn(null);

        assertThat(previewUrls.imageOrText("pdf-key", "apunte.pdf")).isNull();
        assertThat(previewUrls.imageOrText("txt-key", "notas.txt")).isNull();
        assertThat(previewUrls.image("png-key", "foto.png")).isNull();
    }
}
