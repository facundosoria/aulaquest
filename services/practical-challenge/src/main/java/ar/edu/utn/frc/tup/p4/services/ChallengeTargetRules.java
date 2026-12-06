package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/**
 * Judges the fields that choose where a challenge is built — the language, the frontend and the web stack — against
 * the ones a published challenge was created with. A replay that changes one of them would otherwise be answered
 * with the stored challenge, built for another language or another stack, as if it were the one the caller asked
 * for. A field the request leaves out states nothing and is not compared, so a legacy caller keeps its answer; a
 * frontend the request does not name (or names as {@link FrontendKind#NONE}) states nothing either, because a
 * hand-off that never carried one keeps the stored challenge as it is.
 */
@SuppressWarnings("PMD.CommentSize")
final class ChallengeTargetRules {

    private ChallengeTargetRules() {
    }

    /**
     * Requires the language, frontend and stack the request states to be the stored ones.
     * @param stored the published challenge
     * @param request the replayed request
     * @throws CompositionException with COMPOSITION_CONFLICT when a stated field differs from the stored one
     */
    static void requireSameAsPublished(PracticalChallengeEntity stored, PracticalChallengeRequest request) {
        String storedLanguage = storedLanguage(stored);
        if (request.getLanguage() != null && storedLanguage != null
                && !namesLanguage(storedLanguage, request.getLanguage())) {
            throw conflict("language", storedLanguage, request.getLanguage());
        }
        FrontendKind storedFrontend = storedFrontend(stored);
        FrontendKind requestedFrontend = request.getFrontendKind();
        if (requestedFrontend != null && requestedFrontend != FrontendKind.NONE
                && requestedFrontend != storedFrontend) {
            throw conflict("frontend_kind", storedFrontend, requestedFrontend);
        }
        String requestedStack = blankToNull(request.getStackId());
        String storedStack = blankToNull(stored.getStackId());
        if (requestedStack != null && !requestedStack.equals(storedStack)) {
            throw conflict("stack_id", storedStack, requestedStack);
        }
    }

    private static String storedLanguage(PracticalChallengeEntity stored) {
        if (stored.getChallengeType() == null || stored.getChallengeType().getProfile() == null
                || stored.getChallengeType().getProfile().getLanguage() == null) {
            return null;
        }
        return stored.getChallengeType().getProfile().getLanguage().getName();
    }

    private static FrontendKind storedFrontend(PracticalChallengeEntity stored) {
        return stored.getChallengeType() == null ? null : stored.getChallengeType().getFrontendKind();
    }

    // An unreadable stored name never blocks a replay: the row predates the catalog and states nothing.
    private static boolean namesLanguage(String storedName, ProgrammingLanguage requested) {
        return ProgrammingLanguage.fromStoredName(storedName).map(language -> language == requested).orElse(true);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static CompositionException conflict(String field, Object stored, Object requested) {
        return new CompositionException(PracticalErrorCode.COMPOSITION_CONFLICT,
                "The challenge is already published with " + field + " " + stored + " and the replay names "
                        + requested + "; its composition cannot be replaced");
    }
}
