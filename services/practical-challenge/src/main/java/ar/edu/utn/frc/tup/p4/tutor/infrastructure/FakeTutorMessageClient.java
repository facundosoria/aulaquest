package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-process fake tutor provider. It keeps the integration boundary in place
 * for local execution while using the real tutor domain contract.
 */
@Component
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "fake", matchIfMissing = true)
public class FakeTutorMessageClient implements TutorMessageClient {

    /**
     * Fixed answer used while the real tutor provider is unavailable.
     */
    public static final String FAKE_RESPONSE = "The AI tutor is running in simulated mode. Your question was received.";

    /**
     * Fixed greeting used while the real tutor provider is unavailable.
     */
    public static final String FAKE_WELCOME = "Hi! The AI tutor is running in simulated mode.";

    /**
     * Default simulated interaction limit per conversation.
     */
    private static final int DEFAULT_MAX_INTERACTIONS = 3;

    /**
     * Fake provider logger. It records identifiers but never student content.
     */
    private static final Logger LOG = LoggerFactory.getLogger(FakeTutorMessageClient.class);

    /**
     * Maximum successful interactions accepted for one simulated session.
     */
    private final int maxInteractionsPerSession;

    /**
     * In-memory usage owned by the fake provider, never by the challenge domain.
     */
    private final ConcurrentMap<String, AtomicInteger> interactionsBySession = new ConcurrentHashMap<>();

    /**
     * Creates the fake provider with the default interaction allowance.
     */
    public FakeTutorMessageClient() {
        this(DEFAULT_MAX_INTERACTIONS);
    }

    /**
     * Creates the fake provider with its simulated per-session allowance.
     * @param configuredMaxInteractions maximum accepted interactions, including zero
     */
    @Autowired
    public FakeTutorMessageClient(
            @Value("${app.tutor.fake.max-interactions-per-session:3}") int configuredMaxInteractions) {
        if (configuredMaxInteractions < 0) {
            throw new IllegalArgumentException("Tutor fake interaction limit cannot be negative");
        }
        this.maxInteractionsPerSession = configuredMaxInteractions;
    }

    /**
     * Returns a deterministic-shape response without performing network I/O.
     * Message and code content are deliberately not logged.
     * @param command the validated tutor command
     * @return a simulated tutor message
     */
    @Override
    public TutorMessage sendMessage(TutorMessageCommand command) {
        String conversationId = command.conversationId() == null
                ? UUID.randomUUID().toString() : command.conversationId();
        reserveInteraction(conversationId);
        LOG.info("Fake tutor response created: attemptId={}, conversationId={}",
                command.attemptId(), conversationId);
        return new TutorMessage(FAKE_RESPONSE, TutorState.COMPLETED, conversationId);
    }

    /**
     * Opens a simulated conversation with a fixed greeting, without network I/O.
     * @param command the conversation context
     * @param idempotencyKey ignored by the simulation
     * @return a new conversation with the simulated welcome
     */
    @Override
    public TutorConversation createConversation(TutorConversationCommand command, UUID idempotencyKey) {
        String conversationId = UUID.randomUUID().toString();
        LOG.info("Fake tutor conversation created: challengeId={}, conversationId={}",
                command.challengeId(), conversationId);
        return new TutorConversation(conversationId, FAKE_WELCOME);
    }

    private void reserveInteraction(String sessionId) {
        AtomicInteger usedInteractions = interactionsBySession.computeIfAbsent(
                sessionId, ignored -> new AtomicInteger());
        while (true) {
            int used = usedInteractions.get();
            if (used >= maxInteractionsPerSession) {
                LOG.info("Fake tutor usage limit reached: sessionId={}, maxInteractions={}",
                        sessionId, maxInteractionsPerSession);
                throw new TutorUsageLimitReachedException();
            }
            if (usedInteractions.compareAndSet(used, used + 1)) {
                return;
            }
        }
    }
}
