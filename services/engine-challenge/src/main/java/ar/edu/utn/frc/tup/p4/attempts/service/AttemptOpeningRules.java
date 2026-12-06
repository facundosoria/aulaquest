package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Applies the opening rules a professor configures on a challenge (G09-HU44). */
@SuppressWarnings("PMD.CommentSize")
@Component
public class AttemptOpeningRules {
    /** Attempt persistence, used to find when the student last closed an attempt. */
    private final AttemptRepository attempts;
    /** Opt-in asynchronous opening policy. */
    private final AsyncProvisioningProperties asyncProvisioning;
    /** Courses AI client, used to verify cohort-level AI permissions. */
    private final CourseAiClient courseAiClient;
    /** Clock used to compare the current instant with the availability window.
     * Defaults to the system zone so an unconfigured instance keeps comparing
     * against the same wall clock it did before the gate read the bean. */
    private Clock clock = Clock.systemDefaultZone();

    /** Creates the rules with cohort AI permission check capability.
     * @param attemptRepository attempt persistence
     * @param asyncProperties asynchronous opening settings
     * @param aiClient Courses AI client
     */
    @Autowired
    public AttemptOpeningRules(
            AttemptRepository attemptRepository,
            AsyncProvisioningProperties asyncProperties,
            CourseAiClient aiClient) {
        attempts = attemptRepository;
        asyncProvisioning = asyncProperties;
        courseAiClient = aiClient;
    }

    /** Creates the rules without cohort AI permission checks.
     * @param attemptRepository attempt persistence
     * @param asyncProperties asynchronous opening settings
     */
    public AttemptOpeningRules(AttemptRepository attemptRepository, AsyncProvisioningProperties asyncProperties) {
        this(attemptRepository, asyncProperties, null);
    }

    /** Selects asynchronous opening for practical challenges, including relative timers.
     * The academic start and the relative deadline are decided only at activation, and the
     * activation command propagates that deadline to Tema 05 before the data plane opens.
     * @param type owning content service
     * @param timeLimitMinutes relative timer, null when unlimited
     * @return whether a new attempt uses asynchronous provisioning
     */
    public boolean useAsyncProvisioning(ChallengeType type, Integer timeLimitMinutes) {
        return asyncProvisioning.enabled() && type == ChallengeType.PRACTICAL;
    }

    /** Sets the application clock used for the availability window.
     * @param configuredClock application clock
     */
    @Autowired(required = false)
    public void setClock(Clock configuredClock) {
        if (configuredClock != null) {
            this.clock = configuredClock;
        }
    }

    /** Applies the opening rules, also refusing an LLM attempt the Roadmap node policy denies.
     * @param organizationId organization owning the records
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @param category requested attempt category
     * @param settings settings of the version the attempt would be pinned to
     * @param nodeAiAllowed effective node AI policy, or null when Roadmap does not report it
     */
    public void requireAllowed(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId,
            ChallengeCategory category, ChallengeSettings settings, Boolean nodeAiAllowed) {
        requireCategoryAllowed(category, settings, null, null, nodeAiAllowed);
        requireCooldown(organizationId, studentId, challengeId, courseId, settings);
    }

    /** Refuses an attempt type the challenge settings, course cohort or Roadmap node policy do not admit.
     * Roadmap reports {@code ai_allowed} as cohort AI AND node {@code uses_ai}, failing closed when it
     * cannot read Courses. The cohort is checked first so its denial keeps {@code COURSE_AI_DISABLED};
     * an explicit false from Roadmap then refuses with {@code NODE_AI_DISABLED}. A null policy keeps
     * the previous behavior for Roadmap environments that do not report the field yet.
     * @param category attempt category the opening would persist
     * @param settings settings of the version the attempt would be pinned to
     * @param courseId course cohort identity, or null to skip the cohort check
     * @param organizationId organization that owns the course cohort
     * @param nodeAiAllowed effective node AI policy, or null when Roadmap does not report it
     */
    public void requireCategoryAllowed(ChallengeCategory category, ChallengeSettings settings, UUID courseId,
            UUID organizationId, Boolean nodeAiAllowed) {
        if (category == ChallengeCategory.LLM) {
            if (!settings.llmAllowed()) {
                throw new AttemptCategoryNotAllowedException(category);
            }
            if (courseId != null && courseAiClient != null && !courseAiClient.isAiEnabled(courseId, organizationId)) {
                throw new AttemptCategoryNotAllowedException(
                        category, AttemptCategoryNotAllowedException.REASON_COURSE_AI_DISABLED);
            }
            if (Boolean.FALSE.equals(nodeAiAllowed)) {
                throw new AttemptCategoryNotAllowedException(
                        category, AttemptCategoryNotAllowedException.REASON_NODE_AI_DISABLED);
            }
        }
    }

    /** Refuses to open before the minimum wait since the student last closed an attempt.
     * The wait depends neither on the attempt type nor on the gate answer, so it is applied
     * before any remote call. Attempts the professor cancelled never start that wait.
     * @param organizationId organization owning the records
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @param settings settings of the version the attempt would be pinned to
     */
    public void requireCooldown(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId, ChallengeSettings settings) {
        if (settings.cooldownMinutes() > 0) {
            attempts.findLastClosedAtExcludingCancelled(organizationId, studentId, challengeId, courseId,
                    ClosureReason.CANCELLED.name()).ifPresent(closedAt -> {
                        LocalDateTime availableAt = closedAt.plusMinutes(settings.cooldownMinutes());
                        if (LocalDateTime.now(clock).isBefore(availableAt)) {
                            Instant availableInstant = availableAt.atZone(clock.getZone()).toInstant();
                            throw new AttemptCooldownActiveException(availableInstant);
                        }
                    });
        }
    }
}
