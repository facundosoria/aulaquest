package ar.edu.utn.frc.tup.p4.services.content;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The kinds of file a cohort accepts: the MIME type and the extensions that go
 * with it. The key never carries the uploader's file name, so the extension of
 * the stored object comes from here and not from what the client says.
 */
enum FileKind {

    /** Portable document. */
    PDF("application/pdf", "pdf"),

    /** Word document (legacy). */
    DOC("application/msword", "doc"),

    /** Word document. */
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),

    /** Excel workbook (legacy). */
    XLS("application/vnd.ms-excel", "xls"),

    /** Excel workbook. */
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),

    /** PowerPoint presentation (legacy). */
    PPT("application/vnd.ms-powerpoint", "ppt"),

    /** PowerPoint presentation. */
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"),

    /** Comma separated values. */
    CSV("text/csv", "csv"),

    /** Plain text. */
    TXT("text/plain", "txt"),

    /** HTML page written by a professor; never shown inline. */
    HTML("text/html", false, "html", "htm"),

    /** Markdown document. */
    MARKDOWN("text/markdown", "md", "markdown"),

    /** PNG image. */
    PNG("image/png", "png"),

    /** JPEG image; both common extensions are accepted. */
    JPEG("image/jpeg", "jpg", "jpeg"),

    /** WebP image. */
    WEBP("image/webp", "webp");

    /** Largest file accepted, in bytes. */
    static final long MAX_BYTES = 20L * 1024 * 1024;

    /** Alternative MIME type for Markdown. */
    private static final String TEXT_X_MARKDOWN = "text/x-markdown";

    /** Generic binary stream MIME type. */
    private static final String APPLICATION_OCTET_STREAM = "application/octet-stream";

    /** MIME type. */
    private final String mime;

    /** Accepted extensions, lower case; the first one names the stored object. */
    private final List<String> exts;

    /** Whether a read may show it in the page instead of downloading it. */
    private final boolean inline;

    FileKind(String type, String... extensions) {
        this(type, true, extensions);
    }

    FileKind(String type, boolean inlineAllowed, String... extensions) {
        this.mime = type;
        this.inline = inlineAllowed;
        this.exts = List.of(extensions);
    }

    /**
     * @return MIME type of this kind
     */
    String contentType() {
        return mime;
    }

    /**
     * @return extension the object is stored under
     */
    String extension() {
        return exts.get(0);
    }

    /**
     * Checks that the file name carries one of the extensions of this kind, so a
     * file cannot pass as a PDF by declaring the type alone.
     *
     * @param fileName original file name
     * @return true when its extension belongs to this kind
     */
    boolean acceptsFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return false;
        }
        return exts.contains(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * @return whether a read may show a file of this kind in the page
     */
    boolean inlineAllowed() {
        return inline;
    }

    /**
     * Whether a stored file may be shown in the page. An HTML page may not:
     * the storage answers on the app's origin, where its scripts would run
     * with the reader's session. An unknown type keeps what was asked.
     *
     * @param contentType stored MIME type
     * @return false for a kind that is always downloaded
     */
    static boolean inlineAllowed(String contentType) {
        return forContentType(contentType).map(FileKind::inlineAllowed).orElse(true);
    }

    /**
     * Looks a kind up by the MIME type the client declared.
     *
     * @param declared declared MIME type, any case, may carry spaces
     * @return the kind, or empty when the type is not accepted
     */
    static Optional<FileKind> forContentType(String declared) {
        if (declared == null) {
            return Optional.empty();
        }
        String wanted = declared.trim().toLowerCase(Locale.ROOT);
        if (TEXT_X_MARKDOWN.equals(wanted)) {
            return Optional.of(MARKDOWN);
        }
        for (FileKind kind : values()) {
            if (kind.mime.equals(wanted)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the kind from the declared MIME type and file name.
     *
     * @param declared declared MIME type
     * @param fileName original file name
     * @return the resolved kind, or empty when not accepted
     */
    static Optional<FileKind> resolve(String declared, String fileName) {
        if (MARKDOWN.acceptsFileName(fileName)
                && (declared == null || declared.isBlank() || APPLICATION_OCTET_STREAM.equalsIgnoreCase(declared.trim()))) {
            return Optional.of(MARKDOWN);
        }
        return forContentType(declared);
    }
}
