package ar.edu.utn.frc.tup.p4.reporting.dtos.practice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Attempt summary of a course as Practicals (T05) answers it
 * (tpi-practical-challenge#293). Only the figures the Backoffice keeps are
 * read; every other field is ignored, and no student or attempt travels in it.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PracticeSummaryResponse {

    /** Status of the answer: AVAILABLE, or NO_DATA for a course without attempts. */
    private String status;

    /** Attempt counters of the course. */
    private Attempts attempts;

    /** Attempt counters of a course. */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Attempts {

        /** Attempts opened in the course. */
        private Integer total;

        /** Attempts already submitted. */
        private Integer submitted;

        /** Attempts submitted after their deadline. */
        private Integer late;
    }
}
