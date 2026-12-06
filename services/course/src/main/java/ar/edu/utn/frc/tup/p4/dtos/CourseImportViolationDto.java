package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

/**
 * One validation failure of a course import document.
 *
 * @param code stable {@code COURSE_IMPORT_*} code
 * @param path document path, for example {@code units[0].sections[1].name}
 * @param message English fallback message
 * @param params optional values of the code, snake_case keys such as {@code min} or {@code max};
 *               null when the code carries none
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CourseImportViolationDto(String code, String path, String message, Map<String, Object> params) {

    /**
     * A violation without params.
     * @param code stable code
     * @param path document path
     * @param message English fallback message
     */
    public CourseImportViolationDto(String code, String path, String message) {
        this(code, path, message, null);
    }
}
