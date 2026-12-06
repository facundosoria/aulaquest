package ar.edu.utn.frc.tup.p4.services.studentRoster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;

class StudentRosterCsvStructureValidatorTest {

    private final StudentRosterCsvStructureValidator validator =
            new StudentRosterCsvStructureValidator();

    @Test
    void acceptsAContentWithTheEmailOnlyHeader() {
        validator.validate("institutional_email\na@test.com");
    }

    @Test
    void rejectsAHeaderWithOtherStudentColumns() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate(
                        "student_number,institutional_email,first_name,last_name\n1,a@test.com,Ana,Gomez"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.INVALID_HEADER_MESSAGE,
                exception.getReason());
    }

    @Test
    void acceptsABomPrefixedContent() {
        validator.validate("\uFEFFinstitutional_email\na@test.com");
    }

    @Test
    void rejectsAHeaderWithAnAdditionalColumn() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate(
                        "institutional_email,first_name\na@test.com,Ana"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.INVALID_HEADER_MESSAGE,
                exception.getReason());
    }

    @Test
    void rejectsNullContent() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate(null));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.EMPTY_FILE_MESSAGE, exception.getReason());
    }

    @Test
    void rejectsBlankContent() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate("   "));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void rejectsAHeaderOnlyCsvAsAnEmptyRoster() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate(
                        "institutional_email\n"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.EMPTY_FILE_MESSAGE,
                exception.getReason());
    }

    @Test
    void rejectsAContentWhoseHeaderDoesNotMatchTheTemplate() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.validate("name,email\n1,a@test.com"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.INVALID_HEADER_MESSAGE,
                exception.getReason());
    }

    @Test
    void rejectsANonCsvExtensionEvenWhenTheContentTypeIsTextCsv() {
        MockMultipartFile file = new MockMultipartFile("file", "bad.txt", "text/csv",
                "institutional_email\ntxt@test.com".getBytes(StandardCharsets.UTF_8));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> validator.readAndValidate(file));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(StudentRosterCsvStructureValidator.NOT_A_CSV_MESSAGE,
                exception.getReason());
    }

    @Test
    void acceptsCsvExtensionRegardlessOfContentType() {
        MockMultipartFile file = new MockMultipartFile("file", "students.csv",
                "application/octet-stream",
                "institutional_email\na@test.com".getBytes(StandardCharsets.UTF_8));

        assertEquals("institutional_email\na@test.com", validator.readAndValidate(file));
    }
}