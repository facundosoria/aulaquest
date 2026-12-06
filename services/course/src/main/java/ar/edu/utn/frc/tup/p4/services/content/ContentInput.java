package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

/**
 * Validation of what the client sends when it publishes or reads content: the
 * title, the file it declares and the disposition of a download. Every failure
 * is a 400 with a message the client can show.
 */
final class ContentInput {

    /** Bytes in a megabyte, to state the limit in the error message. */
    private static final long BYTES_PER_MB = 1024L * 1024L;

    /** Message when the declared type is not accepted. */
    private static final String TYPE_NOT_ALLOWED =
            "Allowed types: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML, Markdown, PNG, JPEG and WEBP.";

    private ContentInput() {
        // Static helper.
    }

    /**
     * A file the client declared, already checked.
     *
     * @param kind its kind, from the declared MIME type
     * @param size its size in bytes
     * @param name its original name, without any path
     */
    record ValidatedFile(FileKind kind, long size, String name) {
    }

    /**
     * Checks the file a client declares before anything is stored: an accepted
     * MIME type, a size between 1 byte and the limit, a clean name and an
     * extension that goes with the type.
     *
     * @param request what the client sent
     * @return the declared file, validated
     */
    static ValidatedFile validateFile(CreateCourseContentRequestDto request) {
        return validateFile(request.getContentType(), request.getFileName(), request.getSize());
    }

    /**
     * Checks raw file parameters before anything is stored.
     *
     * @param rawContentType declared MIME type
     * @param rawFileName original file name
     * @param rawSize declared size in bytes
     * @return the declared file, validated
     */
    static ValidatedFile validateFile(String rawContentType, String rawFileName, Long rawSize) {
        FileKind kind = FileKind.resolve(rawContentType, rawFileName)
                .orElseThrow(() -> badRequest(TYPE_NOT_ALLOWED));
        long size = rawSize == null ? 0 : rawSize;
        if (size < 1 || size > FileKind.MAX_BYTES) {
            throw badRequest("The file must be between 1 byte and " + FileKind.MAX_BYTES / BYTES_PER_MB + " MB.");
        }
        String name = cleanName(rawFileName);
        if (!kind.acceptsFileName(name)) {
            throw badRequest("The file extension does not match its type.");
        }
        return new ValidatedFile(kind, size, name);
    }

    /**
     * @param raw title as the client sent it
     * @return the title without control characters or surrounding spaces
     */
    static String cleanTitle(String raw) {
        String title = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim();
        if (title.isEmpty()) {
            throw badRequest("The title must not be blank.");
        }
        if (title.length() > CourseContent.MAX_TITLE_LENGTH) {
            throw badRequest("The title must have at most " + CourseContent.MAX_TITLE_LENGTH + " characters.");
        }
        return title;
    }

    /**
     * @param raw description as sent, or {@code null} when it was not sent
     * @return {@code null} when not sent; else the trimmed text, empty to clear it
     */
    static String cleanDescription(String raw) {
        if (raw == null) {
            return null;
        }
        String description = raw.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", "").trim();
        if (description.length() > CourseContent.MAX_DESCRIPTION_LENGTH) {
            throw badRequest("The description must have at most " + CourseContent.MAX_DESCRIPTION_LENGTH
                    + " characters.");
        }
        return description;
    }

    /**
     * @param disposition {@code inline}, {@code attachment} or nothing
     * @return {@code true} to show the file in the page, {@code false} to download it
     */
    static boolean parseInline(String disposition) {
        if (disposition == null || disposition.isBlank()) {
            return false;
        }
        return switch (disposition.trim().toLowerCase(Locale.ROOT)) {
            case "inline" -> true;
            case "attachment" -> false;
            default -> throw badRequest("disposition must be inline or attachment.");
        };
    }

    /**
     * @param message what to tell the client
     * @return a 400 carrying that message
     */
    static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    // Keeps only the last path segment and drops control characters.
    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").trim();
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1).trim();
        if (name.isEmpty()) {
            throw badRequest("The file name must not be blank.");
        }
        if (name.length() > CourseContent.MAX_NAME_LENGTH) {
            throw badRequest("The file name must have at most " + CourseContent.MAX_NAME_LENGTH + " characters.");
        }
        return name;
    }
}
