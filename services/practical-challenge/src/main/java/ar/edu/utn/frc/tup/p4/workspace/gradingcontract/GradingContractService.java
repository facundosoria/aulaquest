package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser.Parsed;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.ExpectedProfile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.StackState;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractInput.DispatchExpectation;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Request;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The one entry point of the grading contract for every flow that writes or publishes challenge content: the
 * editor save, the provisioning, the publication readiness and the Git push rule. It finds the three files of the
 * contract, resolves the profile Practical will dispatch the challenge with and runs the
 * {@link GradingContractValidator}.
 *
 * <p>{@link GradingContractMode} decides how far the answer goes: {@code off} answers nothing, {@code shadow} reports
 * the same problems without letting them change anything and {@code on} lets the callers enforce them.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingContractService {

    /** Resolves the profile of a dispatch. */
    private final DispatchProfileResolver profiles;

    /** The checks of the contract. */
    private final GradingContractValidator validator;

    /** How far the answer of the contract goes. */
    private final GradingContractMode configuredMode;

    /**
     * Creates the service with every check of the contract, under the configured mode.
     * @param dispatchProfiles resolves the profile of a dispatch
     * @param settings the configured mode of the contract
     */
    @Autowired
    public GradingContractService(DispatchProfileResolver dispatchProfiles, GradingContractProperties settings) {
        this(dispatchProfiles, settings.getMode());
    }

    private GradingContractService(DispatchProfileResolver dispatchProfiles, GradingContractMode mode) {
        this.profiles = dispatchProfiles;
        this.validator = GradingContractValidator.standard();
        this.configuredMode = mode == null ? GradingContractMode.SHADOW : mode;
    }

    /**
     * How far the answer of the contract goes.
     * @return the configured mode
     */
    public GradingContractMode contractMode() {
        return configuredMode;
    }

    /**
     * Tells whether the callers may enforce the answer, which only happens in {@link GradingContractMode#ON}.
     * @return true when a problem rejects the save and blocks the publication
     */
    public boolean enforces() {
        return configuredMode == GradingContractMode.ON;
    }

    /**
     * Resolves the profile a dispatch would ask for, given the composition being authored.
     *
     * @param language the challenge language
     * @param stackId the challenge web stack, if any
     * @param compositionJson the public composition JSON text, may be null
     * @return the profile id when the stack state is {@code CARRIED}, empty otherwise
     */
    public Optional<String> dispatchProfile(ProgrammingLanguage language, String stackId, String compositionJson) {
        if (language == null || !language.isCodeLanguage()) {
            return Optional.empty();
        }
        CompositionDocument composition = null;
        if (compositionJson != null) {
            try {
                composition = CompositionParser.parsePublic(compositionJson.getBytes(StandardCharsets.UTF_8)).document();
            } catch (InvalidCompositionException unreadable) {
                return Optional.empty();
            }
        }
        ExpectedProfile expected = profiles.expectedProfile(language, stackId, composition);
        return expected.stackState() == StackState.CARRIED ? expected.profileId() : Optional.empty();
    }

    /**
     * Validates the grading content of a challenge. A challenge without {@code tests/grading.yml} has no contract to
     * satisfy, so its other files are not read either.
     * @param subject the challenge and its files
     * @param mode what the validator may do; {@link GradingContractMode#SHADOW} downgrades it to
     *        {@link Mode#VERIFY}, so nothing is ever rewritten outside {@link GradingContractMode#ON}
     * @return the problems and, in {@link Mode#NORMALIZE}, the new text of the descriptor when it has to change
     */
    public Verdict evaluate(Subject subject, Mode mode) {
        if (configuredMode == GradingContractMode.OFF || subject.gradingYaml() == null) {
            return new Verdict(List.of(), null);
        }
        List<GradingContractProblem> readProblems = new ArrayList<>();
        EvaluationDocument evaluation = parse(subject.evaluationJson(), EvaluationDocument.PATH,
                CompositionParser::parseEvaluation, readProblems);
        CompositionDocument composition = parse(subject.compositionJson(), CompositionDocument.PATH,
                CompositionParser::parsePublic, readProblems);
        DispatchExpectation dispatch = expectation(subject.language(), subject.stackId(), composition, evaluation);
        return validator.validate(new Request(subject.gradingYaml(), subject.previousGradingYaml(), evaluation,
                composition, dispatch, readProblems, configuredMode == GradingContractMode.SHADOW ? Mode.VERIFY : mode,
                subject.derivedMapping()));
    }

    private DispatchExpectation expectation(ProgrammingLanguage language, String stackId,
            CompositionDocument composition, EvaluationDocument evaluation) {
        if (language == null || !language.isCodeLanguage()) {
            return DispatchExpectation.notApplicable();
        }
        ExpectedProfile expected = profiles.expectedProfile(language, stackId, composition);
        String source = switch (expected.basis()) {
            case WEB_STACK -> "el stack " + stackId.trim();
            case COMPOSITION -> "el stack de servicio de la composición";
            case LANGUAGE -> "el lenguaje " + language.displayName();
        };
        return new DispatchExpectation(true, expected.profileId().orElse(null), source, expected.stackState(),
                profiles.componentProfiles(composition, GradingContractInput.selectionOf(evaluation),
                        expected.profileId(), language), profiles.dispatchesComponentStacks());
    }

    private static <T> T parse(String json, String path, Function<byte[], Parsed<T>> parser,
            List<GradingContractProblem> problems) {
        if (json == null) {
            return null;
        }
        try {
            return parser.apply(json.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            problems.add(new GradingContractProblem(GradingContractProblem.COMPOSITION_UNREADABLE,
                    "no se puede comprobar porque " + path + " no se puede leer (" + unreadable.getMessage() + ")",
                    path));
            return null;
        }
    }

    /**
     * Finds a file by path.
     * @param files the files, may be null
     * @param path the path
     * @return its content, null when the list does not carry it
     */
    public static String contentOf(List<WorkspaceFile> files, String path) {
        if (files == null) {
            return null;
        }
        return files.stream().filter(file -> file != null && Objects.equals(path, file.path()))
                .map(WorkspaceFile::content).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /**
     * The challenge and its grading files.
     * @param language the language the challenge is graded in, null when the catalog names none
     * @param stackId the {@code stack_id} of the challenge, may be null
     * @param gradingYaml the text of {@code tests/grading.yml}, null when absent
     * @param previousGradingYaml its text before this save, null when there was none; the same text as
     *        {@code gradingYaml} when nobody is editing it
     * @param evaluationJson the text of {@code tests/composition-evaluation.json}, null when absent
     * @param compositionJson the text of the composition manifest, null when absent
     * @param derivedMapping the block the hidden test folders give, null when the caller did not compute it
     */
    public record Subject(ProgrammingLanguage language, String stackId, String gradingYaml,
            String previousGradingYaml, String evaluationJson, String compositionJson,
            Map<String, String> derivedMapping) {

        /**
         * A subject whose folder mapping was not computed, so the contract decides with the descriptor alone.
         * @param challengeLanguage the language the challenge is graded in
         * @param challengeStackId the {@code stack_id} of the challenge, may be null
         * @param grading the text of {@code tests/grading.yml}
         * @param previousGrading its text before this save
         * @param evaluation the text of the private evaluation, may be null
         * @param composition the text of the composition manifest, may be null
         */
        public Subject(ProgrammingLanguage challengeLanguage, String challengeStackId, String grading,
                String previousGrading, String evaluation, String composition) {
            this(challengeLanguage, challengeStackId, grading, previousGrading, evaluation, composition, null);
        }
    }
}

