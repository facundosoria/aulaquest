package ar.edu.utn.frc.tup.p4.services.courseParameter;

import java.time.LocalDateTime;
import java.util.UUID;

/** One effective COURSE parameter after the cohort override has been applied. */
public record ResolvedCourseParameter(
        String key,
        Object value,
        Integer globalVersion,
        boolean overridden,
        Integer basedOnGlobalVersion,
        UUID updatedBy,
        LocalDateTime updatedAt) {
}
