package ar.edu.utn.frc.tup.p4.administration.services.audit;

import lombok.Builder;
import lombok.Value;

/** Historic course audit names; unknown names are null. */
@Value
@Builder
public class CourseAuditNames {

    /** Course name at projection time, when available. */
    private final String courseName;

    /** Event author's name at projection time, when available. */
    private final String actorName;

    /** Professor's name at projection time, when available. */
    private final String professorName;
}
