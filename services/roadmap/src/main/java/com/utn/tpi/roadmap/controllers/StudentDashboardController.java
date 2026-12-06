package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.StudentViewer;
import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.StudentXpTimeline;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.dashboard.StudentXpTimelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Production dashboard for a student, with ownership checks before reading XP. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Student dashboard")
@SuppressWarnings("PMD.CommentSize")
public class StudentDashboardController {
    /** Default local date window, matching the cohort timeline. */
    private static final int DEFAULT_WEEKS = 12;
    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Reads the bounded personal series. */
    private final StudentXpTimelineService timelines;
    /** Requires an active target enrollment, with the existing Courses fallback. */
    private final EnrollmentResolver enrollments;
    /** Teachers may only inspect their own cohorts. */
    private final CohortOwnershipClient ownership;
    /** Permission checks for the own timeline and for the staff one. */
    private final RoadmapAuthorizationService authorization;
    /** Derives the default range without the machine's timezone. */
    private final Clock clock;

    /** Returns weekly personal course XP in every application profile.
     * @param courseId cohort
     * @param studentId own student or a student in the staff actor's cohort
     * @param granularity only week is supported
     * @param from first inclusive date; defaults to twelve weeks before to
     * @param to last inclusive date; defaults to today in StudentZone.ID
     * @param authentication identity propagated by the Gateway
     * @return weekly net course XP and UTC generation time
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/xp-timeline")
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Personal weekly XP timeline", description = "Own student, platform staff or cohort owner. "
            + "Active target enrollment required. ISO weeks in StudentZone.ID; inclusive dates, at most 53 weeks. "
            + "Uses recorded_at and only XP counted in the course. Values are weekly deltas, including corrections, "
            + "not cumulative balances. Empty NO_DATA when there are no movements. No identities in the response.")
    public StudentXpTimeline timeline(@PathVariable UUID courseId, @PathVariable UUID studentId,
            @RequestParam(defaultValue = "week") String granularity,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            Authentication authentication) {
        UUID actor = (UUID) authentication.getPrincipal();
        if (StudentViewer.idOf(authentication, access).filter(studentId::equals).isPresent()) {
            authorization.requireStudentProgressRead();
        } else {
            authorization.requireDashboardRead();
        }
        if (!access.isPlatformStaff()
                && StudentViewer.idOf(authentication, access).filter(studentId::equals).isEmpty()
                && !ownership.isOwner(actor, courseId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseId);
        }
        enrollments.requireEnrolled(courseId, studentId);
        if (!"week".equals(granularity)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "timeline.granularity-unsupported");
        }
        LocalDate end = to == null ? LocalDate.now(clock.withZone(StudentZone.ID)) : to;
        LocalDate start = from == null ? end.minusWeeks(DEFAULT_WEEKS) : from;
        return timelines.timelineOf(courseId, studentId, start, end);
    }
}
