package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentImportRefRepository;
import org.springframework.stereotype.Component;

/**
 * Persistence of a course import, grouped as one parameter.
 *
 * @param refs idempotency records of imported materials
 * @param imports imports
 * @param steps import steps
 */
@Component
public record CourseImportStores(
        CourseContentImportRefRepository refs,
        CohortImportRepository imports,
        CohortImportStepRepository steps) {
}
