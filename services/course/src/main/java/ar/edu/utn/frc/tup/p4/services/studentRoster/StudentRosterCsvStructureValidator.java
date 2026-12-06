package ar.edu.utn.frc.tup.p4.services.studentRoster;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * Validates that an uploaded file is a CSV containing only student emails.
 */
@Service
public class StudentRosterCsvStructureValidator {

    /** UTF-8 byte order mark prefix. */
    private static final String UTF_8_BOM_PREFIX = "\uFEFF";

    /** Expected CSV extension. */
    private static final String CSV_EXTENSION = ".csv";

    /** Message returned when the uploaded file is not a CSV. */
    public static final String NOT_A_CSV_MESSAGE = "The file must be a CSV";

    /** Message returned when the uploaded file contains no student rows. */
    public static final String EMPTY_FILE_MESSAGE = "The CSV file contains no student rows";

    /** Message returned when the header does not match the email-only template. */
    public static final String INVALID_HEADER_MESSAGE =
            "The CSV structure is not compatible with the template";

    /** Message returned when the file cannot be read. */
    public static final String UNREADABLE_FILE_MESSAGE = "The CSV file could not be read";

    /** Maximum data rows accepted in one file. */
    public static final int MAX_DATA_ROWS = 2000;

    /** Message returned when the file has more rows than allowed. */
    public static final String TOO_MANY_ROWS_MESSAGE =
            "The CSV file may hold at most " + MAX_DATA_ROWS + " students";

    /** Encoding Excel uses on Windows when it saves "CSV (delimitado por comas)". */
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    /**
     * Creates the CSV structure validator.
     */
    @SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
    public StudentRosterCsvStructureValidator() {
        // Construction is handled by the Spring container.
    }

    /**
     * Validates the uploaded file has the structure expected of the students CSV.
     * @param file uploaded students CSV
     * @return normalized UTF-8 content of the students CSV
     */
    public String readAndValidate(MultipartFile file) {
        if (!isCsvFile(file)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, NOT_A_CSV_MESSAGE);
        }
        try {
            String content = decode(file.getBytes());
            validate(content);
            return stripBom(content);
        } catch (IOException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, UNREADABLE_FILE_MESSAGE, e);
        }
    }

    /**
     * Validates the CSV content follows the template structure.
     * @param csvContent CSV content to validate
     */
    public void validate(String csvContent) {
        if (csvContent == null || csvContent.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EMPTY_FILE_MESSAGE);
        }
        String content = stripBom(csvContent);
        String header = content.split("\\r?\\n", 2)[0].trim();
        if (!StudentTemplateService.STUDENT_TEMPLATE_HEADER.equals(header)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_HEADER_MESSAGE);
        }
        String[] lines = content.split("\\r?\\n", -1);
        long dataRows = Arrays.stream(lines).skip(1).filter(line -> !line.isBlank()).count();
        if (dataRows == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EMPTY_FILE_MESSAGE);
        }
        if (dataRows > MAX_DATA_ROWS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, TOO_MANY_ROWS_MESSAGE);
        }
    }

    /**
     * Reads UTF-8, falling back to Windows-1252 when the bytes are invalid UTF-8.
     * A file
     * saved by Excel would otherwise lose its accents silently.
     * @param bytes uploaded content
     * @return decoded text
     */
    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException notUtf8) {
            return new String(bytes, WINDOWS_1252);
        }
    }

    private boolean isCsvFile(MultipartFile file) {
        String filename = file.getOriginalFilename();
        return filename != null
                && filename.toLowerCase(Locale.ROOT).endsWith(CSV_EXTENSION);
    }

    private String stripBom(String content) {
        return content.startsWith(UTF_8_BOM_PREFIX)
                ? content.substring(1)
                : content;
    }
}
