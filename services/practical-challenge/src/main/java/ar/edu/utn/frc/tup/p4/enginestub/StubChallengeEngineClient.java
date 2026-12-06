package ar.edu.utn.frc.tup.p4.enginestub;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * Temporary adapter of {@link ChallengeEngineClient}: it persists what it
 * receives (challengeId, title, difficulty) in
 * {@link StubEngineChallengeEntity}. Unlike other stubs in this package,
 * it disappears entirely when the real Engine is integrated - there was
 * never a real outbound call in between that an HTTP client could
 * replace.
 */
@Component
@RequiredArgsConstructor
public class StubChallengeEngineClient implements ChallengeEngineClient {

    /**
     * Stub repository of Engine.
     */
    private final StubEngineChallengeJpaRepository repository;

    /**
     * {@inheritDoc}
     */
    @Override
    public void registerReceivedChallenge(String challengeId, String title, Difficulty difficulty) {
        repository.save(StubEngineChallengeEntity.builder()
                .id(challengeId)
                .title(title)
                .difficulty(difficulty)
                .build());
    }
}
