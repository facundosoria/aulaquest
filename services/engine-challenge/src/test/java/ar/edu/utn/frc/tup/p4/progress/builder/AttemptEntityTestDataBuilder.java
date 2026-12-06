package ar.edu.utn.frc.tup.p4.progress.builder;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Fluent Test Data Builder para crear instancias de {@link AttemptEntity} en pruebas unitarias y de integracion.
 */
public final class AttemptEntityTestDataBuilder {

    private UUID id = UUID.randomUUID();
    private UUID challengeId = UUID.randomUUID();
    private UUID challengeVersionId = UUID.randomUUID();
    private UUID studentId = UUID.randomUUID();
    private UUID courseCohortId = UUID.randomUUID();
    private Integer attemptNumber = 1;
    private Integer effectiveRetries = null;
    private ChallengeCategory category = ChallengeCategory.NORMAL;
    private AttemptStatus status = AttemptStatus.COMPLETED;
    private LocalDateTime startedAt = LocalDateTime.now().minusMinutes(30);
    private LocalDateTime completedAt = LocalDateTime.now();
    private LocalDateTime submittedAt = LocalDateTime.now();
    private Long resolutionDurationSeconds = 1800L;
    private Boolean isLate = false;
    private Boolean isMandatory = false;
    private Boolean countsTowardBudget = null;
    private String closureReason = null;

    private AttemptEntityTestDataBuilder() {
    }

    /**
     * Inicia una nueva instancia del constructor fluido.
     *
     * @return nueva instancia de AttemptEntityTestDataBuilder
     */
    public static AttemptEntityTestDataBuilder anAttempt() {
        return new AttemptEntityTestDataBuilder();
    }

    public AttemptEntityTestDataBuilder withId(UUID id) {
        this.id = id;
        return this;
    }

    public AttemptEntityTestDataBuilder withChallengeId(UUID challengeId) {
        this.challengeId = challengeId;
        return this;
    }

    public AttemptEntityTestDataBuilder withChallengeVersionId(UUID challengeVersionId) {
        this.challengeVersionId = challengeVersionId;
        return this;
    }

    public AttemptEntityTestDataBuilder withStudentId(UUID studentId) {
        this.studentId = studentId;
        return this;
    }

    public AttemptEntityTestDataBuilder withCourseCohortId(UUID courseCohortId) {
        this.courseCohortId = courseCohortId;
        return this;
    }

    public AttemptEntityTestDataBuilder withAttemptNumber(Integer attemptNumber) {
        this.attemptNumber = attemptNumber;
        return this;
    }

    public AttemptEntityTestDataBuilder withEffectiveRetries(Integer effectiveRetries) {
        this.effectiveRetries = effectiveRetries;
        return this;
    }

    public AttemptEntityTestDataBuilder withCategory(ChallengeCategory category) {
        this.category = category;
        return this;
    }

    public AttemptEntityTestDataBuilder withStatus(AttemptStatus status) {
        this.status = status;
        return this;
    }

    public AttemptEntityTestDataBuilder withStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
        return this;
    }

    public AttemptEntityTestDataBuilder withCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
        return this;
    }

    public AttemptEntityTestDataBuilder withSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
        return this;
    }

    public AttemptEntityTestDataBuilder withResolutionDurationSeconds(Long resolutionDurationSeconds) {
        this.resolutionDurationSeconds = resolutionDurationSeconds;
        return this;
    }

    public AttemptEntityTestDataBuilder withIsLate(Boolean isLate) {
        this.isLate = isLate;
        return this;
    }

    public AttemptEntityTestDataBuilder withIsMandatory(Boolean isMandatory) {
        this.isMandatory = isMandatory;
        return this;
    }

    public AttemptEntityTestDataBuilder withCountsTowardBudget(Boolean countsTowardBudget) {
        this.countsTowardBudget = countsTowardBudget;
        return this;
    }

    public AttemptEntityTestDataBuilder withClosureReason(String closureReason) {
        this.closureReason = closureReason;
        return this;
    }

    public AttemptEntityTestDataBuilder asStarted() {
        this.status = AttemptStatus.STARTED;
        this.completedAt = null;
        this.submittedAt = null;
        return this;
    }

    public AttemptEntityTestDataBuilder asSubmitted() {
        this.status = AttemptStatus.SUBMITTED;
        this.completedAt = null;
        return this;
    }

    public AttemptEntityTestDataBuilder asEvaluating() {
        this.status = AttemptStatus.EVALUATING;
        this.completedAt = null;
        return this;
    }

    public AttemptEntityTestDataBuilder asExpired() {
        this.status = AttemptStatus.FAILED;
        this.closureReason = "TIME_EXPIRED";
        return this;
    }

    public AttemptEntityTestDataBuilder asRecovery() {
        this.category = ChallengeCategory.RECOVERY;
        return this;
    }

    /**
     * Construye la entidad de intento configurada.
     *
     * @return entidad construida
     */
    public AttemptEntity build() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .challengeId(challengeId)
                .challengeVersionId(challengeVersionId)
                .studentId(studentId)
                .courseCohortId(courseCohortId)
                .attemptNumber(attemptNumber)
                .effectiveRetries(effectiveRetries)
                .category(category)
                .status(status)
                .startedAt(startedAt)
                .completedAt(completedAt)
                .submittedAt(submittedAt)
                .resolutionDurationSeconds(resolutionDurationSeconds)
                .isLate(isLate)
                .isMandatory(isMandatory)
                .countsTowardBudget(countsTowardBudget)
                .closureReason(closureReason)
                .build();
    }
}
