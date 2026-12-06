package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.preset.CriteriaPresets;
import ar.edu.utn.frc.tup.p4.criteria.spec.ComponentResolver;
import ar.edu.utn.frc.tup.p4.criteria.spec.FieldIssue;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeComponentsResponse;
import ar.edu.utn.frc.tup.p4.criteria.spec.IssueCode;
import ar.edu.utn.frc.tup.p4.criteria.spec.Issues;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.criteria.spec.ValidationOutcome;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaPresetsResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.dtos.RubricValidationResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRubricDocumentException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Use cases of the configurable criteria of a rubric: the catalog, the level presets, the dry run
 * of a document, and the publication and export of the document of a challenge.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.CommentSize",
    "PMD.PreserveStackTrace"})
public class CriteriaRubricService {

    /**
     * The closed catalog of criteria.
     */
    private final CriteriaCatalog catalog;

    /**
     * Level presets.
     */
    private final CriteriaPresets presets;

    /**
     * Reader and writer of rubric documents.
     */
    private final RubricCodec codec;

    /**
     * Validator of rubric documents.
     */
    private final RubricValidator validator;

    /**
     * The components of a composed challenge, which a criterion can be pointed at.
     */
    private final ChallengeCriteriaComponents challengeComponents;

    /**
     * Rubric selection and storage.
     */
    private final EvaluationRubricService rubrics;

    /**
     * Presentation of stored rubrics.
     */
    private final CriteriaRubricSupport support;

    /**
     * The catalog of criteria, optionally for one language.
     * @param language the language to filter and describe the criteria for, or null for all of them
     * @return the catalog grouped by category
     */
    public CriteriaCatalogResponse catalog(ProgrammingLanguage language) {
        Map<ar.edu.utn.frc.tup.p4.criteria.model.Category, List<CriteriaCatalogResponse.Criterion>> grouped =
                new LinkedHashMap<>();
        for (CriterionDescriptor descriptor : catalog.descriptors()) {
            if (language == null || descriptor.supportFor(language).applicability() != Applicability.NOT_APPLICABLE) {
                grouped.computeIfAbsent(descriptor.category(), key -> new ArrayList<>())
                        .add(criterion(descriptor, language));
            }
        }
        List<CriteriaCatalogResponse.Category> categories = grouped.entrySet().stream()
                .map(entry -> new CriteriaCatalogResponse.Category(entry.getKey().id(), entry.getKey().label(),
                        entry.getValue())).toList();
        return new CriteriaCatalogResponse(language == null ? null : language.name(), categories);
    }

    /**
     * The level presets of a language.
     * @param language the language
     * @return the presets, each one a valid rubric
     */
    public CriteriaPresetsResponse presets(ProgrammingLanguage language) {
        return presetsResponse(language, presets.forLanguage(language));
    }

    /**
     * The presets of a language and, when a challenge is named, the ones that fit its stack or composition.
     * @param language the language of the rubric
     * @param challengeId the challenge, or null for the presets of the language alone
     * @param callerId the professor, used when the challenge is named
     * @return the presets, each one a valid rubric
     */
    public CriteriaPresetsResponse presets(ProgrammingLanguage language, String challengeId, String callerId) {
        if (challengeId == null || challengeId.isBlank()) {
            return presets(language);
        }
        rubrics.rubricChallenge(challengeId, callerId);
        return presetsResponse(language, presets.forChallenge(challengeComponents.shapeOf(challengeId, callerId,
                language)));
    }

    private CriteriaPresetsResponse presetsResponse(ProgrammingLanguage language,
            List<CriteriaPresets.Preset> found) {
        List<CriteriaPresetsResponse.Preset> list = found.stream()
                .map(preset -> new CriteriaPresetsResponse.Preset(preset.id(), preset.name(), preset.description(),
                        response(preset.rubric(), List.of()))).toList();
        return new CriteriaPresetsResponse(language.name(), list);
    }

