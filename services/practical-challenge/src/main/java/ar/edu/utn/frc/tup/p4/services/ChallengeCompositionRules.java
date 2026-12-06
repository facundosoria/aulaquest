package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.Objects;
import java.util.Optional;

/**
 * Rules for the execution composition a challenge is published with: a version and, for standalone
 * JavaScript only, whether it executes as BACKEND or FRONTEND. The language and the frontend kind
 * keep their existing representation; this class only validates the new, additive pair.
 *
 * <p>A request that sends neither field keeps the legacy shape: nothing is stored and nothing is
 * assumed. Once a challenge is published its composition is frozen, so a replay that names a different
 * one is a conflict and never an overwrite.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChallengeCompositionRules {

    /** The only composition version this service knows. */
    public static final int CURRENT_VERSION = 1;

    private ChallengeCompositionRules() {
    }

    /**
     * Tells whether a pair is standalone JavaScript, the only composition that declares a function.
     * @param language the challenge language
     * @param frontendKind the paired frontend
     * @return true for JavaScript with no frontend
     */
    public static boolean isStandaloneJavaScript(ProgrammingLanguage language, FrontendKind frontendKind) {
        return language == ProgrammingLanguage.JAVASCRIPT && (frontendKind == null || frontendKind == FrontendKind.NONE);
    }

    /**
     * Checks the composition of a creation request against its language and frontend.
     * @param request the creation request, with its language already resolved
     * @param frontendKind the frontend of the request, never null
     * @throws CompositionException if the version is unknown, the function lacks its version, a standalone
     *         JavaScript challenge that runs (not a type that never runs) omits its function or any other
     *         challenge declares one, or a bug hunting or
     *         code completion challenge declares a persistence
     */
    public static void validate(PracticalChallengeRequest request, FrontendKind frontendKind) {
        Integer version = request.getCompositionVersion();
        if (version == null) {
            if (request.getExecutionFunction() != null || request.getPersistenceKind() != null) {
                throw new CompositionException(PracticalErrorCode.COMPOSITION_VERSION_REQUIRED,
                        "execution_function and persistence_kind need composition_version " + CURRENT_VERSION);
            }
            return;
        }
        if (version != CURRENT_VERSION) {
            throw new CompositionException(PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED,
                    "composition_version " + version + " is not supported; supported: " + CURRENT_VERSION);
        }
        requirePersistenceApplies(request);
        requireFunctionApplies(request, frontendKind);
    }

    // The code inline reason leads, so a bug hunting challenge in JavaScript is told why, not "Java only".
    private static void requirePersistenceApplies(PracticalChallengeRequest request) {
        if (request.getPersistenceKind() == null) {
            return;
        }
        persistenceProblem(request.getType()).ifPresent(reason -> {
            throw new CompositionException(PracticalErrorCode.PERSISTENCE_KIND_NOT_APPLICABLE, reason);
        });
        if (request.getLanguage() != ProgrammingLanguage.JAVA) {
            throw new CompositionException(PracticalErrorCode.PERSISTENCE_KIND_NOT_APPLICABLE,
                    "persistence_kind applies to Java challenges only");
        }
    }

    // A type that never runs has no function to declare, even when it is written in standalone JavaScript.
    private static void requireFunctionApplies(PracticalChallengeRequest request, FrontendKind frontendKind) {
        ExecutionFunction function = request.getExecutionFunction();
        boolean runs = !ChallengeType.isNeverRun(request.getType());
        if (runs && isStandaloneJavaScript(request.getLanguage(), frontendKind)) {
            if (function == null) {
                throw new CompositionException(PracticalErrorCode.EXECUTION_FUNCTION_REQUIRED,
                        "A standalone JavaScript challenge needs execution_function BACKEND or FRONTEND");
            }
        } else if (function != null) {
            throw new CompositionException(PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE, runs
                    ? "execution_function applies to standalone JavaScript challenges only"
                    : "A " + request.getType() + " challenge is never run, so execution_function does not apply");
        }
    }

    /**
     * Tells why a challenge type takes no persistence: bug hunting and code completion show the student one
     * file and never run, so there is no application to persist for. The catalog asks this too, so it never
     * publishes a persistence creation would refuse.
     * @param type the challenge type, may be null
     * @return the reason, empty when the type may take a persistence
     */
    public static Optional<String> persistenceProblem(ChallengeType type) {
        return ChallengeType.isCodeInline(type)
                ? Optional.of("persistence_kind does not apply to a " + type + " challenge, which shows one file")
                : Optional.empty();
    }

    /**
     * Why a challenge type cannot author a web stack: the H2 Spring stack is a service with an in-memory database,
     * outside the refactoring authoring contract. Creation, the selection resolver and the capabilities share it.
     * @param type the challenge type, may be null
     * @param stackId the stack id
     * @param persistence the persistence the stack carries, may be null
     * @return the reason, empty when the type may author the stack
     */
    public static Optional<String> stackTypeProblem(ChallengeType type, String stackId, String persistence) {
        if (type == ChallengeType.REFACTORING && "jpa_h2".equals(persistence)) {
            return Optional.of("stack_id '" + stackId + "' is not available for REFACTORING: refactoring does not "
                    + "support a stack with in-memory H2 persistence");
        }
        return Optional.empty();
    }

    /**
     * Refuses to replace the composition of a published challenge. A replay that sends neither field is the
     * legacy replay and is accepted; one that names a composition must name the stored one. The fields that
     * choose the template of the challenge (language, frontend and stack) are compared too, because a replay
     * that changes them would otherwise return a challenge built for another language as if it were the one
     * the caller asked for.
     * @param stored the published challenge
     * @param request the replayed request
     * @throws CompositionException with COMPOSITION_CONFLICT if the request names another composition
     */
    public static void requireSameAsPublished(PracticalChallengeEntity stored, PracticalChallengeRequest request) {
        ChallengeTargetRules.requireSameAsPublished(stored, request);
        if (request.getCompositionVersion() == null && request.getExecutionFunction() == null
                && request.getPersistenceKind() == null) {
            return;
        }
        if (!Objects.equals(stored.getCompositionVersion(), request.getCompositionVersion())
                || stored.getExecutionFunction() != request.getExecutionFunction()
                || stored.getPersistenceKind() != request.getPersistenceKind()) {
            throw new CompositionException(PracticalErrorCode.COMPOSITION_CONFLICT,
                    "The challenge is already published with composition_version " + stored.getCompositionVersion()
                            + ", execution_function " + stored.getExecutionFunction()
                            + " and persistence_kind " + stored.getPersistenceKind()
                            + "; its composition cannot be replaced");
        }
    }
}
