package ar.edu.utn.frc.tup.p4.community.storage;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Signs preview URLs for attachments the front can render inline. The kind is
 * decided by the filename extension, never by the client-chosen content type.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttachmentPreviewUrls {

    /** Validity of every presigned GET URL, download or preview (1 hour). */
    public static final Duration URL_TTL = Duration.ofHours(1);

    /** Extensions rendered as images. */
    private static final Set<String> IMAGES = Set.of("png", "jpg");

    /** Extensions rendered as plain text. */
    private static final Set<String> TEXTS = Set.of("java", "sql", "json", "txt");

    /** Extension for pdf documents. */
    private static final String PDF = "pdf";

    /** Object storage that signs the URLs locally. */
    private final StoragePort storage;

    /**
     * Creates the signer.
     * @param storagePort object storage
     */
    public AttachmentPreviewUrls(final StoragePort storagePort) {
        this.storage = storagePort;
    }

    /**
     * Preview URL for images only, as the feed shows them.
     * @param objectKey key of the stored object
     * @param filename original filename
     * @return presigned GET URL, or null when the file is not an image
     */
    public String image(final String objectKey, final String filename) {
        return IMAGES.contains(extension(filename)) ? sign(objectKey, filename) : null;
    }

    /**
     * Preview URL for thread detail attachments (images, texts, pdfs).
     * @param objectKey key of the stored object
     * @param filename original filename
     * @return presigned GET URL, or null when the file has no preview
     */
    public String imageOrText(final String objectKey, final String filename) {
        final String extension = extension(filename);
        if (PDF.equals(extension)) {
            return urlOf(storage.presignGetInline(objectKey, URL_TTL, filename, "application/pdf"));
        }
        return IMAGES.contains(extension) || TEXTS.contains(extension) ? sign(objectKey, filename) : null;
    }

    // Always as a download: <img> and fetch() ignore it, and opening
    // the URL never renders a client-chosen type (text/html) on /_s3.
    private String sign(final String objectKey, final String filename) {
        return urlOf(storage.presignGet(objectKey, URL_TTL, filename));
    }

    // A storage that cannot sign answers no preview instead of failing the whole thread.
    private static String urlOf(final PresignedUrlDto presigned) {
        return presigned == null ? null : presigned.url();
    }

    private static String extension(final String filename) {
        final int dot = filename == null ? -1 : filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
