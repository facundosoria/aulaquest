package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCertificationGate;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateRepositoryAccess;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitTreeTruncatedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.TemplateValidationStore;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Orchestrates the static validation of a template version: it reads the inventory of the exact commits from the Git
 * provider, runs the validator, stores the report and, as the {@link TemplateCertificationGate}, tells the
 * certification whether it may proceed. Nothing of the repository is executed and no other service is called. The
 * provider is read outside any transaction; only the short store operations are transactional.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public final class TemplateValidationService implements TemplateCertificationGate {

    /** Authoring service through which the template repositories are read. */
    private final WorkspaceService workspace;

    /** Rule engine. */
    private final TemplateValidator validator;

    /** Store of the reports. */
    private final TemplateValidationStore store;

    /** Challenge repository. */
    private final PracticalChallengeJpaRepository challenges;

    /** Validation configuration. */
    private final TemplateValidationProperties properties;

    /** Clock of the reports and of the time budget. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param authoring the authoring service, through which the template repositories are read
     * @param engine the rule engine
     * @param reports the report store
     * @param challengeRepository the challenge repository
     * @param settings the validation configuration
     * @param systemClock the clock
     */
    public TemplateValidationService(WorkspaceService authoring, TemplateValidator engine,
            TemplateValidationStore reports, PracticalChallengeJpaRepository challengeRepository,
            TemplateValidationProperties settings, Clock systemClock) {
        this.workspace = authoring;
        this.validator = engine;
        this.store = reports;
        this.challenges = challengeRepository;
        this.properties = settings;
        this.clock = systemClock;
    }

    /**
     * Summary of the latest validation of a challenge, for the content status.
     * @param status the outcome
     * @param errors the number of ERROR findings
     * @param blocking whether the outcome blocks certification in the current mode
     */
    public record Summary(String status, int errors, boolean blocking) {
    }

    /**
     * Tells how the validation is deployed.
     * @return the configured mode
     */
    public ValidationMode mode() {
        return properties.getMode();
    }

    /**
     * Validates the exact commits of a challenge, or recalls the stored report of the same commits and rule set.
     * @param challenge the challenge, with its catalog loaded
     * @param mainSha the main commit
     * @param testsSha the tests commit, null when the branch does not exist
     * @return the report
     */
    public TemplateValidationReport validate(PracticalChallengeEntity challenge, String mainSha, String testsSha) {
        Optional<TemplateValidationReport> stored = store.find(challenge.getId(), mainSha, testsSha,
                TemplateValidator.VERSION);
        if (stored.isPresent()) {
            return stored.get();
        }
        TemplateValidationReport report = compute(challenge, mainSha, testsSha);
        return store.save(challenge.getId(), null, report);
    }

    /**
     * Validates the current version of the challenge on request and, when the verdict lets it through, retries the
     * certification of that version through the guarded flow. A version whose automatic validation failed for an
     * infrastructure reason stays uncertified and its finalization event is already consumed, so without this retry a
     * successful second validation would leave the template unusable.
     * @param challenge the challenge, with its catalog loaded and a committed version
     * @return the report of the current commits
     */
    public TemplateValidationReport revalidate(PracticalChallengeEntity challenge) {
        TemplateValidationReport report = validate(challenge, challenge.getVersionCommitSha(),
                challenge.getTestsVersionCommitSha());
        if (report.status().allowsCertification()) {
            workspace.certifyFinalizedMainVersion(challenge.getId(), challenge.getVersionCommitSha());
        }
        return report;
    }

    /**
     * Returns the report of the current commits of the challenge, or else the most recent one, which then predates
     * the current version.
     * @param challenge the challenge
     * @return the report, empty when it was never validated
     */
    public Optional<TemplateValidationReport> currentOrLatest(PracticalChallengeEntity challenge) {
        return current(challenge).or(() -> store.latest(challenge.getId()));
    }

    // 4) El reporte vigente es el del par de commits actual y la versión de reglas, no el último que terminó.
    private Optional<TemplateValidationReport> current(PracticalChallengeEntity challenge) {
        if (challenge.getVersionCommitSha() == null) {
            return Optional.empty();
        }
        return store.peek(challenge.getId(), challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha(),
                TemplateValidator.VERSION);
    }

    /**
     * Returns the latest stored report of a challenge.
     * @param challengeId the challenge
     * @return the report, empty when it was never validated
     */
    public Optional<TemplateValidationReport> latest(String challengeId) {
        return store.latest(challengeId);
    }

    /**
     * Summarizes the validation of the current commits for the content status. Nothing is reported when the
     * validation is off or those commits were not validated yet: a slower validation of an older version never
     * speaks for the current one.
     * @param challengeId the challenge
     * @return the summary, empty when there is nothing to report
     */
    public Optional<Summary> summary(String challengeId) {
        if (properties.getMode() == ValidationMode.OFF) {
            return Optional.empty();
        }
        return challenges.findById(challengeId).flatMap(this::current)
                .map(report -> new Summary(report.status().name(), report.errorCount(),
                        properties.getMode() == ValidationMode.ON && !report.status().allowsCertification()));
    }

    @Override
    public boolean allowsCertification(String challengeId, String mainSha, String testsSha) {
        ValidationMode mode = properties.getMode();
        if (mode == ValidationMode.OFF) {
            return true;
        }
        try {
            PracticalChallengeEntity challenge = challenges.findByIdWithCatalog(challengeId).orElse(null);
            if (challenge == null) {
                return mode != ValidationMode.ON;
            }
            TemplateValidationReport report = validate(challenge, mainSha, testsSha);
            return mode == ValidationMode.SHADOW || report.status().allowsCertification();
        } catch (RuntimeException failure) {
            log.warn("The validation of challenge {} could not run: {}", challengeId, failure.getClass().getSimpleName());
            return mode != ValidationMode.ON;
        }
    }

    @Override
    public boolean defersCertification() {
        return properties.getMode() == ValidationMode.ON;
    }

    private TemplateValidationReport compute(PracticalChallengeEntity challenge, String mainSha, String testsSha) {
        try {
            TemplateRepositoryAccess access =
                    workspace.templateRepositoryAccess(challenge.getOrganizationId());
            String repository = challenge.getRepositoryUrl();
            TemplateTree main = tree(access, repository, TemplateTree.MAIN, mainSha);
            TemplateTree tests = testsSha == null || testsSha.isBlank() ? TemplateTree.absent(TemplateTree.TESTS)
                    : tree(access, repository, TemplateTree.TESTS, testsSha);
            BlobSource source = (branch, entries, max) -> access.provider().readBlobs(access.config(), repository,
                    branch.commitSha(), entries, max);
            return validateTrees(challenge, main, tests, source,
                    () -> workspace.missingContentAt(challenge, mainSha, testsSha));
        } catch (GitTreeTruncatedException tooLarge) {
            return failed(mainSha, testsSha, "The repository tree is too large to be listed completely");
        } catch (RuntimeException unreadable) {
            log.warn("The template of challenge {} could not be read for validation: {}", challenge.getId(),
                    unreadable.getClass().getSimpleName());
            return failed(mainSha, testsSha, "The Git provider could not be read");
        }
    }

    /**
     * Validates two trees that are already in hand, wherever they came from: the Git provider or the pack of a push
     * that has not been forwarded yet. It is the only place that resolves the facts of the challenge, bounds the
     * completeness check and runs the rules, so every entry point gives the same verdict for the same trees. It
     * stores nothing.
     * @param challenge the challenge, with its catalog loaded
     * @param main the inventory of the public branch
     * @param tests the inventory of the private branch, absent when it does not exist
     * @param source reads the bytes of the files the validator chooses
     * @param missingContent lists the pieces the layout requires that the trees lack; asked only when the trees are
     *        within the limits
     * @return the report
     */
    public TemplateValidationReport validateTrees(PracticalChallengeEntity challenge, TemplateTree main,
            TemplateTree tests, BlobSource source, Supplier<List<String>> missingContent) {
        TemplateContentFacts facts = workspace.contentFacts(challenge);
        // Con el inventario fuera de límites no se baja contenido: INV-004 ya lo informa y la completitud
        // (que lee archivos) solo se evalúa cuando lo que hay que leer está acotado.
        ValidationLimits limits = properties.limits();
        List<String> missing = limits.allows(main) && limits.allows(tests) ? missingContent.get() : List.of();
        return validator.validate(facts, main, tests, limits, source, missing);
    }

    /**
     * Loads a challenge with its catalog, for a validation that does not start from a request of the professor.
     * @param challengeId the challenge id
     * @return the challenge, empty when it does not exist
     */
    public Optional<PracticalChallengeEntity> challengeWithCatalog(String challengeId) {
        return challenges.findByIdWithCatalog(challengeId);
    }

    private static TemplateTree tree(TemplateRepositoryAccess access, String repository, String branch, String sha) {
        List<GitTreeEntry> entries = access.provider().listTree(access.config(), repository, sha);
        return new TemplateTree(branch, sha, entries);
    }

    private TemplateValidationReport failed(String mainSha, String testsSha, String message) {
        return TemplateValidationReport.failed(TemplateValidator.VERSION, mainSha, testsSha,
                new TemplateDiagnostic("VAL-001", DiagnosticSeverity.ERROR, DiagnosticCategory.INFRASTRUCTURE, null,
                        null, message, "This is not a problem of the template; try the validation again.", false),
                clock.instant());
    }
}
