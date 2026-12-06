package ar.edu.utn.frc.tup.p4.composition.domain;

import java.util.Set;

/**
 * Answers which components of a composition the grading suites actually score. A component counts when at least
 * one suite of the descriptor resolves to it, so declaring hidden tests is not enough: a component no suite
 * selects scores 0 whatever the private evaluation says about it.
 *
 * <p>The answer comes from the grading contract, which owns the interpretation of the descriptor and of its
 * {@code suite_to_component} block. The composition module only consumes it, so the mapping is written once.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ScoringSuites {

    /** Path of the descriptor that declares the suites, in the private wrapper of the tests branch. */
    String GRADING_FILE = "tests/grading.yml";

    /**
     * The components at least one declared suite scores.
     * @param gradingYaml the text of {@code tests/grading.yml}, null when the challenge has none
     * @param evaluation the private evaluation, null when the challenge has none
     * @return the ids of the components some suite resolves to; empty when no suite scores anything
     */
    Set<String> scoredBy(String gradingYaml, EvaluationDocument evaluation);
}
