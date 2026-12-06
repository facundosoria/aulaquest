package ar.edu.utn.frc.tup.p4.progress.builder;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Fluent Test Data Builder para crear instancias de {@link ChallengeEntity} y {@link ChallengeVersionEntity}.
 */
public final class ChallengeTestDataBuilder {

    private UUID id = UUID.randomUUID();
    private ChallengeType type = ChallengeType.THEORETICAL;
    private ChallengeStatus status = ChallengeStatus.PUBLISHED;
    private Integer currentVersion = 1;
    private Integer retries = 2;
    private CountedAttempt countedAttempt = CountedAttempt.BEST;
    private String title = "Desafio de Programacion";

    private ChallengeTestDataBuilder() {
    }

    /**
     * Inicia una nueva instancia del constructor fluido.
     *
     * @return nueva instancia de ChallengeTestDataBuilder
     */
    public static ChallengeTestDataBuilder aChallenge() {
        return new ChallengeTestDataBuilder();
    }

    public ChallengeTestDataBuilder withId(UUID id) {
        this.id = id;
        return this;
    }

    public ChallengeTestDataBuilder withType(ChallengeType type) {
        this.type = type;
        return this;
    }

    public ChallengeTestDataBuilder withStatus(ChallengeStatus status) {
        this.status = status;
        return this;
    }

    public ChallengeTestDataBuilder withCurrentVersion(Integer currentVersion) {
        this.currentVersion = currentVersion;
        return this;
    }

    public ChallengeTestDataBuilder withRetries(Integer retries) {
        this.retries = retries;
        return this;
    }

    public ChallengeTestDataBuilder withCountedAttempt(CountedAttempt countedAttempt) {
        this.countedAttempt = countedAttempt;
        return this;
    }

    public ChallengeTestDataBuilder withTitle(String title) {
        this.title = title;
        return this;
    }

    /**
     * Construye la entidad de desafio {@link ChallengeEntity}.
     *
     * @return entidad construida
     */
    public ChallengeEntity buildChallenge() {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .type(type)
                .status(status)
                .currentVersion(currentVersion)
                .createdAt(LocalDateTime.now())
                .createdBy(UUID.randomUUID())
                .build();
    }

    /**
     * Construye la version academica {@link ChallengeVersionEntity}.
     *
     * @return version construida
     */
    public ChallengeVersionEntity buildVersion() {
        return ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(id)
                .versionNumber(currentVersion != null ? currentVersion : 1)
                .title(title)
                .retries(retries)
                .countedAttempt(countedAttempt)
                .createdAt(LocalDateTime.now())
                .createdBy(UUID.randomUUID())
                .build();
    }
}
