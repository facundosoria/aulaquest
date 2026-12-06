package ar.edu.utn.frc.tup.p4.reporting.entities;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/**
 * Composite identifier of a survey summary: the course and the dimension.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class SurveySummaryId implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Course the survey belongs to. */
    private String courseId;

    /** What the survey asks about. */
    private SurveyDimension dimension;
}