    /**
     * Validates a document without saving anything.
     * @param text the JSON or YAML text
     * @param format the format of the text
     * @return the normalized rubric and its effective weights
     * @throws InvalidRubricDocumentException if the document has any problem
     */
    public RubricValidationResponse validate(String text, RubricCodec.Format format) {
        return validate(text, format, null, null);
    }

    /**
     * Validates a document without saving anything, with the catalog and language of the challenge when one
     * is named.
     * @param text the JSON or YAML text
     * @param format the format of the text
     * @param challengeId challenge whose type and language decide the catalog, null to keep the legacy dry run
     * @param callerId authenticated professor identifier, used when the challenge is named
     * @return the normalized rubric and its effective weights
     * @throws InvalidRubricDocumentException if the document has any problem
     */
    public RubricValidationResponse validate(String text, RubricCodec.Format format, String challengeId,
            String callerId) {
        EvaluationRubricService.RubricChallenge challenge = challengeContext(challengeId, callerId);
        ValidationOutcome outcome = challenge == null ? outcomeOf(text, format, false, null)
                : outcomeOf(text, format, challenge, challengeComponents.resolverFor(challengeId, callerId));
        return response(complete(outcome), outcome.warnings());
    }

    private EvaluationRubricService.RubricChallenge challengeContext(String challengeId, String callerId) {
        return challengeId == null || challengeId.isBlank() ? null : rubrics.rubricChallenge(challengeId, callerId);
    }

    /**
     * Publishes a document as the new version of the rubric of a challenge.
     * @param challengeId the challenge
     * @param callerId the professor
     * @param text the JSON or YAML text
     * @param format the format of the text
     * @return the stored rubric
     * @throws InvalidRubricDocumentException if the document has any problem
     */
    public EvaluationRubricResponse publish(String challengeId, String callerId, String text,
            RubricCodec.Format format) {
        EvaluationRubricService.RubricChallenge challenge = rubrics.rubricChallenge(challengeId, callerId);
        ValidationOutcome outcome = outcomeOf(text, format, challenge.refactoring(),
                challengeComponents.resolverFor(challengeId, callerId));
        return rubrics.selectDocument(challengeId, callerId, complete(outcome));
    }

    /**
     * The document of the rubric a challenge has now.
     * @param challengeId the challenge
     * @param callerId the professor
     * @return the document, with every default filled in
     */
    public RubricDocument current(String challengeId, String callerId) {
        return rubrics.currentDocument(challengeId, callerId);
    }

    /**
     * Writes a document as YAML.
     * @param document the document
     * @return the YAML text
     */
    public String yaml(RubricDocument document) {
        return support.yaml(document);
    }

    /**
     * Writes a document as a tree for JSON.
     * @param document the document
     * @return the ordered tree
     */
    public Map<String, Object> tree(RubricDocument document) {
        return support.tree(document);
    }

    /**
     * The components a challenge offers to point a criterion at.
     * @param challengeId the challenge
     * @param callerId the professor
     * @return the components with their language and the criteria that apply to each
     */
    public ChallengeComponentsResponse components(String challengeId, String callerId) {
        rubrics.rubricChallenge(challengeId, callerId);
        return challengeComponents.describe(challengeId, callerId);
    }

    private ValidationOutcome outcomeOf(String text, RubricCodec.Format format, boolean refactoring,
            ComponentResolver components) {
        Issues parse = new Issues();
        Object tree = codec.parse(text, format, parse);
        if (tree == null) {
            throw new InvalidRubricDocumentException(parse.errors());
        }
        ValidationOutcome outcome = validator.validate(tree, refactoring, components);
        if (!outcome.valid()) {
            throw new InvalidRubricDocumentException(outcome.errors());
        }
        return outcome;
    }

