package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import lombok.Builder;
import lombok.Value;

import java.util.Set;

/**
 * One run of the starter against the hidden regression suite, with everything
 * the runner needs already read.
 */
@Value
@Builder(toBuilder = true)
public class BaselineRun {

    /** The id of the run. */
    private final String baselineId;

    /** The challenge. */
    private final String challengeId;

    /** The template repository of the challenge. */
    private final String repositoryUrl;

    /** The course of the challenge. */
    private final String courseId;

    /** The professor who created the challenge. */
    private final String creatorId;

    /** The language of the challenge. */
    private final ProgrammingLanguage language;

    /** Web stack of the challenge, so a service never runs as a console. */
    private final String challengeStackId;

    /** Whether provisioning laid the project under its backend component root. */
    private final boolean componentsLayout;

    /**
     * Composition of the challenge at the same commits. A run has no
     * publication, so this is where the stacks of a web challenge come
     * from; null when it could not be read.
     */
    private final CompositionDocument composition;

    /** The starter commit whose code is run. */
    private final String templateCommitSha;

    /** The tests commit that is run. */
    private final String testsCommitSha;

    /** Style checks of the pinned rubric; null for legacy callers. */
    private final Set<StyleCheck> styleChecks;

    /**
     * The id the sandbox receives as the attempt id of the run.
     * @return the correlation key
     */
    public String correlationKey() {
        return RefactoringBaselineRunner.CORRELATION_PREFIX + baselineId;
    }
}
