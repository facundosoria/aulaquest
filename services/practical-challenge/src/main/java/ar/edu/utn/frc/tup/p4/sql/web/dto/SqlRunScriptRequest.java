package ar.edu.utn.frc.tup.p4.sql.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * A script to try on the visible dataset. It is not stored and does not count as a submission.
 * @param sql the script to run
 */
@SuppressWarnings("PMD.CommentSize")
public record SqlRunScriptRequest(@NotNull @JsonProperty("sql") String sql) {
}
