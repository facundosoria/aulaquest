package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CohortStudentRosterDto;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortRosterService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.UUID;

/** Agent-facing student roster. */
@Controller
public class CohortRosterApiController implements CohortRosterApi {

    /** Same permission as the participants list. */
    private static final String COHORT_READ = "course.cohort.read";

    /** Name and status of the students. */
    private final CohortRosterService rosterService;

    /**
     * Creates the controller.
     *
     * @param roster name and status of the students
     */
    public CohortRosterApiController(CohortRosterService roster) {
        this.rosterService = roster;
    }

    /** {@inheritDoc} Not open to service tokens: it exists for people and their agents. */
    @Override
    @RequirePermission(value = COHORT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<CohortStudentRosterDto> getCohortRoster(UUID courseCohortId) {
        return ResponseEntity.ok(rosterService.roster(courseCohortId));
    }
}
