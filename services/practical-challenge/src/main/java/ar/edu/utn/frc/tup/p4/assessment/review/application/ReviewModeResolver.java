package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ResolutionMode;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Decides how the delivery of an attempt is reviewed.
 *
 * <p>A SQL answer is reviewed as a script; an inline answer is read as text; a workspace attempt
 * whose stack can run is a desktop preview. A workspace attempt with no runnable stack keeps only
 * its tests. The stack is asked from the same adapter the desktop pairing uses, so the review
 * screen and the app agree on what can run.</p>
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.SimplifyBooleanReturns"})
public class ReviewModeResolver {

    /** Key of the toolchains of a stack. */
    private static final String TOOLCHAINS = "toolchains";

    /** Key of the ports of a stack. */
    private static final String PORTS = "ports";

    /** Name of the frontend dev-server port. */
    private static final String FRONTEND_PORT = "frontend";

    /** Challenge catalog, to read the domain type of the attempt. */
    private final PracticalChallengeCatalog catalog;

    /** Environment of the challenge, when the module is wired. */
    private final ObjectProvider<ChallengeEnvironmentPort> environments;

    /**
     * Creates the resolver.
     * @param challengeCatalog challenge catalog
     * @param environmentPorts environments of the challenges
     */
    public ReviewModeResolver(PracticalChallengeCatalog challengeCatalog,
            ObjectProvider<ChallengeEnvironmentPort> environmentPorts) {
        this.catalog = challengeCatalog;
        this.environments = environmentPorts;
    }

    /**
     * Resolves the review mode of an attempt.
     * @param attempt the attempt, loaded with its challenge and type
     * @return the mode the web labels
     */
    public ReviewMode resolve(AttemptEntity attempt) {
        ChallengeType type = typeOf(attempt);
        if (type == ChallengeType.SQL_QUERY) {
            return ReviewMode.SQL_REVIEW;
        }
        if (type != null && type.resolutionMode() == ResolutionMode.INLINE) {
            return ReviewMode.STATIC_ONLY;
        }
        return stackOf(attempt)
                .map(ReviewModeResolver::modeOf)
                .orElse(ReviewMode.TESTS_ONLY);
    }

    private ChallengeType typeOf(AttemptEntity attempt) {
        if (attempt.getPracticalChallenge() == null || attempt.getPracticalChallenge().getChallengeType() == null) {
            return null;
        }
        try {
            return catalog.typeOf(attempt.getPracticalChallenge().getChallengeType());
        } catch (IllegalStateException unknownType) {
            log.warn("The challenge type of attempt {} is not in this catalog; its review has no preview",
                    attempt.getId());
            return null;
        }
    }

    private Optional<Map<String, Object>> stackOf(AttemptEntity attempt) {
        ChallengeEnvironmentPort environment = environments.getIfAvailable();
        if (environment == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(environment.stackOf(attempt));
        } catch (RuntimeException unavailable) {
            log.warn("The stack of attempt {} is not available for review ({})", attempt.getId(),
                    unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static ReviewMode modeOf(Map<String, Object> stack) {
        if (!hasToolchains(stack)) {
            return ReviewMode.TESTS_ONLY;
        }
        return hasFrontendPort(stack) ? ReviewMode.PREVIEW_FRONT : ReviewMode.PREVIEW_BACK;
    }

    private static boolean hasToolchains(Map<String, Object> stack) {
        Object toolchains = stack.get(TOOLCHAINS);
        return toolchains instanceof List<?> list && !list.isEmpty();
    }

    private static boolean hasFrontendPort(Map<String, Object> stack) {
        Object ports = stack.get(PORTS);
        if (!(ports instanceof List<?> list)) {
            return false;
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(entry -> (Map<?, ?>) entry)
                .anyMatch(port -> FRONTEND_PORT.equals(port.get("name")));
    }
}
