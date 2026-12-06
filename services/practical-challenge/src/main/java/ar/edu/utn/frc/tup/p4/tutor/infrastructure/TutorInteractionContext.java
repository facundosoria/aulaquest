package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable snapshot of the safe command sent to the provider. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TutorInteractionContext {
    /** UUID text length. */
    private static final int ID_LENGTH = 36;
    /** Enum storage length. */
    private static final int ENUM_LENGTH = 64;
    /** Owning attempt. */
    @Column(name = "attempt_id", nullable = false, length = ID_LENGTH)
    private String attemptId;
    /** Trusted challenge. */
    @Column(name = "challenge_id", nullable = false, length = ID_LENGTH)
    private String challengeId;
    /** Trusted cohort, nullable for older attempts. */
    @Column(name = "course_cohort_id", length = ID_LENGTH)
    private String courseCohortId;
    /** Trusted learner. */
    @Column(name = "learner_id", nullable = false, length = ID_LENGTH)
    private String learnerId;
    /** Challenge modality at reservation time. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = ENUM_LENGTH)
    private ChallengeType modality;
    /** Derived risk actually sent; no invented policy. */
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = ENUM_LENGTH)
    private TutorRiskLevel riskLevel;
    /** Normalized question. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String content;
    /** Conversation sent on this request, never rewritten during replay. */
    @Column(name = "request_conversation_id", length = ID_LENGTH)
    private String conversationId;

    /**
     * Copies the trusted provider command.
     * @param command immutable safe context
     */
    public TutorInteractionContext(TutorMessageCommand command) {
        this.attemptId = command.attemptId();
        this.challengeId = command.challengeId();
        this.courseCohortId = command.courseCohortId();
        this.learnerId = command.learnerId();
        this.modality = command.modality();
        this.riskLevel = command.riskLevel();
        this.content = command.content();
        this.conversationId = command.conversationId();
    }

    /**
     * Reconstitutes the safe replay command with the optional language preference.
     * @param acceptLanguage preferred language header, or null
     * @return the safe replay command, without any private reference copy
     */
    public TutorMessageCommand command(String acceptLanguage) {
        return new TutorMessageCommand(attemptId, challengeId, courseCohortId, learnerId,
                modality, riskLevel, content, conversationId, null, acceptLanguage);
    }

    /** @return the safe replay command, without any private reference copy */
    public TutorMessageCommand command() {
        return command(null);
    }
}
