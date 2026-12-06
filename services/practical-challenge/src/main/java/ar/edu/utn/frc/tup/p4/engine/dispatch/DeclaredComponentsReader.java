package ar.edu.utn.frc.tup.p4.engine.dispatch;

import java.util.List;
import java.util.Optional;

/**
 * Port to the components a private evaluation declares at an exact tests commit. The Sandbox accepts a dispatched
 * component stack only when the evaluation of the commit it grades with declares that component, so a dispatch that
 * does not use the commit a publication froze must read the declaration of the commit it really sends.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface DeclaredComponentsReader {

    /**
     * Reads the component ids the evaluation declares at a tests commit.
     * @param challengeId the challenge whose tests repository holds the commit
     * @param testsSha the immutable tests commit
     * @return the declared ids; empty when the commit holds no readable evaluation or the evaluation declares none,
     *         which is unknown and never "no component is declared"
     * @throws RuntimeException when the repository cannot be read at all, which is not the same as an absent
     *         evaluation
     */
    Optional<List<String>> declaredAt(String challengeId, String testsSha);

    /**
     * A reader that knows nothing, for a deployment or a test that has no access to the tests repository.
     * @return the reader that always answers empty
     */
    static DeclaredComponentsReader none() {
        return (challengeId, testsSha) -> Optional.empty();
    }
}
