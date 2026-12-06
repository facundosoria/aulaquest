package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import lombok.extern.slf4j.Slf4j;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

/** Judges the provider answer and classifies the failures of a tutor exchange. */
@Slf4j
final class TutorInteractionFailures {

    private TutorInteractionFailures() {
    }

    static void validateResponse(TutorMessage response, String expectedConversationId) {
        if (response == null || blank(response.message()) || response.state() == null
                || blank(response.conversationId())
                || expectedConversationId != null && !expectedConversationId.equals(response.conversationId())) {
            throw new TutorProviderContractException("The tutor provider returned an invalid message");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    static void record(TutorInteractionEntity interaction, RuntimeException failure) {
        if (failure instanceof TutorReferenceInvalidException referenceFailure) {
            log.error("Tutor reference failure for attempt {}: {}", interaction.getContext().getAttemptId(),
                    referenceFailure.reason());
            interaction.fail(TutorInteractionOutcome.REFERENCE_INVALID, null);
        } else if (failure instanceof TutorDocumentSelectionInvalidException) {
            interaction.fail(TutorInteractionOutcome.SELECTION_INVALID, null);
        } else if (failure instanceof TutorUsageLimitReachedException quota) {
            interaction.fail(TutorInteractionOutcome.QUOTA_REJECTED, quota.retryAfter());
        } else if (failure instanceof TutorProviderContractException) {
            interaction.fail(TutorInteractionOutcome.INVALID_RESPONSE, null);
        } else if (timedOut(failure)) {
            interaction.fail(TutorInteractionOutcome.TIMED_OUT, null);
        } else if (failure instanceof TutorServiceUnavailableException) {
            interaction.fail(TutorInteractionOutcome.UNAVAILABLE, null);
        } else {
            interaction.fail(TutorInteractionOutcome.ERROR, null);
        }
    }

    private static boolean timedOut(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    static boolean uncertain(RuntimeException failure) {
        return failure instanceof TutorResultUncertainException || timedOut(failure);
    }
}
