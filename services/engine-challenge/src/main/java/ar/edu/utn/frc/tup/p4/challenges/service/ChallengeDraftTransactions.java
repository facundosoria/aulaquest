package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persists a new draft and its initial version atomically. */
@Service
@RequiredArgsConstructor
public class ChallengeDraftTransactions {
    /** Challenge aggregate repository. */
    private final ChallengeRepository challenges;
    /** Initial academic-version writer. */
    private final AcademicVersions versions;

    /** Persists a draft after non-transactional authoring preflight has succeeded.
     * @param author authenticated author
     * @param organizationId organization the draft joins
     * @param type validated challenge type
     * @param definition validated initial academic definition
     * @param createdAt creation time
     * @param courseCohortId canonical course cohort identifier, or null when only the author owns the draft
     * @param autoPublish whether content confirmation and the opening sweep may publish the draft
     * @return saved draft
     */
    @Transactional
    @SuppressWarnings("PMD.CommentSize")
    public ChallengeResponse create(UUID author, UUID organizationId, ChallengeType type,
            AcademicDefinition definition, LocalDateTime createdAt, String courseCohortId,
            boolean autoPublish) {
        return save(draft(author, organizationId, type, createdAt, courseCohortId, autoPublish), definition);
    }

    /** Persists a draft marked as the IDE tutorial (immutable, never grants rewards).
     * @param author authenticated author
     * @param organizationId organization the draft joins
     * @param type validated challenge type
     * @param definition validated initial academic definition
     * @param createdAt creation time
     * @param courseCohortId canonical course cohort identifier, or null when only the author owns the draft
     * @param autoPublish whether content confirmation and the opening sweep may publish the draft
     * @return saved draft
     */
    @Transactional
    @SuppressWarnings("PMD.CommentSize")
    public ChallengeResponse createTutorial(UUID author, UUID organizationId, ChallengeType type,
            AcademicDefinition definition, LocalDateTime createdAt, String courseCohortId,
            boolean autoPublish) {
        return save(draft(author, organizationId, type, createdAt, courseCohortId, autoPublish).ideTutorial(true),
                definition);
    }

    private static ChallengeEntity.ChallengeEntityBuilder draft(UUID author, UUID organizationId, ChallengeType type,
            LocalDateTime createdAt, String courseCohortId, boolean autoPublish) {
        return ChallengeEntity.builder().id(UUID.randomUUID())
                .organizationId(organizationId).authorId(author).courseCohortId(courseCohortId).type(type)
                .status(ChallengeStatus.DRAFT).currentVersion(1).createdBy(author).createdAt(createdAt)
                .autoPublish(autoPublish);
    }

    private ChallengeResponse save(ChallengeEntity.ChallengeEntityBuilder builder, AcademicDefinition definition) {
        ChallengeEntity challenge = builder.build();
        challenges.save(challenge);
        return ChallengeViews.challenge(challenge, versions.initial(challenge.getId(), definition,
                challenge.getAuthorId(), challenge.getCreatedAt()));
    }
}
