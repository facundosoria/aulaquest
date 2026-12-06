package ar.edu.utn.frc.tup.p4.reporting.entities;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.UUID;

/**
 * Composite key of {@link SurveyNpsSummary}: the organization and the course,
 * so two organizations can hold the same course identifier.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class SurveyNpsSummaryId implements Serializable {

    /** Serialization version of the key. */
    private static final long serialVersionUID = 1L;

    /** Organization that owns the course. */
    private UUID organizationId;

    /** Course the summary belongs to. */
    private String courseId;
}
