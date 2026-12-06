package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives the evaluator a fixed time to answer and applies the fail-closed policy when it does not.
 *
 * <p>The HTTP thread never waits longer than the budget. When the evaluator is too slow, or fails (a
 * 5xx of the real one is an exception here), the verdict is {@link ModerationVerdict#DEFERRED}: the
 * message is kept, as pending, and is not delivered until somebody evaluates it again. Nothing is
 * delivered without having been evaluated, and nothing is lost. A slow evaluation is cancelled.</p>
 *
 * <p>The text is never logged, only the id of the message.</p>
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.DoNotUseThreads"})
public final class TimeboxedModeration implements ModerationPort, AutoCloseable {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TimeboxedModeration.class);

    /** The evaluator. */
    private final ModerationPort evaluator;

    /** How long the evaluator has to answer. */
    private final Duration budget;

    /** Runs the evaluations, one virtual thread each, so a stuck evaluator costs no pool. */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * Creates the decorator.
     *
     * @param moderationPort the evaluator.
     * @param timeBudget how long it has to answer.
     */
    public TimeboxedModeration(final ModerationPort moderationPort, final Duration timeBudget) {
        this.evaluator = moderationPort;
        this.budget = timeBudget;
    }

    @Override
    public ModerationVerdict moderate(final UUID messageId, final String content, final ThreadContext context) {
        return executeWithBudget(messageId, () -> evaluator.moderate(messageId, content, context));
    }

    @Override
    public ModerationVerdict moderate(
            final UUID messageId,
            final UUID courseCohortId,
            final UUID senderId,
            final String content,
            final ThreadContext context) {
        return executeWithBudget(messageId, () -> {
            final ModerationVerdict verdict = evaluator.moderate(
                    messageId, courseCohortId, senderId, content, context);
            if (verdict != null) {
                return verdict;
            }
            return evaluator.moderate(messageId, content, context);
        });
    }

    private ModerationVerdict executeWithBudget(
            final UUID messageId,
            final java.util.concurrent.Callable<ModerationVerdict> task) {
        final Future<ModerationVerdict> evaluation = executor.submit(task);
        try {
            final ModerationVerdict verdict = evaluation.get(budget.toMillis(), TimeUnit.MILLISECONDS);
            return verdict == null ? ModerationVerdict.DEFERRED : verdict;
        } catch (TimeoutException late) {
            evaluation.cancel(true);
            LOGGER.warn("Moderation of message {} did not answer in {} ms; deferred", messageId,
                    budget.toMillis());
        } catch (ExecutionException failed) {
            LOGGER.warn("Moderation of message {} failed; deferred", messageId, failed.getCause());
        } catch (InterruptedException interrupted) {
            evaluation.cancel(true);
            Thread.currentThread().interrupt();
            LOGGER.warn("Moderation of message {} was interrupted; deferred", messageId);
        }
        return ModerationVerdict.DEFERRED;
    }

    @Override
    public void persistPendingIncident(final UUID messageId) {
        evaluator.persistPendingIncident(messageId);
    }

    @Override
    public com.utn.socialnotifications.chat.moderation.model.ModerationSeverity lastSeverity(final UUID messageId) {
        return evaluator.lastSeverity(messageId);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
