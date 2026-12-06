package ar.edu.utn.frc.tup.p4.enginestub;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Table owned by the stub: it "remembers" what
 * {@link StubChallengeEngineClient} received when creating a challenge,
 * so that G05 can keep displaying title/difficulty without duplicating
 * them in its own domain model. Temporary: it disappears together with
 * the rest of the {@code enginestub} package when the real Engine is
 * integrated.
 */
@Entity
@Table(name = "stub_engine_challenges")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class StubEngineChallengeEntity {

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Challenge identifier (the same {@code challengeId} that Engine
     * generated).
     */
    @Id
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String id;

    /**
     * Challenge title as decided by Engine.
     */
    @Column(nullable = false)
    private String title;

    /**
     * Challenge difficulty as decided by Engine.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Difficulty difficulty;
}
