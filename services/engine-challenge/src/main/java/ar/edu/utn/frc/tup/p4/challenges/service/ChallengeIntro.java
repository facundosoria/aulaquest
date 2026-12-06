package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeIntroResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

/** What a student reads before an attempt; only published challenges. */
@SuppressWarnings("PMD.CommentSize")
public class ChallengeIntro {
    /** Organization-scoped challenge lookup. */
    private final ChallengeAccess access;
    /** Current academic version resolution. */
    private final AcademicVersions versions;
    /** Courses enrollment check; absent where Courses is not wired. */
    private final ObjectProvider<CourseAccessClient> courseAccess;
    /** Enables the student enrollment check once the Courses route is deployed. */
    private final boolean studentCourseCheckEnabled;

    /**
     * Creates the introduction reader.
     *
     * @param challengeAccess organization-scoped challenge lookup
     * @param versionResolver current version resolution
     * @param client Courses enrollment check, when Courses is wired
     * @param checkEnabled whether students must be enrolled in the course
     */
    public ChallengeIntro(ChallengeAccess challengeAccess, AcademicVersions versionResolver,
            ObjectProvider<CourseAccessClient> client,
            @Value("${app.progress.student-course-check.enabled:false}") boolean checkEnabled) {
        this.access = challengeAccess;
        this.versions = versionResolver;
        this.courseAccess = client;
        this.studentCourseCheckEnabled = checkEnabled;
    }

    /**
     * Reads a published challenge of the caller's organization.
     * The course only scopes the enrollment check.
     * @param courseId course the challenge is opened from
     * @param challengeId challenge identity
     * @param caller person with its organization
     * @param student whether the caller is checked as a student
     * @return the statement and the attempt rules
     */
    @Transactional(readOnly = true)
    public ChallengeIntroResponse intro(UUID courseId, UUID challengeId, CurrentUser caller, boolean student) {
        ChallengeEntity challenge = publishedFor(courseId, challengeId, caller, student);
        ChallengeVersionEntity version = versions.current(challenge);
        return new ChallengeIntroResponse(challengeId, version.getTitle(), version.getDescription(),
                challenge.getType().name(), version.getDifficulty().name(), version.getRetries(),
                version.getTimeLimitMinutes(), version.getDueDate(), version.getApprovalThreshold(),
                ChallengeSettings.defaults().thresholdInclusive(), positive(version.getXp()), positive(version.getCoins()),
                version.getItemsAllowed(), version.getLlmAllowed());
    }

    /**
     * Current version of a published challenge the caller may open, with the same checks as the
     * introduction, for the other reads a student makes before an attempt (#489).
     * @param courseId course the challenge is opened from
     * @param challengeId challenge identity
     * @param caller person with its organization
     * @param student whether the caller is checked as a student
     * @return the current academic version
     */
    @Transactional(readOnly = true)
    public ChallengeVersionEntity publishedVersion(UUID courseId, UUID challengeId, CurrentUser caller,
            boolean student) {
        return versions.current(publishedFor(courseId, challengeId, caller, student));
    }

    /**
     * Published challenge of the caller's organization, open to the caller in that course.
     * A draft, an archived challenge or one of another organization reads as missing.
     * @param courseId course the challenge is opened from
     * @param challengeId challenge identity
     * @param caller person with its organization
     * @param student whether the caller is checked as a student
     * @return the published challenge
     */
    private ChallengeEntity publishedFor(UUID courseId, UUID challengeId, CurrentUser caller, boolean student) {
        ChallengeEntity challenge = access.visible(challengeId, caller);
        if (challenge.getStatus() != ChallengeStatus.PUBLISHED) {
            throw new ChallengeNotFoundException(challengeId);
        }
        if (student && studentCourseCheckEnabled && !enrolled(caller, courseId)) {
            throw new CourseAccessDeniedException("Student is not enrolled in the requested course");
        }
        return challenge;
    }

    /**
     * Fails closed: without a Courses client nobody is enrolled.
     *
     * @param caller student to check, with its organization
     * @param courseId course the student opens the challenge from
     * @return whether Courses confirms the enrollment
     */
    private boolean enrolled(CurrentUser caller, UUID courseId) {
        CourseAccessClient client = courseAccess.getIfAvailable();
        return client != null && client.belongsToStudent(caller.id(), courseId, caller.organizationId());
    }

    private static Integer positive(Integer amount) {
        return amount != null && amount > 0 ? amount : null;
    }
}