    private ValidationOutcome outcomeOf(String text, RubricCodec.Format format,
            EvaluationRubricService.RubricChallenge challenge, ComponentResolver components) {
        ValidationOutcome outcome = outcomeOf(text, format, challenge.refactoring(), components);
        ProgrammingLanguage actual = outcome.rubric().document().language();
        if (actual != challenge.language()) {
            throw new InvalidRubricDocumentException(List.of(new FieldIssue("language", IssueCode.UNKNOWN_VALUE,
                    "El lenguaje del documento no coincide con el del desafío: se esperaba "
                            + challenge.language() + " y se recibió " + actual,
                    Map.of("expected", challenge.language().name(), "actual", actual.name()))));
        }
        return outcome;
    }

    // Fills in the preset the document is based on and the threshold it inherits, which only the
    // stored presets know.
    private NormalizedRubric complete(ValidationOutcome outcome) {
        NormalizedRubric rubric = outcome.rubric();
        RubricDocument document = rubric.document();
        EvaluationProfileEntity base;
        try {
            base = rubrics.documentBase(document);
        } catch (InvalidEvaluationRubricException unavailable) {
            throw new InvalidRubricDocumentException(List.of(new FieldIssue("base.preset_name",
                    IssueCode.UNKNOWN_VALUE, unavailable.getMessage(), Map.of())), unavailable);
        }
        Integer threshold = document.base().correctnessThreshold() != null ? document.base().correctnessThreshold()
                : base.getCorrectnessThreshold() == null ? null
                : java.math.BigDecimal.valueOf(base.getCorrectnessThreshold()).setScale(0, RoundingMode.HALF_UP)
                        .intValue();
        RubricDocument.Base completed = new RubricDocument.Base(base.getName(), base.getVersion(),
                document.base().weights(), threshold, document.base().styleChecks());
        return new NormalizedRubric(new RubricDocument(document.schemaVersion(), document.language(), completed,
                document.criteria()), rubric.effective());
    }

    private RubricValidationResponse response(NormalizedRubric rubric, List<FieldIssue> warnings) {
        RubricDocument document = rubric.document();
        List<RubricDocument.Item> documented = document.criteria() == null ? List.of()
                : document.criteria().items();
        int revision = ApplicabilityRevision.ofAuthored(
                document.criteria() == null ? null : document.criteria().applicabilityRevision());
        List<RubricValidationResponse.Item> items = new ArrayList<>();
        for (int index = 0; index < rubric.effective().items().size(); index++) {
            NormalizedRubric.ItemWeight item = rubric.effective().items().get(index);
            items.add(new RubricValidationResponse.Item(item.criterionId(), item.enabled(),
                    item.applicability().name(), item.weightInBlock(), item.weightOfTotal(),
                    support.applicabilityReason(documented.get(index), document.language(), revision)));
        }
        List<RubricValidationResponse.Warning> messages = warnings.stream()
                .map(issue -> new RubricValidationResponse.Warning(issue.path(), issue.code().wire(),
                        issue.message(), issue.params())).toList();
        return new RubricValidationResponse(true, support.tree(rubric.document()),
                new RubricValidationResponse.EffectiveWeights(rubric.effective().dimensions(), items), messages);
    }

    private CriteriaCatalogResponse.Criterion criterion(CriterionDescriptor descriptor, ProgrammingLanguage language) {
        LanguageSupport forLanguage = language == null ? null : descriptor.supportFor(language);
        List<CriteriaCatalogResponse.Support> languages = descriptor.support().stream()
                .map(entry -> new CriteriaCatalogResponse.Support(entry.language().name(),
                        entry.applicability().name(), entry.reason())).toList();
        return new CriteriaCatalogResponse.Criterion(descriptor.id(), descriptor.name(), descriptor.description(),
                descriptor.defaultImportance().name(), descriptor.params().stream().map(this::param).toList(),
                forLanguage == null ? null : forLanguage.applicability().name(),
                forLanguage == null ? null : forLanguage.reason(), languages);
    }

    private CriteriaCatalogResponse.Param param(ParamSpec spec) {
        return new CriteriaCatalogResponse.Param(spec.id(), spec.type().name(), spec.name(), spec.help(),
                spec.example(), spec.min(), spec.max(), spec.defaultValue(), spec.allowed());
    }
}
