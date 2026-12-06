package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.ScoringSuites;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.ComponentEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.TemplatePin;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Observes what a challenge looks like right now, from the canonical refs only. It reads Git through
 * {@link CanonicalTemplateSource} and never writes. A missing item stays missing: the freezer turns it into a
 * diagnostic instead of inventing a value.
 */
@SuppressWarnings("PMD.CommentSize")
public class PublicationEvidenceSource {

    /** The composition file is absent: a legacy challenge. */
    public static final String ABSENT = "ABSENT";

    /** The composition file exists but cannot be read as a version 2 topology. */
    public static final String INVALID = "INVALID";

    /** The composition file was read. */
    public static final String PRESENT = "PRESENT";

    /** Git's zero sha, the value of an absent {@code tests} branch. */
    private static final String ZERO_SHA = "0".repeat(40);

    /** The canonical template of a challenge. */
    private final CanonicalTemplateSource canonical;

    /** Judges the two composition files. */
    private final CompositionValidationService validation;

    /** Immutable template sources. */
    private final ComponentTemplateSources templates;

    /** Verified runtime digests. */
    private final RuntimeDigests digests;

    /** Language a challenge was created with, the fallback of a composition that names no single backend. */
    private final Function<String, ProgrammingLanguage> challengeLanguages;

    /**
     * What was observed.
     * @param compositionState {@link #PRESENT}, {@link #ABSENT} (legacy) or {@link #INVALID}
     * @param evidence the evidence, null unless the composition is present
     * @param files the canonical template files the evidence was observed from, public and private
     */
    public record Observation(String compositionState, PublicationEvidence evidence, List<WorkspaceFile> files) {

        /** Copies the files. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public Observation {
            files = files == null ? List.of() : List.copyOf(files);
        }

        /**
         * Creates an observation that carries no files.
         * @param state {@link #PRESENT}, {@link #ABSENT} (legacy) or {@link #INVALID}
         * @param observed the evidence, null unless the composition is present
         */
        public Observation(String state, PublicationEvidence observed) {
            this(state, observed, List.of());
        }
    }

    /**
     * Creates the source.
     * @param canonicalSource the canonical template of a challenge
     * @param validationService the verdict on the two files
     * @param templateSources the immutable template sources
     * @param runtimeDigests the verified runtime digests
     */
    public PublicationEvidenceSource(CanonicalTemplateSource canonicalSource,
            CompositionValidationService validationService, ComponentTemplateSources templateSources,
            RuntimeDigests runtimeDigests) {
        this(canonicalSource, validationService, templateSources, runtimeDigests, challengeId -> null);
    }

    /**
     * Creates the source with the language fallback of the scaffold.
     * @param canonicalSource the canonical template of a challenge
     * @param validationService the verdict on the two files
     * @param templateSources the immutable template sources
     * @param runtimeDigests the verified runtime digests
     * @param languages the language a challenge was created with, null when unknown
     */
    public PublicationEvidenceSource(CanonicalTemplateSource canonicalSource,
            CompositionValidationService validationService, ComponentTemplateSources templateSources,
            RuntimeDigests runtimeDigests, Function<String, ProgrammingLanguage> languages) {
        this.challengeLanguages = languages;
        this.canonical = canonicalSource;
        this.validation = validationService;
        this.templates = templateSources;
        this.digests = runtimeDigests;
    }

    /**
     * Observes a challenge.
     * @param challengeId the challenge
     * @param professorId the professor on whose behalf the refs are read
     * @return the observation
     */
    public Observation observe(String challengeId, String professorId) {
        CanonicalTemplateSource.CanonicalTemplate template = canonical.read(challengeId, professorId);
        Baseline baseline = template.baseline();
        Map<String, String> byPath = template.files().stream().filter(file -> file.path() != null)
                .collect(Collectors.toMap(WorkspaceFile::path, file -> file.content() == null ? "" : file.content(),
                        (first, second) -> second));
        String compositionJson = byPath.get(CompositionDocument.PATH);
        if (compositionJson == null) {
            return new Observation(ABSENT, null);
        }
        CompositionParser.Parsed<CompositionDocument> topology;
        try {
            topology = CompositionParser.parsePublic(compositionJson.getBytes(StandardCharsets.UTF_8));
        } catch (InvalidCompositionException unreadable) {
            return new Observation(INVALID, null);
        }
        CompositionValidationResponse verdict = validation.validate(compositionJson,
                byPath.get(EvaluationDocument.PATH), byPath.get(ScoringSuites.GRADING_FILE));
        ProgrammingLanguage backend = ComponentTemplateSources.backendLanguage(topology.document(),
                () -> challengeLanguages.apply(challengeId));
        List<ComponentEvidence> components = topology.document().components() == null ? List.of()
                : topology.document().components().stream().filter(component -> component != null)
                        .map(component -> componentOf(component, backend)).toList();
        PublicationEvidence evidence = new PublicationEvidence(baseline == null ? null : baseline.mainSha(),
                baseline == null || baseline.testsSha() == null ? ZERO_SHA : baseline.testsSha(),
                baseline == null ? null : baseline.versionId(), topology.rawSha256(), topology.canonicalSha256(),
                verdict.evaluationSha256(), verdict.publishable(), components, compositionJson,
                SuiteToComponentDerivation.declaredComponents(template.files()).orElse(null));
        return new Observation(PRESENT, evidence, template.files());
    }

    /**
     * The evidence of one component. Its template pin is the one the scaffold resolves for it: a frontend is pinned to
     * the composite of the backend language of the composition, else of the challenge, as the scaffold reads it
     * ({@link ComponentTemplateSources#backendLanguage}).
     * @param component the component
     * @param backend the backend language the frontend template is read for, null when unknown
     * @return the evidence
     */
    private ComponentEvidence componentOf(CompositionDocument.Component component, ProgrammingLanguage backend) {
        TemplateSource source = component.technologyId() == null || component.function() == null ? null
                : templates.resolve(component.technologyId(), component.function(), backend);
        TemplatePin pin = source != null && source.verified()
                ? new TemplatePin(source.repository(), source.commitSha()) : null;
        return new ComponentEvidence(component.id(), component.technologyId(), component.runtimeRef(),
                component.function() == null ? null : component.function().name(), component.root(), pin,
                component.runtimeRef() == null ? null : digests.verifiedDigest(component.runtimeRef(), component.technologyId())
                        .orElse(null));
    }
}
