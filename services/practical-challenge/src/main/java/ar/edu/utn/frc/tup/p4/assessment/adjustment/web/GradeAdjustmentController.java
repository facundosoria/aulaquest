package ar.edu.utn.frc.tup.p4.assessment.adjustment.web;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriterionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.DimensionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.CreateGradeAdjustmentRequest;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.GradeAdjustmentListResponse;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.GradeAdjustmentResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Parameter;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Grade adjustments of an attempt, confirmed by an assigned professor.
 *
 * <p>The same policy that authorizes the code review authorizes this endpoint: only a professor
 * with an active teaching assignment in the attempt cohort reads or confirms a grade. Every
 * confirmed adjustment is queued for the Motor.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/grade-adjustments")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentController {

    /** Use case of the grade adjustments. */
    private final AttemptGradeAdjustmentService adjustments;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /** Refuses the adjustments of a closed course. */
    private final ClosedCourseGuard closedCourse;

    /**
     * Reads the current grade of the attempt and its adjustments, newest first.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the grade and its history
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.grade-adjustment.read", legacyRoles = {"PROFESSOR"})
    @GetMapping
    public ResponseEntity<GradeAdjustmentListResponse> readGrade(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(GradeAdjustmentListResponse.from(adjustments.view(attemptId)));
    }

    /**
     * Confirms a new grade for the attempt, appending the next revision.
     * @param attemptId the attempt
     * @param request the new grade, the reason and the optional cited code review
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the stored adjustment
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.grade-adjustment.write", legacyRoles = {"PROFESSOR"})
    @PostMapping
    public ResponseEntity<GradeAdjustmentResponse> adjust(@PathVariable String attemptId,
            @RequestBody CreateGradeAdjustmentRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        closedCourse.assertOpen(authorize(attemptId, callerId, authentication).getCourseCohortId());
        GradeAdjustment adjustment = request.criteria() != null || request.dimensions() != null
                ? adjustments.adjustCriteria(attemptId, callerId, toCriteriaCommand(request))
                : adjustments.adjust(attemptId, callerId, new AdjustCommand(request.quality(), request.reason(),
                        request.codeReviewId(), Boolean.TRUE.equals(request.minimumsWaived())));
        return ResponseEntity.status(HttpStatus.CREATED).body(GradeAdjustmentResponse.from(adjustment));
    }

    private static CriteriaCommand toCriteriaCommand(CreateGradeAdjustmentRequest request) {
        List<CriterionScoreEdit> criteria = request.criteria() == null ? null
                : request.criteria().stream()
                        .map(edit -> edit == null ? null : new CriterionScoreEdit(edit.criterionId(), edit.score()))
                        .toList();
        List<DimensionScoreEdit> dimensions = request.dimensions() == null ? null
                : request.dimensions().stream()
                        .map(edit -> edit == null ? null : new DimensionScoreEdit(edit.dimension(), edit.score()))
                        .toList();
        return new CriteriaCommand(request.quality(), criteria, dimensions, request.reason(),
                request.codeReviewId(), Boolean.TRUE.equals(request.minimumsWaived()), request.expectedRevision());
    }

    private AttemptEntity authorize(String attemptId, String callerId, Authentication authentication) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            throw new AssessmentAccessDeniedException();
        }
        return attempt;
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}
