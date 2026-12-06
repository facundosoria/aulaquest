package ar.edu.utn.frc.tup.p4.inline.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A bug the professor declared in a bug hunting challenge.
 * @param id the identifier of the bug inside the answer key
 * @param lines the lines the bug spans
 * @param description what the bug is, for the professor
 */
public record BugEntry(
        @JsonProperty("id") String id,
        @JsonProperty("lines") LineRange lines,
        @JsonProperty("description") String description) {
}
