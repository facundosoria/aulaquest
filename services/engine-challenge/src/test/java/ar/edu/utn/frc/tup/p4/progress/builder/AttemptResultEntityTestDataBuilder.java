package ar.edu.utn.frc.tup.p4.progress.builder;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Fluent Test Data Builder para crear instancias de {@link AttemptResultEntity}.
 */
public final class AttemptResultEntityTestDataBuilder {

    private UUID id = UUID.randomUUID();
    private UUID attemptId = UUID.randomUUID();
    private AcademicResultStatus status = AcademicResultStatus.PASSED;
    private BigDecimal score = new BigDecimal("80.00");
    private LocalDateTime createdAt = LocalDateTime.now();
    private UUID createdBy = UUID.randomUUID();

    private AttemptResultEntityTestDataBuilder() {
    }

    /**
     * Inicia una nueva instancia del constructor fluido.
     *
     * @return nueva instancia de AttemptResultEntityTestDataBuilder
     */
    public static AttemptResultEntityTestDataBuilder anAttemptResult() {
        return new AttemptResultEntityTestDataBuilder();
    }

    public AttemptResultEntityTestDataBuilder withId(UUID id) {
        this.id = id;
        return this;
    }

    public AttemptResultEntityTestDataBuilder withAttemptId(UUID attemptId) {
        this.attemptId = attemptId;
        return this;
    }

    public AttemptResultEntityTestDataBuilder withStatus(AcademicResultStatus status) {
        this.status = status;
        return this;
    }

    public AttemptResultEntityTestDataBuilder withScore(BigDecimal score) {
        this.score = score;
        return this;
    }

    public AttemptResultEntityTestDataBuilder withScore(String score) {
        this.score = score != null ? new BigDecimal(score) : null;
        return this;
    }

    public AttemptResultEntityTestDataBuilder asPassed(String score) {
        this.status = AcademicResultStatus.PASSED;
        this.score = new BigDecimal(score);
        return this;
    }

    public AttemptResultEntityTestDataBuilder asFailed(String score) {
        this.status = AcademicResultStatus.FAILED;
        this.score = new BigDecimal(score);
        return this;
    }

    /**
     * Construye la entidad de resultado de intento.
     *
     * @return entidad construida
     */
    public AttemptResultEntity build() {
        return AttemptResultEntity.builder()
                .id(id)
                .attemptId(attemptId)
                .status(status)
                .score(score)
                .createdAt(createdAt)
                .createdBy(createdBy)
                .build();
    }
}
