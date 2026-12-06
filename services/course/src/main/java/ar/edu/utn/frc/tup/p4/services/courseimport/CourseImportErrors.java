package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Builds the {@code COURSE_IMPORT_*} rejections. They are {@link CourseException}s,
 * so the global handler answers with the structured {@code code} and {@code params}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseImportErrors {

    private CourseImportErrors() {
    }

    /**
     * 400 for an invalid document. The code is the first violation's; params carry
     * {@code path} and every violation ({@code code}, {@code path}, {@code message}).
     * @param violations validation failures, at least one
     * @return rejection
     */
    public static CourseException rejected(List<CourseImportViolationDto> violations) {
        return rejected(violations, null);
    }

    static CourseException rejected(List<CourseImportViolationDto> violations, Throwable cause) {
        CourseImportViolationDto first = violations.get(0);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("path", first.path());
        params.put("violations", violations.stream().map(v -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", v.code());
            item.put("path", v.path());
            item.put("message", v.message());
            if (v.params() != null) {
                item.put("params", v.params());
            }
            return item;
        }).toList());
        return new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.fromValue(first.code()), params,
                first.code() + ":" + first.path() + " " + first.message(), cause);
    }

    /**
     * Builds a rejection with a single param.
     * @param status HTTP status
     * @param code error code
     * @param param param name, or null for none
     * @param value param value
     * @param detail English detail
     * @return rejection
     */
    public static CourseException of(HttpStatus status, CourseErrorCodeDto code, String param, Object value,
            String detail) {
        return of(status, code, param, value, detail, null);
    }

    static CourseException of(HttpStatus status, CourseErrorCodeDto code, String param, Object value,
            String detail, Throwable cause) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (param != null) {
            params.put(param, value);
        }
        return new CourseException(status, code, params, detail, cause);
    }
}
