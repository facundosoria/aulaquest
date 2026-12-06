package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The frozen composition an attempt was pinned to. It is the authoritative plan for every downstream consumer: the
 * stack of a session is built from it, never from the Git copy the student can edit.
 */
@FunctionalInterface
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public interface PublishedCompositionPort {

    /**
     * Reads the composition of the publication an attempt is pinned to.
     * @param attempt the attempt being paired
     * @return the frozen composition; empty when the attempt is pinned to no publication (legacy and v1 attempts)
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException when the
     *         attempt is pinned but the publication is missing, names another identity or lost its verified text
     */
    Optional<PublishedComposition> publishedCompositionOf(AttemptEntity attempt);

    /**
     * Reads the composition to build the stack of a pairing from. It is the one the attempt is pinned to; while the
     * attempt is still being provisioned it has no binding yet, and a pairing is allowed in that window, so the
     * composition the binding will pin is read instead. Without it the stack would fall back to the version 1
     * shape and a component declared as an HTTP service could not be started from the desktop.
     * @param attempt the attempt being paired
     * @return the frozen composition; empty when the attempt is not (going to be) pinned to a publication
     */
    default Optional<PublishedComposition> compositionToPairOf(AttemptEntity attempt) {
        return publishedCompositionOf(attempt);
    }

    /**
     * A verified frozen composition.
     * @param publicationId the publication identity the attempt is pinned to
     * @param publicationRevision the frozen revision
     * @param document the frozen composition, parsed from the text whose hash the revision covers
     * @param runtimeDigests the verified runtime digest frozen for each component id
     * @param testsSha the frozen commit of the tests, null when the publication froze none
     * @param declaredComponents the component ids the evaluation at {@code testsSha} declared, null when the
     *        publication did not freeze them (older publications), which is unknown and never "none"
     */
    record PublishedComposition(UUID publicationId, String publicationRevision, CompositionDocument document,
            Map<String, String> runtimeDigests, String testsSha, List<String> declaredComponents) {

        /** Copies the digests and the declared ids. */
        @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"}) // Compact record parameters set fields.
        public PublishedComposition {
            runtimeDigests = runtimeDigests == null ? Map.of() : Map.copyOf(runtimeDigests);
            declaredComponents = declaredComponents == null ? null : List.copyOf(declaredComponents);
        }

        /**
         * Creates a frozen composition that carries no frozen declared component ids.
         * @param publicationId the publication identity the attempt is pinned to
         * @param publicationRevision the frozen revision
         * @param document the frozen composition
         * @param runtimeDigests the verified runtime digest frozen for each component id
         * @param testsSha the frozen commit of the tests, null when the publication froze none
         */
        public PublishedComposition(UUID publicationId, String publicationRevision, CompositionDocument document,
                Map<String, String> runtimeDigests, String testsSha) {
            this(publicationId, publicationRevision, document, runtimeDigests, testsSha, null);
        }

        /**
         * Creates a frozen composition that carries no frozen tests commit.
         * @param publicationId the publication identity the attempt is pinned to
         * @param publicationRevision the frozen revision
         * @param document the frozen composition
         * @param runtimeDigests the verified runtime digest frozen for each component id
         */
        public PublishedComposition(UUID publicationId, String publicationRevision, CompositionDocument document,
                Map<String, String> runtimeDigests) {
            this(publicationId, publicationRevision, document, runtimeDigests, null);
        }
    }
}
