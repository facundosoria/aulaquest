package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.sql.git.SqlAnswerPath;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitAnswersFeature;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;
import java.util.UUID;

/**
 * Read-only preflight a trusted peer microservice uses before opening a new
 * practical attempt. It answers whether the student has the Git account the
 * authorized challenge mode requires, without writing, reserving or touching
 * the Git provider.
 */
@RestController
@RequestMapping("${app.api.private-path}/internal/students")
@SuppressWarnings("PMD.CommentSize")
public class StudentGitEligibilityController {

    /** Resolver of the persistent challenge under the requested course. */
    private final PracticalChallengeJpaRepository challenges;

    /** Resolver of the course Git provider. */
    private final CourseGitConfigPort courseGitConfigs;

    /** Resolver of the authoritative student Git author identity. */
    private final StudentIdentityProvider studentIdentities;

    /** Switch of the SQL answers kept in the student repository. */
    private final SqlGitAnswersFeature sqlGitAnswers;

    /** Grading versions already pinned for the challenge. */
    private final InlineGradingVersionJpaRepository gradingVersions;

    /** Reader of the answer key of a pinned grading version. */
    private final InlineGradingVersionService gradingVersionService;

    /**
     * Creates the preflight controller.
     * @param challengeRepository resolver of the persistent challenge
     * @param courseGitConfigPort resolver of the course Git provider
     * @param studentIdentityProvider authoritative student Git identity, selected
     *        by bean name because more than one identity provider can be registered
     * @param sqlGitAnswersFeature switch of the SQL answers kept in the repository
     * @param gradingVersionRepository grading versions already pinned for the challenge
     * @param gradingVersionReader reader of the answer key of a pinned version
     */
    public StudentGitEligibilityController(PracticalChallengeJpaRepository challengeRepository,
            CourseGitConfigPort courseGitConfigPort,
            @Qualifier("studentIdentityProvider") StudentIdentityProvider studentIdentityProvider,
            SqlGitAnswersFeature sqlGitAnswersFeature,
            InlineGradingVersionJpaRepository gradingVersionRepository,
            InlineGradingVersionService gradingVersionReader) {
        this.challenges = challengeRepository;
        this.courseGitConfigs = courseGitConfigPort;
        this.studentIdentities = studentIdentityProvider;
        this.sqlGitAnswers = sqlGitAnswersFeature;
        this.gradingVersions = gradingVersionRepository;
        this.gradingVersionService = gradingVersionReader;
    }

    /**
     * Confirms the student can open a new attempt of the authorized challenge.
     * Workspace attempts require the course provider Git account; inline
     * attempts that are not answered in Git do not.
     * @param studentId the authenticated student id
     * @param courseId the course or cohort of the opening context
     * @param challengeId the practical challenge being opened
     * @param organizationId the trusted organization of the service caller
     * @return 204 No Content when the opening is eligible
     */
    @Operation(
            summary = "Check student Git eligibility for a practical opening",
            description = "Read-only preflight consumed by the Motor before a new attempt, workspace, "
                    + "repository or resource effect. Answers 204 when the student has the Git account the "
                    + "authorized challenge mode requires or the mode is an inline one not answered in Git, "
                    + "422 when the Git account is missing or incomplete, 503 when the identity dependency "
                    + "fails and 404 for an unknown or foreign challenge/course.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "The student can open the attempt"),
            @ApiResponse(responseCode = "400", description = "The student, course or challenge id is malformed"),
            @ApiResponse(responseCode = "404", description = "The challenge or course is unknown or foreign"),
            @ApiResponse(responseCode = "422", description = "The student has no complete Git account"),
            @ApiResponse(responseCode = "503", description = "The identity or course dependency is unavailable")
    })
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.git-authoring-eligibility.read')")
    @RequirePermission(value = "practical-challenge.git-authorization.read",
            serviceScopes = {"practical-challenge.git-authoring-eligibility.read"})
    @GetMapping("/{student_id}/git-workspace-eligibility")
    public ResponseEntity<Void> eligibility(@PathVariable("student_id") UUID studentId,
            @RequestParam("course_id") UUID courseId,
            @RequestParam("practical_challenge_id") UUID challengeId,
            @RequestHeader(IdentityHeaders.ORGANIZATION_ID) UUID organizationId) {
        String courseKey = courseId.toString();
        PracticalChallengeEntity challenge = challenges.findByIdWithType(challengeId.toString())
                .filter(candidate -> Objects.equals(candidate.getOrganizationId(), organizationId))
                .filter(candidate -> Objects.equals(candidate.getCourseId(), courseKey)
                        || Objects.equals(candidate.getCourseCohortId(), courseKey))
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId.toString()));
        if (!requiresGitWorkspace(challenge)) {
            return ResponseEntity.noContent().build();
        }
        GitCourseConfig courseConfig = courseGitConfigs.findByCohortId(courseKey, organizationId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of the authorized course is not configured"));
        studentIdentities.studentIdentityFor(studentId.toString(), organizationId)
                .requireConfiguredFor(courseConfig.providerType());
        return ResponseEntity.noContent().build();
    }

    /**
     * Applies the same mode predicate as the attempt creation: a workspace
     * challenge always needs the repository identity; an inline one only when
     * it is SQL and the answer lives in Git. An unknown SQL answer path fails
     * closed instead of assuming the inline mode.
     * @param challenge the authorized challenge
     * @return true when the opening creates a student repository
     */
    private boolean requiresGitWorkspace(PracticalChallengeEntity challenge) {
        ChallengeType inlineType = InlineAttemptService.inlineTypeOf(challenge);
        if (inlineType == null) {
            return true;
        }
        if (inlineType != ChallengeType.SQL_QUERY || !sqlGitAnswers.isEnabled()) {
            return false;
        }
        return challenge.getVersionCommitSha() == null
                || gradingVersions.findByPracticalChallengeIdAndTemplateCommitSha(
                        challenge.getId(), challenge.getVersionCommitSha())
                .map(version -> SqlAnswerPath.isDeclared(gradingVersionService.answerKey(version)))
                .orElse(true);
    }
}
