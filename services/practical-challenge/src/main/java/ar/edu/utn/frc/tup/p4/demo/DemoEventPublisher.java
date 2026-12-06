package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PracticalContentPersistedPayload;

import lombok.extern.slf4j.Slf4j;

/**
 * Event publisher of the demo mode: it only logs what would have gone to the
 * platform bus (the channel to Motor), so nothing is ever published to Kafka.
 * It extends the real publisher only so it can replace it wherever it is
 * injected; it never touches the parent's Kafka state.
 */
@Slf4j
public final class DemoEventPublisher extends EventPublisher {

    /**
     * Creates the no-op publisher.
     */
    public DemoEventPublisher() {
        super(null, null, null, null);
    }

    @Override
    public void publishPracticalContentPersisted(PracticalContentPersistedPayload payload) {
        log.info("[demo] PracticalContentPersisted not published: challenge {}", payload.getChallengeId());
    }

    @Override
    public void publishAttemptFinalized(AttemptFinalizedPayload payload) {
        log.info("[demo] AttemptFinalized not published: attempt {}", payload.getAttemptId());
    }

    @Override
    public void publishChallengeCorrected(ChallengeCorrectedPayload payload) {
        log.info("[demo] ChallengeCorrected not published: attempt {}", payload.attemptId());
    }
}
