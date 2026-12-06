package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.CohortRetestOverviewService;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.CohortRetestOverviewResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Retest state of all the practical challenges of a cohort, for the list of the cohort. It follows
 * {@code app.regrade.enabled}: off, the route does not exist. A cohort the caller does not teach and one of another
 * organization answer the same 404.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/cohorts/{cohortId}")
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortRetestController {

    /** Role that could do this before the permissions existed. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Use case of the overview. */
    private final CohortRetestOverviewService overview;

    /**
     * Reads the retest state of every challenge of the cohort.
     * @param cohortId the cohort
     * @param callerId the caller from the gateway
     * @return one row per challenge
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.read", legacyRoles = {PROFESSOR})
    @GetMapping("/retest-overview")
    public ResponseEntity<CohortRetestOverviewResponse> retestOverview(@PathVariable String cohortId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(CohortRetestOverviewResponse.from(overview.overview(cohortId, callerId)));
    }
}
