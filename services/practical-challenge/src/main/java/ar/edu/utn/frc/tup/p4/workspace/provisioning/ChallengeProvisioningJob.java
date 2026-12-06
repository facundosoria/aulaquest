package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.services.RepositoryNamingService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateGradingContractStep;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateBaseline;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.StackCompositionSeed;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Creates the template repository of one challenge in the background and moves
 * the row from PROVISIONING to READY, or to FAILED when it gives up.
 *
 * <p>The row is the durable intent. A run first takes a lease on it with a
 * conditional update that stamps a claim token, so two threads or two instances
 * never provision the same row at once; the lease is renewed before every step
 * and every state or terminal write is fenced by the token, so a slow run that
 * lost its lease can never mark a row a live run is working on. Every step is idempotent — the repository has a deterministic
 * name and is reused when it already exists (the generate call of the provider
 * adapter is create-or-reuse), the head wait is the adapted exponential polling
 * of the provider and the {@code tests} branch is only created when absent (the
 * adapter treats a 422 "already exists" as success) — so a run that died half
 * way is simply done again. No database transaction is held while the provider
 * is called. A transient failure leaves the row PROVISIONING with the lease
 * moved to the next attempt (capped exponential backoff); any other failure, or
 * running out of attempts, makes the row FAILED with a stable error code.
 * {@link #run(String)} never throws: every exception is classified, recorded
 * and logged, and the log carries the logging context the dispatcher propagated.
 */
@Component
@RequiredArgsConstructor
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CognitiveComplexity"})
public class ChallengeProvisioningJob {

    /** Job logger. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeProvisioningJob.class);

    /** Suffix GitHub appends to the clone URL of a repository. */
    private static final String GIT_SUFFIX = ".git";

    /** Factor the retry backoff doubles with on every attempt. */
    private static final int BACKOFF_FACTOR = 2;

    /** Largest exponent applied to the backoff, which keeps the shift far from overflowing. */
    private static final int MAX_BACKOFF_EXPONENT = 20;

    /** Full ref name of the public template branch. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Challenge repository, source and target of the provisioning state. */
    private final PracticalChallengeJpaRepository repository;

    /** Provisioning configuration: lease, attempts and backoff. */
    private final ChallengeProvisioningProperties properties;

    /** Institutional template Git configuration owned by Backoffice. */
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    /** Resolves the provider adapter of the course provider. */
    private final GitProviderFactory providerFactory;

    /** Applies row, language and Java-only global template precedence. */
    private final BaseTemplateResolver baseTemplateResolver;

    /** Module properties, source of the global base template. */
    private final WorkspaceGitProperties gitProperties;

    /** Source of the snapshot the generated tree is compared with. */
    private final TemplateSnapshotService snapshots;

    /** Immutable full-tree readback using the same protection policy as authoring. */
    private final WorkspaceService workspaceService;

    /** Preserves private files before certifying the generated student tree. */
    private final TemplateProvisioningSanitizer sanitizer;

    /** Gives a pool variant the content of its pool base. */
    private final PoolBaseContentCopier poolBaseContentCopier;

    /** Phase timings of the background provisioning. */
    private final ProvisioningTimings timings;

    /** Reserves the next template name when the provider reports a collision. */
    private final RepositoryNamingService namingService;

    /** Time source of the leases and the backoff. */
    private final Clock clock;

    /** Announces a READY pool variant, so its baselines are requested like those of a saved template. */
    private final ApplicationEventPublisher events;

    /** Seeds the template ledger with the baseline of a template that became READY without an authored save. */
    private final TemplateWriteCoordinator templateWriteCoordinator;

    /**
     * Resolves the base template a challenge named a web stack for. Absent only in a context that never
     * provisions one.
     */
    private StackBaseTemplates stackBaseTemplates;

    /**
     * Derives the version 2 composition of a web stack challenge. Absent in a context without compositions, where
     * the challenge keeps no composition until the professor adds one.
     */
    private StackCompositionSeed compositionSeed;

    /**
     * Settles the grading content on the tests branch. Every application context wires it; only a unit-built job or
     * a test slice without the bean runs without it.
     */
    private TemplateGradingContractStep gradingContractStep;

    /** Says whether the frontend of a Java bug-fixing challenge is graded; null grades the Java project alone. */
    private ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy languagePolicy;

    /**
     * Wires the language policy, which says whether the frontend of a Java bug-fixing challenge is graded.
     * @param policy the language policy; absent in unit-built instances, which grade the Java project alone
     */
    @Autowired(required = false)
    public void setLanguagePolicy(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy policy) {
        this.languagePolicy = policy;
    }

    /**
     * Wires the grading contract step.
     * @param step the step that settles the grading content
     */
    @Autowired(required = false)
    public void setGradingContractStep(TemplateGradingContractStep step) {
        this.gradingContractStep = step;
    }

    /**
     * Wires the resolver of the template of a named web stack.
     * @param resolver the stack template resolver
     */
    @Autowired(required = false)
    public void setStackBaseTemplates(StackBaseTemplates resolver) {
        this.stackBaseTemplates = resolver;
    }

    /**
     * Wires the derivation of the composition of a web stack challenge.
     * @param seed the composition seed
     */
    @Autowired(required = false)
    public void setCompositionSeed(StackCompositionSeed seed) {
        this.compositionSeed = seed;
    }

    /**
     * Reads the stable repository name persisted when the challenge was created.
     * The reserved slug wins because a provider collision may have advanced it
     * without materializing a repository; a legacy row without it keeps its
     * persisted URL. Renaming the challenge never renames or duplicates a
     * repository.
     * @param challenge the claimed challenge
     * @return the persisted repository name
     */
    static String templateRepositoryName(PracticalChallengeEntity challenge) {
        String slug = challenge.getRepositorySlug();
        if (slug != null && !slug.isBlank()) {
            return slug;
        }
        String repository = challenge.getRepositoryUrl();
        if (repository == null || repository.isBlank()) {
            throw new WorkspaceNotConfiguredException("The challenge has no persisted template repository name");
        }
        String trimmed = repository.replaceAll("/+$", "");
        int separator = trimmed.lastIndexOf('/');
        String name = separator < 0 ? trimmed : trimmed.substring(separator + 1);
        return name.endsWith(GIT_SUFFIX) ? name.substring(0, name.length() - GIT_SUFFIX.length()) : name;
    }

    /**
     * Provisions a challenge if nobody else is doing it. Every failure is
     * handled here: the callers are an executor thread and the sweeper, neither
     * of which should see an exception.
     * @param challengeId the challenge to provision
     */
    public void run(String challengeId) {
        try {
            claimAndProvision(challengeId);
        } catch (RuntimeException unexpected) {
            LOG.error("The provisioning job of challenge {} failed unexpectedly; the sweeper will pick it up",
                    challengeId, unexpected);
        }
    }

    private void claimAndProvision(String challengeId) {
        Instant now = clock.instant();
        String claimToken = UUID.randomUUID().toString();
        if (repository.claimForProvisioning(challengeId, ProvisioningStatus.PROVISIONING, now,
                now.plus(properties.getLease()), claimToken, Math.max(1, properties.getMaxAttempts())) == 0) {
            LOG.debug("Challenge {} is not claimable (done, failed, leased or unknown)", challengeId);
            return;
        }
        PracticalChallengeEntity challenge = repository.findByIdWithCatalog(challengeId).orElse(null);
        if (challenge == null) {
            LOG.warn("Challenge {} disappeared after it was claimed", challengeId);
            return;
        }
        long startedAt = clock.millis();
        try {
            Provisioned provisioned = provision(challenge, claimToken);
            if (provisioned == null) {
                return;
            }
            // The layout is recorded while the row is still PROVISIONING and owned by this run, before READY: an
            // attempt created afterwards can never pair with a folder the tree does not have, and a lost lease
            // simply writes nothing and stops on the markProvisioned check below.
            repository.markComponentsLayout(challengeId, ProvisioningStatus.PROVISIONING, claimToken,
                    provisioned.componentsLayout());
            if (repository.markProvisioned(challengeId, ProvisioningStatus.PROVISIONING, ProvisioningStatus.READY,
                    provisioned.repositoryUrl(), provisioned.versionCommitSha(), provisioned.baselineMatches(),
                    provisioned.testsCommitSha(), claimToken, clock.instant()) == 0) {
                LOG.warn("Challenge {} was provisioned but is no longer owned by this run; leaving it as it is",
                        challengeId);
                return;
            }
            recordBaseline(challengeId, provisioned);
            if (challenge.isPoolBase()) {
                announceContent(challengeId, provisioned.versionCommitSha());
            }
            requestBaselines(challengeId);
            LOG.info("Challenge {} is READY after {} attempt(s), {} ms since it was claimed", challengeId,
                    challenge.getProvisioningAttempts(), clock.millis() - startedAt);
        } catch (RuntimeException failure) {
            recordFailure(challenge, claimToken, failure);
        }
    }

    /**
     * Seeds the template ledger with the baseline of the template that just became READY. Without it a challenge
     * provisioned and never saved from the editor has no ledger version, and a publication freeze refuses it with
     * TEMPLATE_VERSION_PENDING forever. The row is already committed: a failure here is logged and never undoes READY,
     * and the first authored save still records the baseline as it always did.
     * @param challengeId the READY challenge
     * @param provisioned the refs the run certified and committed
     */
    private void recordBaseline(String challengeId, Provisioned provisioned) {
        try {
            Map<String, String> branches = new LinkedHashMap<>();
            branches.put(MAIN_REF, provisioned.versionCommitSha());
            if (provisioned.testsCommitSha() != null && !provisioned.testsCommitSha().isBlank()) {
                branches.put(TESTS_REF, provisioned.testsCommitSha());
            }
            templateWriteCoordinator.recordProvisionedBaseline(challengeId, new TemplateRefMap(branches));
        } catch (RuntimeException failure) {
            LOG.warn("The template ledger baseline of challenge {} could not be recorded: {}", challengeId,
                    failure.getMessage());
        }
    }

    /**
     * Tells Motor that a pool base which became READY already carries its content. A template generated complete
     * never goes through the save that used to send this event, so without it Motor keeps no content reference and
     * refuses to publish the challenge. This run is the only one that moved the row to READY, so it is also the only
     * one that announces. The row is already committed: a failure here is logged and never undoes it.
     * @param challengeId the READY pool base
     * @param mainSha the accepted main commit of the generated template
     */
    private void announceContent(String challengeId, String mainSha) {
        try {
            workspaceService.announceGeneratedContent(challengeId, mainSha);
        } catch (RuntimeException failure) {
            LOG.warn("The content of challenge {} could not be announced to Motor: {}", challengeId,
                    failure.getMessage());
        }
    }

    /**
     * Requests the bug-fixing and refactoring baselines of a template that just became READY, a pool base or a
     * variant alike: a base with no baseline run answers attempts with a not-ready refusal. The baseline services
     * ignore challenges of other types. The row is already committed and the baseline listeners run after commit,
     * so the event is published right away. A failure here never undoes the READY row.
     * @param challengeId the READY challenge
     */
    private void requestBaselines(String challengeId) {
        try {
            events.publishEvent(new TemplateCommittedEvent(challengeId));
        } catch (RuntimeException failure) {
            LOG.warn("The baselines of challenge {} could not be requested: {}", challengeId, failure.getMessage());
        }
    }

    /**
     * Renews the lease of this run while it still owns the row.
     * @param challengeId the challenge id
     * @param claimToken the token of this run
     * @return whether the row still belongs to this run
     */
    private boolean renew(String challengeId, String claimToken) {
        boolean renewed = repository.renewClaim(challengeId, ProvisioningStatus.PROVISIONING, claimToken,
                clock.instant().plus(properties.getLease())) == 1;
        if (!renewed) {
            LOG.info("Challenge {} is no longer owned by this run; leaving it to its current owner", challengeId);
        }
        return renewed;
    }

    /**
     * Runs the provisioning steps, renewing the token-fenced lease before every
     * one. A renewal that matches no row means the row was finished or taken over
     * by another run, so this run stops quietly.
     * @param challenge the claimed challenge
     * @param claimToken the token of this run
     * @return what was provisioned, or null when this run no longer owns the row
     */
    private Provisioned provision(PracticalChallengeEntity challenge, String claimToken) {
        String challengeId = challenge.getId();
        OrganizationGitRepositoryConfig organizationConfig =
                organizationGitRepositoryConfigPort.resolve(challenge.getOrganizationId());
        GitCourseConfig courseConfig = organizationConfig.asCourseConfig();
        ChallengeTypeEntity challengeType = challenge.getChallengeType();
        FrontendKind frontendKind = challengeType.getFrontendKind() == null
                ? FrontendKind.NONE : challengeType.getFrontendKind();
        ProgrammingLanguage language = AttemptStackLanguage.ofChallenge(challenge).templateLanguage();
        Optional<ResolvedBaseTemplate> stackTemplate = stackBaseTemplate(challenge);
        ResolvedBaseTemplate baseTemplate = stackTemplate
                .orElseGet(() -> resolveBaseTemplate(challenge, challengeType, frontendKind));
        StackTemplateLayouter layouter = new StackTemplateLayouter(baseTemplateResolver, gitProperties,
                workspaceService::isProtectedTemplatePath, compositionSeed);
        Optional<ResolvedBaseTemplate> frontendTemplate = stackTemplate.isPresent()
                ? layouter.frontendTemplate(language, frontendKind) : Optional.empty();
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        CreateTemplateCommand command = new CreateTemplateCommand(baseTemplate.repositoryUrl(),
                organizationConfig.organization(), templateRepositoryName(challenge),
                "Exercise template of challenge " + challengeId, "practical-template:" + challengeId)
                .withAwaitTestsBranch(baseShipsTestsBranch(provider, courseConfig, baseTemplate.repositoryUrl()));
        if (!renew(challengeId, claimToken)) {
            return null;
        }
        WorkspaceRepository template = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE,
                "background_template_repository", command.repositoryName(),
                () -> createTemplateRepository(provider, organizationConfig, challenge, command, claimToken));
        if (!renew(challengeId, claimToken)) {
            return null;
        }
        timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_ensure_tests_branch",
                command.repositoryName(), () -> provider.ensureBranch(courseConfig, template.httpUrl(),
                        WorkspaceService.TESTS_BRANCH, WorkspaceService.MAIN_BRANCH));
        if (template.headCommitSha() == null || template.headCommitSha().isBlank()) {
            throw new WorkspaceNotConfiguredException("The generated template repository has no head commit sha");
        }
        if (!renew(challengeId, claimToken)) {
            return null;
        }
        ChallengeType type = PracticalChallengeCatalog.typeOfId(challengeType.getId()).orElse(null);
        // A Java composite keeps the Java project at the root and the frontend in frontend/, so the Java starter is
        // seeded the same way with or without a frontend. A web stack lays the project out elsewhere, so a Spring
        // Boot one is seeded after its layout below.
        boolean seedsBugFix = stackTemplate.isEmpty() && ChallengeTypeTemplateSeeder.seedsBugFix(language)
                && type == ChallengeType.BUG_FIXING;
        // The refactoring policy lives at the root of the tests branch, outside any stack layout.
        if (seedsBugFix || type == ChallengeType.REFACTORING) {
            boolean seeded = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_type_template_seed",
                    command.repositoryName(), () -> seedTypeTemplateContent(provider, courseConfig,
                            template.httpUrl(), type, language, () -> renew(challengeId, claimToken)));
            if (!seeded || !renew(challengeId, claimToken)) {
                return null;
            }
        }
        // The graded frontend moves the Java project to components/api, the layout of a stack challenge, so the
        // challenge records that layout as its own.
        boolean gradedFrontend = seedsBugFix && language == ProgrammingLanguage.JAVA && languagePolicy != null
                && languagePolicy.isGradedFrontendBugFixing(type, language, frontendKind, (String) null);
        if (gradedFrontend) {
            boolean graded = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE,
                    "background_graded_frontend_seed", command.repositoryName(), () -> seedGradedFrontend(provider,
                            courseConfig, template.httpUrl(), frontendKind, () -> renew(challengeId, claimToken)));
            if (!graded || !renew(challengeId, claimToken)) {
                return null;
            }
        }
        if (stackTemplate.isPresent()) {
            String laidOut = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_stack_layout",
                    template.httpUrl(), () -> layouter.apply(provider, courseConfig, template,
                            new StackTemplateLayouter.Target(challenge.getStackId(), language, frontendKind),
                            frontendTemplate, () -> renew(challengeId, claimToken)));
            if (laidOut == null || !renew(challengeId, claimToken)) {
                return null;
            }
            // The module now sits under its component: a Spring Boot bug-fixing challenge replaces the generic
            // exercise of the stack with one whose private tests detect a bug, as a plain Java one is seeded above.
            if (type == ChallengeType.BUG_FIXING && language == ProgrammingLanguage.JAVA
                    && SpringBootBugFixSeed.seeds(challenge.getStackId())) {
                boolean seeded = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE,
                        "background_stack_bug_fix_seed", command.repositoryName(), () -> seedSpringBootBugFix(
                                provider, courseConfig, template.httpUrl(),
                                gradedSpringFrontend(type, language, frontendKind, challenge.getStackId()),
                                () -> renew(challengeId, claimToken)));
                if (!seeded || !renew(challengeId, claimToken)) {
                    return null;
                }
            }
        }
        boolean ignores = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE,
                "background_frontend_gitignore", template.httpUrl(),
                () -> ensureFrontendIgnores(provider, courseConfig, template.httpUrl(),
                        () -> renew(challengeId, claimToken)));
        if (!ignores || !renew(challengeId, claimToken)) {
            return null;
        }
        SanitizedTemplate sanitized = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE,
                "background_sanitize_main", command.repositoryName(), () -> sanitizer.sanitize(provider,
                        courseConfig, template.httpUrl(), () -> renew(challengeId, claimToken)));
        if (sanitized == null || !renew(challengeId, claimToken)) {
            return null;
        }
        // The tests branch of a stack template arrives as the template ships it; its hidden tests must reach the
        // backend component before the grading contract maps the suites to it.
        SanitizedTemplate relocated = stackTemplate.isEmpty() ? sanitized
                : timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_stack_hidden_tests",
                        command.repositoryName(), () -> layouter.relocateTestsBranchHiddenTests(provider,
                                courseConfig, template.httpUrl(), sanitized, language,
                                () -> renew(challengeId, claimToken)));
        if (relocated == null || !renew(challengeId, claimToken)) {
            return null;
        }
        // A variant gets the tests of its pool base copied verbatim below, so only a pool base settles its own.
        SanitizedTemplate settled = gradingContractStep == null || !challenge.isPoolBase() ? relocated
                : timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_grading_contract",
                        command.repositoryName(), () -> gradingContractStep.settle(provider, courseConfig,
                                template.httpUrl(), relocated, new TemplateGradingContractStep.Challenge(
                                        AttemptStackLanguage.ofChallenge(challenge), challenge.getStackId()),
                                () -> renew(challengeId, claimToken)));
        if (settled == null || !renew(challengeId, claimToken)) {
            return null;
        }
        String generatedTestsSha = settled.testsSha();
        String generatedMainSha = sanitized.mainSha();
        timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_certify_main",
                command.repositoryName(), () -> workspaceService.verifySanitizedTemplateMain(
                        courseConfig, template.httpUrl(), generatedMainSha));
        if (!renew(challengeId, claimToken)) {
            return null;
        }
        PoolBaseContentCopier.CopiedRefs refs = challenge.isPoolBase()
                ? new PoolBaseContentCopier.CopiedRefs(generatedMainSha, generatedTestsSha,
                        stackTemplate.isPresent() || gradedFrontend)
                : timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_copy_pool_base",
                        command.repositoryName(), () -> poolBaseContentCopier.copy(challenge, provider,
                                courseConfig, template.httpUrl(), () -> renew(challengeId, claimToken)));
        if (refs == null) {
            return null;
        }
        // A variant is checked through its pool base before the copy; a base is checked here, with its final heads.
        if (challenge.isPoolBase() && CompositePrivateTests.isStacklessComposite(challenge)) {
            CompositePrivateTests.require(workspaceService, provider, courseConfig, challenge, template.httpUrl(),
                    refs.mainSha(), refs.testsSha());
        }
        String versionCommitSha = refs.mainSha();
        Boolean baselineMatches = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "background_baseline",
                command.repositoryName(), () -> baselineMatches(challenge, provider, courseConfig, template,
                        versionCommitSha));
        return new Provisioned(template.httpUrl(), versionCommitSha, baselineMatches, refs.testsSha(),
                refs.componentsLayout());
    }

    /**
     * Tells whether the base template carries a {@code tests} branch, which the provider copies into the generated
     * repository after it answers the generate call. Only a base without one lets provisioning create the branch
     * from {@code main}; otherwise the adapter waits for the copy. Read once per run.
     * <p>{@link WorkspaceNotConfiguredException} also means "no tests branch": the demo adapter answers it for a
     * base repository it does not hold, and the demo provisions from {@code main}. It never hides the copy race this
     * wait prevents, because the GitHub adapter answers a missing branch with {@link ProviderNotFoundException}.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param baseRepository the base template repository
     * @return true when the base has a tests branch
     */
    private static boolean baseShipsTestsBranch(GitProviderPort provider, GitCourseConfig courseConfig,
            String baseRepository) {
        try {
            return provider.resolveRef(courseConfig, baseRepository, WorkspaceService.TESTS_BRANCH) != null;
        } catch (ProviderNotFoundException | WorkspaceNotConfiguredException absent) {
            return false;
        }
    }

    /**
     * Adds type-specific files to the generated repository before the first template snapshot is certified.
     * The seeder preserves existing custom files and is safe to repeat after a provider retry.
     * @param provider trusted course provider
     * @param courseConfig institutional Git configuration
     * @param repositoryUrl generated template repository
     * @param type challenge type
     * @param language source language
     * @param renew renews the current provisioning claim
     * @return whether provisioning still owns the challenge
     */
    private boolean seedTypeTemplateContent(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, ChallengeType type, ProgrammingLanguage language, BooleanSupplier renew) {
        List<WorkspaceFile> mainFiles = provider.getRepositoryFiles(
                courseConfig, repositoryUrl, WorkspaceService.MAIN_BRANCH);
        List<WorkspaceFile> testsFiles = provider.getRepositoryFiles(
                courseConfig, repositoryUrl, WorkspaceService.TESTS_BRANCH);
        List<CommitCommand> commands = ChallengeTypeTemplateSeeder.commands(type, language, mainFiles, testsFiles);
        for (CommitCommand command : commands) {
            if (!renew.getAsBoolean()) {
                return false;
            }
            provider.commitCode(courseConfig, repositoryUrl, command);
        }
        return true;
    }

    /**
     * Gives the frontend of a Java bug-fixing challenge its own graded component, after the Java bug was seeded.
     * @param provider trusted course provider
     * @param courseConfig institutional Git configuration
     * @param repositoryUrl generated template repository
     * @param kind the frontend of the challenge
     * @param renew renews the current provisioning claim
     * @return whether provisioning still owns the challenge
     */
    private boolean seedGradedFrontend(GitProviderPort provider, GitCourseConfig courseConfig, String repositoryUrl,
            FrontendKind kind, BooleanSupplier renew) {
        List<WorkspaceFile> mainFiles = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                WorkspaceService.MAIN_BRANCH);
        List<WorkspaceFile> testsFiles = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                WorkspaceService.TESTS_BRANCH);
        for (CommitCommand command : GradedFrontendBugFixSeed.commands(kind, mainFiles, testsFiles)) {
            if (!renew.getAsBoolean()) {
                return false;
            }
            provider.commitCode(courseConfig, repositoryUrl, command);
        }
        return true;
    }

    /**
     * The frontend graded next to the Spring Boot module: the one of the challenge when the policy says so, which needs a
     * JavaScript or TypeScript one, and none otherwise. Angular has no runner and stays out of the grading.
     * @param type the challenge type
     * @param language the language of the backend
     * @param frontendKind the frontend of the challenge
     * @param stackId the Spring Boot stack of the challenge
     * @return the frontend to grade, none when only the backend is graded
     */
    private FrontendKind gradedSpringFrontend(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind, String stackId) {
        return languagePolicy != null && languagePolicy.isGradedFrontendBugFixing(type, language, frontendKind, stackId)
                ? frontendKind : FrontendKind.NONE;
    }

    /**
     * Replaces the generic exercise of a Spring Boot bug-fixing challenge with the seeded bug, after the stack layout.
     * @param provider trusted course provider
     * @param courseConfig institutional Git configuration
     * @param repositoryUrl generated template repository
     * @param gradedFrontend the frontend graded next to the module, none when only the backend is graded
     * @param renew renews the current provisioning claim
     * @return whether provisioning still owns the challenge
     */
    private boolean seedSpringBootBugFix(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, FrontendKind gradedFrontend, BooleanSupplier renew) {
        List<WorkspaceFile> mainFiles = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                WorkspaceService.MAIN_BRANCH);
        List<WorkspaceFile> testsFiles = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                WorkspaceService.TESTS_BRANCH);
        for (CommitCommand command : SpringBootBugFixSeed.commands(mainFiles, testsFiles, gradedFrontend)) {
            if (!renew.getAsBoolean()) {
                return false;
            }
            provider.commitCode(courseConfig, repositoryUrl, command);
        }
        return true;
    }

    /**
     * Completes the root ignore file of the generated repository when it holds an npm package whose dependency
     * folder is not covered by an ignore file of the tree. The check runs for every provisioning, with or without
     * a web stack, and commits nothing when the repository is already complete, so a retry stays a no-op.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param repositoryUrl the generated template repository
     * @param renew renews the current provisioning claim
     * @return whether provisioning may continue, false after losing the claim
     */
    private boolean ensureFrontendIgnores(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, BooleanSupplier renew) {
        List<WorkspaceFile> files = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                WorkspaceService.MAIN_BRANCH);
        if (files == null || files.isEmpty()) {
            return true;
        }
        Optional<WorkspaceFile> completed = GeneratedRepositoryGitignore.completeRoot(files);
        if (completed.isEmpty()) {
            return true;
        }
        if (!renew.getAsBoolean()) {
            return false;
        }
        CommitCommand command = new CommitCommand(WorkspaceService.MAIN_BRANCH,
                "Ignore frontend dependencies and build output", "Platform", "platform@localhost",
                List.of(completed.get()), List.of());
        provider.commitCode(courseConfig, repositoryUrl, command);
        return true;
    }

    /**
     * Resolves the base template of a challenge that did not name a web stack, with the precedence this job has
     * always applied: the deployment pin of the persistence, then the row or the deployment pin of the language or
     * the selected frontend.
     * @param challenge the claimed challenge
     * @param challengeType the catalogue row of the challenge
     * @param frontendKind the frontend of the challenge, {@link FrontendKind#NONE} when it has none
     * @return the resolved base template
     */
    private ResolvedBaseTemplate resolveBaseTemplate(PracticalChallengeEntity challenge,
            ChallengeTypeEntity challengeType, FrontendKind frontendKind) {
        return challenge.getPersistenceKind() == PersistenceKind.H2
                ? baseTemplateResolver.resolveForPersistence(
                        challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                        gitProperties.getGithub().getBaseTemplateRepository(),
                        gitProperties.getGithub().getBaseTemplateCommitSha(),
                        AttemptStackLanguage.ofChallenge(challenge).templateLanguage(), frontendKind,
                        challenge.getPersistenceKind())
                : frontendKind == FrontendKind.NONE
                ? baseTemplateResolver.resolve(
                        challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                        gitProperties.getGithub().getBaseTemplateRepository(),
                        gitProperties.getGithub().getBaseTemplateCommitSha(),
                        AttemptStackLanguage.ofChallenge(challenge).templateLanguage(), frontendKind)
                : baseTemplateResolver.resolveSelectedFrontend(
                        challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                        gitProperties.getGithub().getBaseTemplateRepository(),
                        gitProperties.getGithub().getBaseTemplateCommitSha(),
                        AttemptStackLanguage.ofChallenge(challenge).templateLanguage(), frontendKind);
    }

    /**
     * Resolves the template of a challenge created with a web stack. The stack is a configuration pin, not a copy:
     * provisioning resolves it again, so the repository and the commit are the ones this deployment configures now
     * and never a snapshot another challenge could have written. A challenge without a stack keeps the base
     * template precedence this job has always applied.
     * @param challenge the claimed challenge
     * @return the template of its stack, empty when it named none
     * @throws CompositionException when the stack is no longer one this deployment can run
     */
    private Optional<ResolvedBaseTemplate> stackBaseTemplate(PracticalChallengeEntity challenge) {
        String stackId = challenge.getStackId();
        if (stackId == null || stackId.isBlank()) {
            return Optional.empty();
        }
        if (stackBaseTemplates == null) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE,
                    "this deployment cannot resolve the web stacks, so it cannot run " + stackId.trim());
        }
        return Optional.of(stackBaseTemplates.require(stackId.trim()));
    }

    /**
     * Creates the template repository, advancing the reserved readable name when
     * the provider refuses the current one because it already belongs to another
     * resource. Only an unmaterialized reservation advances; the immutable title
     * and login seeds of the reservation drive the next candidate.
     * @param provider the resolved provider adapter
     * @param organizationConfig the institutional template Git configuration
     * @param challenge the challenge being provisioned
     * @param command the initial creation command
     * @param claimToken the token of this run
     * @return the created or reused template repository
     */
    private WorkspaceRepository createTemplateRepository(GitProviderPort provider,
            OrganizationGitRepositoryConfig organizationConfig, PracticalChallengeEntity challenge,
            CreateTemplateCommand command,
            String claimToken) {
        Set<String> unavailable = new LinkedHashSet<>();
        CreateTemplateCommand candidate = command;
        while (true) {
            try {
                return provider.createTemplateRepository(organizationConfig, candidate);
            } catch (RepositoryConflictException conflict) {
                unavailable.add(candidate.repositoryName());
                String nextName;
                try {
                    nextName = namingService.reserveNextTemplateName(challenge.getId(), unavailable);
                } catch (RepositoryConflictException reservationRace) {
                    // The reservation transaction rolled back; retry in a fresh run.
                    conflict.addSuppressed(reservationRace);
                    throw new ProviderTransientException(
                            "The next template repository name could not be reserved", conflict);
                }
                if (!renew(challenge.getId(), claimToken)) {
                    throw conflict;
                }
                candidate = command.withRepositoryName(nextName);
            }
        }
    }

    /**
     * Compares the tree of the generated repository with the tree of the
     * snapshot the editor is seeded from, both read through the provider port.
     * A type with no snapshot, or a snapshot that cannot be read without the
     * provider failing, leaves the answer unknown (null); a provider that
     * answers a wrong tree counts as a mismatch, so the editor reloads the
     * baseline instead of trusting it. A variant holds a copy of its pool base,
     * which is not the catalog snapshot, so it is always reported as a mismatch
     * without reading the snapshot.
     * @param challenge the challenge being provisioned
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param template the generated repository
     * @param versionCommitSha the head commit of the generated repository
     * @return whether the trees match, or null when it cannot be told
     */
    private Boolean baselineMatches(PracticalChallengeEntity challenge, GitProviderPort provider,
            GitCourseConfig courseConfig, WorkspaceRepository template, String versionCommitSha) {
        if (!challenge.isPoolBase()) {
            return Boolean.FALSE;
        }
        ChallengeType type = PracticalChallengeCatalog.typeOfId(
                challenge.getChallengeType() == null ? null : challenge.getChallengeType().getId()).orElse(null);
        if (type == null) {
            return null;
        }
        try {
            ProgrammingLanguage language = AttemptStackLanguage.ofChallenge(challenge);
            ChallengeTypeEntity challengeType = challenge.getChallengeType();
            TemplateSnapshot snapshot;
            if (challengeType.getFrontendKind() != null
                    && challengeType.getFrontendKind() != FrontendKind.NONE) {
                snapshot = snapshots.snapshotForChallengeType(type, challengeType, language,
                        challenge.getOrganizationId());
            } else {
                snapshot = snapshots.snapshotForType(type, language, challenge.getOrganizationId());
            }
            ResolvedGitRef generated = provider.resolveRef(courseConfig, template.httpUrl(), versionCommitSha);
            return TemplateBaseline.matches(snapshot, generated.treeSha());
        } catch (TemplateSnapshotNotFoundException | WorkspaceNotConfiguredException noSnapshot) {
            LOG.info("No template snapshot to compare challenge {} with: {}", challenge.getId(),
                    noSnapshot.getMessage());
            return null;
        }
    }

    private void recordFailure(PracticalChallengeEntity challenge, String claimToken, RuntimeException failure) {
        ProvisioningFailure classified = ProvisioningFailure.of(failure);
        Instant now = clock.instant();
        int attempts = challenge.getProvisioningAttempts();
        boolean giveUp = !classified.retryable() || attempts >= Math.max(1, properties.getMaxAttempts());
        if (giveUp) {
            if (repository.markFailed(challenge.getId(), ProvisioningStatus.PROVISIONING,
                    ProvisioningStatus.FAILED, claimToken, classified.code().code(), now) == 0) {
                LOG.info("Challenge {} is no longer owned by this run; its failure is not recorded",
                        challenge.getId());
                return;
            }
            LOG.error("Challenge {} provisioning FAILED with {} after {} attempt(s)", challenge.getId(),
                    classified.code().code(), attempts, failure);
            return;
        }
        Duration wait = backoff(attempts, classified.retryAfterSeconds());
        if (repository.releaseForRetry(challenge.getId(), ProvisioningStatus.PROVISIONING, claimToken,
                classified.code().code(), now.plus(wait), now) == 0) {
            LOG.info("Challenge {} is no longer owned by this run; its retry is not scheduled", challenge.getId());
            return;
        }
        LOG.warn("Challenge {} provisioning attempt {}/{} failed with {}, trying again in {} ms: {}",
                challenge.getId(), attempts, properties.getMaxAttempts(), classified.code().code(),
                wait.toMillis(), failure.getMessage());
    }

    /**
     * Computes the wait before the next attempt: the initial backoff doubled for
     * every attempt already made, capped, and never shorter than what the
     * provider asked for (a rate limit hint).
     * @param attempts the attempts already made, at least one
     * @param providerHintSeconds the retry-after hint of the provider, 0 when none
     * @return the wait until the next attempt may start
     */
    Duration backoff(int attempts, long providerHintSeconds) {
        int exponent = Math.min(Math.max(0, attempts - 1), MAX_BACKOFF_EXPONENT);
        long grown = properties.getInitialBackoff().toMillis() * (long) Math.pow(BACKOFF_FACTOR, exponent);
        long capped = Math.min(properties.getMaxBackoff().toMillis(), Math.max(grown, 0L));
        return Duration.ofMillis(Math.max(capped, Duration.ofSeconds(providerHintSeconds).toMillis()));
    }

    /**
     * What a successful provisioning produced.
     * @param repositoryUrl the provider URL of the generated repository
     * @param versionCommitSha the head commit of the generated repository
     * @param baselineMatches whether the generated tree matches the snapshot, or null when unknown
     * @param testsCommitSha preserved private tests commit
     * @param componentsLayout whether the project lives under its backend component, false for a challenge
     *        without a stack and for a variant of a base provisioned before that move
     */
    private record Provisioned(String repositoryUrl, String versionCommitSha, Boolean baselineMatches,
            String testsCommitSha, boolean componentsLayout) {
    }
}
