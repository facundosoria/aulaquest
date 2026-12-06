package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.SectionAvailabilityReplayResponseDto;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionAvailabilityReplayService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Administrative endpoint to trigger backfill or replay
 * of section availability windows downstream.
 */
@RestController
@RequestMapping("/admin/section-availabilities/replay")
@SuppressWarnings("PMD.CommentSize")
public class SectionAvailabilityReplayController {

    /** Catalogue permission course.section-availabilities.replay. */
    private static final String AVAILABILITIES_REPLAY = "course.section-availabilities.replay";

    /** Backfill service that publishes active section availability windows. */
    private final SectionAvailabilityReplayService replayService;

    /**
     * @param service availability replay service
     */
    public SectionAvailabilityReplayController(SectionAvailabilityReplayService service) {
        this.replayService = service;
    }

    /**
     * Replays active section availability windows to Kafka.
     *
     * @param courseCohortId optional cohort filter to replay only one cohort
     * @return 200 OK with count of replayed section availability events
     */
    @PostMapping
    @RequirePermission(value = AVAILABILITIES_REPLAY, legacyRoles = {"ADMIN", "GESTOR"})
    public ResponseEntity<SectionAvailabilityReplayResponseDto> replay(
            @RequestParam(name = "courseCohortId", required = false) UUID courseCohortId) {
        int count = courseCohortId != null
                ? replayService.replayForCohort(courseCohortId)
                : replayService.replayActiveSectionAvailabilities();
        return ResponseEntity.ok(new SectionAvailabilityReplayResponseDto(count));
    }
}
