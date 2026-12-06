package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

/** One Tema 05 feedback item as its correction reads publish it (#316).
 * @param source where the item comes from (CASE, COMPILE, STATIC, ...)
 * @param category item category
 * @param severity ERROR, WARNING or INFO
 * @param dimension evaluation dimension it belongs to
 * @param file file it points at, or null
 * @param method method it points at, or null
 * @param line line it points at, or null
 * @param column column it points at, or null
 * @param message localized text, in the requested language when Tema 05 has it
 * @param code stable code, or null for items without a mapped key
 * @param params variable data of the code, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalFeedbackItemResponse(
        @JsonProperty("source")
        String source,
        @JsonProperty("category")
        String category,
        @JsonProperty("severity")
        String severity,
        @JsonProperty("dimension")
        String dimension,
        @JsonProperty("file")
        String file,
        @JsonProperty("method")
        String method,
        @JsonProperty("line")
        Integer line,
        @JsonProperty("column")
        Integer column,
        @JsonProperty("message")
        String message,
        @JsonProperty("code")
        String code,
        @JsonProperty("params")
        Map<String, Object> params) {
}
