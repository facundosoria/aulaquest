package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StreakProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assembles the current daily goal and streak progress of a student without writing anything.
 *
 * <p>The counters come from the snapshot frozen when the student's latest graded attempt closed,
 * while today's passed challenges and claims are read live so a late closure is not needed to see
 * the current day. Membership is validated before any progress read.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class StreakProgressQueries {

    /** Counters used when the student has no stored streak snapshot. */
    private static final StreakCounters NO_COUNTERS = new StreakCounters(0, 0, 0, 0, 0);

    /** Courses membership validation. */
    private final CourseAccessClient courseAccess;

    /** Cached cohort streak settings. */
    private final CourseStreakSettingsProvider settingsProvider;

    /** Bounded latest-snapshot lookup and today's distinct passed-challenge aggregate. */
    private final AttemptRepository attempts;

    /** Stored daily claims. */
    private final StudentStreakClaimRepository claims;

    /** Read-only access to the stored streak snapshot. */
    private final StreakService streakService;

    /** Clock whose zone matches the stored attempt timestamps. */
    private final Clock clock;

    /** Whether student enrollment must be confirmed, the same switch the other progress reads honor. */
    private final boolean studentCourseCheckEnabled;

    /**
     * Creates the streak progress query.
     *
     * @param providedCourseAccess Courses membership validation
     * @param providedSettingsProvider cached cohort streak settings
     * @param providedAttempts latest snapshot and daily pass queries
     * @param providedClaims stored daily claims
     * @param providedStreakService read-only access to the stored streak snapshot
     * @param providedClock clock whose zone matches the stored attempt timestamps
     * @param providedStudentCourseCheckEnabled whether student enrollment must be confirmed; while disabled the
     *     unconfigured Courses enrollment route is not called, so the read does not fail closed with 503
     */
    public StreakProgressQueries(
            @Qualifier("readCourseAccessClient") CourseAccessClient providedCourseAccess,
            CourseStreakSettingsProvider providedSettingsProvider,
            AttemptRepository providedAttempts,
            StudentStreakClaimRepository providedClaims,
            StreakService providedStreakService,
            Clock providedClock,
            @Value("${app.progress.student-course-check.enabled:false}") boolean providedStudentCourseCheckEnabled) {
        this.courseAccess = providedCourseAccess;
        this.settingsProvider = providedSettingsProvider;
        this.attempts = providedAttempts;
        this.claims = providedClaims;
        this.streakService = providedStreakService;
        this.clock = providedClock;
        this.studentCourseCheckEnabled = providedStudentCourseCheckEnabled;
    }

    /**
     * Reads the current streak progress of a student in a course cohort.
     *
     * @param organizationId caller's organization from the gateway
     * @param courseId course cohort identifier
     * @param studentId student identifier
     * @return current daily goal and streak progress
     */
    @Transactional(readOnly = true)
    public StreakProgressResponse getStreakProgress(UUID organizationId, UUID courseId, UUID studentId) {
        requireMember(organizationId, courseId, studentId);

        StreakSettings settings = settingsProvider.settingsFor(courseId, organizationId);
        LocalDate today = LocalDate.now(clock.withZone(settings.timezone()));
        StreakCounters counters = attempts.findLatestStreakSnapshotAttempt(courseId, studentId)
                .map(id -> streakService.storedCountersOf(List.of(id)).getOrDefault(id, NO_COUNTERS))
                .orElse(NO_COUNTERS);
        LocalDateTime start = LocalDateTime.ofInstant(
                today.atStartOfDay(settings.timezone()).toInstant(), clock.getZone());
        LocalDateTime end = LocalDateTime.ofInstant(
                today.plusDays(1).atStartOfDay(settings.timezone()).toInstant(), clock.getZone());
        int passedToday = attempts.countDistinctPassedChallengesForStreaks(courseId, studentId, start, end);
        boolean goalClaimed = claimExists(courseId, studentId, StreakRewards.TYPE_DAILY_GOAL, today);
        boolean dailyClaimed = claimExists(courseId, studentId, StreakRewards.TYPE_DAILY_STREAK, today);

        return new StreakProgressResponse(
                dailyGoal(settings, passedToday, goalClaimed),
                daily(settings, counters, dailyClaimed),
                challenges(settings, counters));
    }

    private void requireMember(UUID organizationId, UUID courseId, UUID studentId) {
        if (!courseAccess.belongsToOrganization(courseId, organizationId)) {
            throw new CourseNotFoundException("Course does not exist in the requester's organization");
        }
        if (studentCourseCheckEnabled && !courseAccess.belongsToStudent(studentId, courseId, organizationId)) {
            throw new CourseAccessDeniedException("Student is not enrolled in the requested course");
        }
    }

    private boolean claimExists(UUID courseId, UUID studentId, String type, LocalDate today) {
        return claims.findByCourseCohortIdAndUserIdAndTypeAndClaimDate(courseId, studentId, type, today).isPresent();
    }

    private static StreakProgressResponse.DailyGoal dailyGoal(
            StreakSettings settings, int passedToday, boolean claimedToday) {
        StreakSettings.DailyGoal goal = settings.dailyGoal();
        return new StreakProgressResponse.DailyGoal(
                goal.enabled(), passedToday, goal.targetChallenges(), claimedToday,
                goal.bonusXp(), goal.bonusCoins());
    }

    private static StreakProgressResponse.Daily daily(
            StreakSettings settings, StreakCounters counters, boolean claimedToday) {
        StreakSettings.DailyStreak daily = settings.dailyStreak();
        int nextBoost = daily.enabled()
                ? nextBoostAt(counters.dailyStreakDays(), daily.boostEveryDays(),
                        daily.boostStepPercent(), daily.boostMaxPercent(), counters.dailyBoostPercent())
                : 0;
        return new StreakProgressResponse.Daily(
                daily.enabled(), daily.dayRule().name(), counters.dailyStreakDays(), daily.minDays(),
                claimedToday, counters.dailyBoostPercent(), nextBoost, daily.bonusXp(), daily.bonusCoins());
    }

    private static StreakProgressResponse.Challenges challenges(
            StreakSettings settings, StreakCounters counters) {
        StreakSettings.ChallengeStreak challenge = settings.challengeStreak();
        int nextBoost = challenge.enabled()
                ? nextBoostAt(counters.challengeStreakCount(), challenge.boostEveryChallenges(),
                        challenge.boostStepPercent(), challenge.boostMaxPercent(),
                        counters.challengeBoostPercent())
                : 0;
        return new StreakProgressResponse.Challenges(
                challenge.enabled(), counters.challengeStreakCount(), challenge.minChallenges(),
                counters.challengeBoostPercent(), nextBoost, challenge.bonusXp(), challenge.bonusCoins());
    }

    private static int nextBoostAt(int length, int every, int stepPercent, int maxPercent, int currentBoostPercent) {
        if (every < 1 || stepPercent <= 0 || maxPercent <= 0 || currentBoostPercent >= maxPercent) {
            return 0;
        }
        int nextLength = ((length / every) + 1) * every;
        int nextPercent = Math.min(maxPercent, (nextLength / every) * stepPercent);
        if (nextPercent <= currentBoostPercent) {
            return 0;
        }
        return nextLength;
    }
}
