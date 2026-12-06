package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.config.LogThrottle;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.StackTemplateLayout;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Decides which component stacks travel in a dispatch. They come only from the frozen composition of the
 * publication the attempt is pinned to, and only when {@code app.fullstack.dispatch-component-stacks} is on,
 * because the Sandbox refuses unknown members until its own release accepts them. A run that has no publication,
 * such as the run of a starter or of an editor preview, reads the same stacks from the composition of the
 * challenge at its pinned commits, so it travels exactly as a first grade would.
 *
 * <p>It also knows two consequences of a web stack that the language alone does not tell: the Sandbox grading
 * profile the stack declares in the contract (a Spring Boot service is graded with {@code java21-spring}, not with
 * the {@code java21-junit} of a Java console), and that a challenge created with a web stack must never be
 * graded as a console run, which is what a dispatch without its stacks would be.
 *
 * <p>The Sandbox refuses a dispatched component the private evaluation of the tests commit it grades with does not
 * declare. Every decision of the stacks that travel therefore keeps only the components that evaluation declares:
 * the ids a publication froze when the run uses that very commit, otherwise the ids read from the evaluation at the
 * commit the run is really sent with. Only an evaluation that cannot be read at all leaves every stack in.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.GodClass"})
public class ComponentStackDispatch {

    /** Logger of the decisions that fall back to every stack. */
    private static final Logger LOG = LoggerFactory.getLogger(ComponentStackDispatch.class);

    /** Mode the stack contract declares for a service that has to be started, not a console run. */
    private static final String HTTP_SERVICE_MODE = "HTTP_SERVICE";

    /** Deployment settings, which say whether the member is sent. */
    private final WebStackProperties properties;

    /** Finds a stack of the shared contract by id; empty when no contract is loaded. */
    private final Function<String, Optional<WebStackContract.Stack>> contract;

    /** The rules of the profile of the job and of each component. */
    private final ComponentProfileResolver profileRules;

    /** Reads the evaluation at a tests commit a publication did not freeze. */
    private final DeclaredComponentsReader declaredReader;

    /** Keeps the fallback to every stack from being logged once per dispatch. */
    private final LogThrottle fallbackLog = new LogThrottle(Duration.ofHours(1), 512);

    /**
     * Creates the decision.
     * @param webStackProperties the {@code app.fullstack} settings
     */
    public ComponentStackDispatch(WebStackProperties webStackProperties) {
        this(webStackProperties, id -> Optional.empty());
    }

    /**
     * Creates the decision with the stack contract of the deployment.
     * @param webStackProperties the {@code app.fullstack} settings
     * @param stacks the stack availability, which holds the shared contract; absent without a contract
     * @param declaredComponents reads the evaluation at a tests commit; absent without access to the tests repository
     */
    @Autowired
    public ComponentStackDispatch(WebStackProperties webStackProperties,
            ObjectProvider<WebStackAvailabilityService> stacks,
            ObjectProvider<DeclaredComponentsReader> declaredComponents) {
        this(webStackProperties, id -> Optional.ofNullable(stacks.getIfAvailable())
                .flatMap(service -> service.stackById(id)),
                (challengeId, testsSha) -> Optional.ofNullable(declaredComponents.getIfAvailable())
                        .flatMap(reader -> reader.declaredAt(challengeId, testsSha)));
    }

    /**
     * Creates the decision with an explicit contract lookup and no access to the tests repository.
     * @param webStackProperties the {@code app.fullstack} settings
     * @param contractLookup finds a stack of the contract by id
     */
    public ComponentStackDispatch(WebStackProperties webStackProperties,
            Function<String, Optional<WebStackContract.Stack>> contractLookup) {
        this(webStackProperties, contractLookup, DeclaredComponentsReader.none());
    }

    /**
     * Creates the decision with an explicit contract lookup and an explicit reader of declared components.
     * @param webStackProperties the {@code app.fullstack} settings
     * @param contractLookup finds a stack of the contract by id
     * @param declaredComponents reads the evaluation at a tests commit
     */
    public ComponentStackDispatch(WebStackProperties webStackProperties,
            Function<String, Optional<WebStackContract.Stack>> contractLookup,
            DeclaredComponentsReader declaredComponents) {
        this.properties = webStackProperties;
        this.contract = contractLookup;
        this.declaredReader = declaredComponents;
        this.profileRules = new ComponentProfileResolver(properties::isDispatchComponentStacks, contractLookup);
    }

    /**
     * A decision that never sends stacks, the behavior before the member existed.
     * @return the disabled decision
     */
    public static ComponentStackDispatch disabled() {
        return new ComponentStackDispatch(new WebStackProperties());
    }

    /**
     * Stacks to send for a frozen composition together with the tests commit the run will use. Only the stacks of
     * the components the evaluation at that commit declares travel: the ids the publication froze when the run uses
     * the commit they were read from, otherwise the ids read from the evaluation at the commit being sent. When that
     * evaluation cannot be read, every component with a stack travels.
     * @param published the frozen composition of the attempt, empty for an attempt pinned to none
     * @param challengeId the challenge whose tests repository holds the commit, null when unknown
     * @param testsShaSent the tests commit the run is sent with, null when unknown
     * @return the component stacks in composition order; empty when disabled, unpinned or no component has a stack
     */
    public List<ComponentStack> stacksOf(Optional<PublishedComposition> published, String challengeId,
            String testsShaSent) {
        return published.map(frozen -> {
            List<ComponentStack> stacks = stacksOfDocument(frozen.document());
            return stacks.isEmpty() ? stacks
                    : declaredOnly(stacks, declaredFor(frozen, challengeId, testsShaSent));
        }).orElse(List.of());
    }

    /**
     * Stacks to send for the composition of a challenge that has no publication yet, such as the run against its
     * starter or its preview of saved tests. They are read from the same document a publication would freeze, and
     * filtered like a first grade by the components the evaluation at the tests commit of the run declares.
     * @param document the public composition of the challenge, null when it could not be read
     * @param challengeId the challenge whose tests repository holds the commit, null when unknown
     * @param testsSha the tests commit the run is sent with, null when unknown
     * @return the component stacks in composition order; empty when disabled, unreadable or no component has a stack
     */
    public List<ComponentStack> stacksOf(CompositionDocument document, String challengeId, String testsSha) {
        List<ComponentStack> stacks = stacksOfDocument(document);
        return stacks.isEmpty() ? stacks : declaredOnly(stacks, declaredAt(challengeId, testsSha));
    }

    /**
     * Stacks to send for the composition of a challenge whose tests are the files of a draft that has no commit yet.
     * The components the evaluation among those files declares are the ones that travel.
     * @param document the public composition of the challenge, null when it could not be read
     * @param testsFiles the private files of the draft, which carry its evaluation
     * @return the component stacks in composition order; empty when disabled, unreadable or no component has a stack
     */
    public List<ComponentStack> stacksOf(CompositionDocument document, List<WorkspaceFile> testsFiles) {
        List<ComponentStack> stacks = stacksOfDocument(document);
        return stacks.isEmpty() ? stacks : declaredOnly(stacks,
                SuiteToComponentDerivation.declaredComponents(testsFiles == null ? List.of() : testsFiles));
    }

    /**
     * Reads the component ids the evaluation declares at a tests commit. An evaluation that is absent or that
     * cannot be read is reported once per commit and hour, without its content, and answers empty.
     * @param challengeId the challenge whose tests repository holds the commit, null when unknown
     * @param testsSha the tests commit, null when unknown
     * @return the declared ids, empty when unknown, which is never "no component is declared"
     */
    public Optional<List<String>> declaredAt(String challengeId, String testsSha) {
        if (challengeId == null || testsSha == null || testsSha.isBlank()) {
            return Optional.empty();
        }
        try {
            Optional<List<String>> declared = declaredReader.declaredAt(challengeId, testsSha);
            if (declared.isEmpty()) {
                reportFallback(challengeId, testsSha, "holds no readable evaluation that declares components", null);
            }
            return declared;
        } catch (RuntimeException unreadable) {
            reportFallback(challengeId, testsSha, "could not be read", unreadable);
            return Optional.empty();
        }
    }

    private void reportFallback(String challengeId, String testsSha, String why, RuntimeException failure) {
        if (!fallbackLog.allow(challengeId + '@' + testsSha)) {
            LOG.debug("Declared components of challenge {} at tests commit {} still unknown", challengeId, testsSha);
            return;
        }
        // Only the class of the failure: its message may come from the Git provider.
        LOG.warn("The evaluation of challenge {} at tests commit {} {}{}; every component stack is dispatched",
                challengeId, testsSha, why, failure == null ? "" : " (" + failure.getClass().getSimpleName() + ")");
    }

    private Optional<List<String>> declaredFor(PublishedComposition frozen, String challengeId, String testsSha) {
        List<String> frozenIds = frozen.declaredComponents();
        if (frozenIds != null && frozen.testsSha() != null && frozen.testsSha().equals(testsSha)) {
            return Optional.of(frozenIds);
        }
        return declaredAt(challengeId, testsSha);
    }

    private static List<ComponentStack> declaredOnly(List<ComponentStack> stacks, Optional<List<String>> declared) {
        return declared.map(ids -> stacks.stream().filter(stack -> ids.contains(stack.componentId())).toList())
                .orElse(stacks);
    }

    private List<ComponentStack> stacksOfDocument(CompositionDocument document) {
        if (!properties.isDispatchComponentStacks() || document == null || document.components() == null) {
            return List.of();
        }
        return document.components().stream()
                .filter(component -> component != null && component.stackId() != null
                        && !component.stackId().isBlank())
                .map(ComponentStackDispatch::stackOf)
                .toList();
    }

    /**
     * The Sandbox grading profile a frozen composition asks for: the one the contract declares for the first
     * component that runs as a service. Console stacks of the composition are skipped on purpose, so a composed
     * challenge never hands the console profile of one of its components to the run.
     * @param published the frozen composition of the attempt, empty for an attempt pinned to none
     * @return the stack profile, empty when no stack travels or the contract does not declare one
     */
    public Optional<String> profileOf(Optional<PublishedComposition> published) {
        return profileOfComposition(published.map(PublishedComposition::document).orElse(null));
    }

    /**
     * The Sandbox grading profile a composition asks for, under the same rule as {@link #profileOf(Optional)}. The
     * grading contract uses it with the composition being authored, before any publication freezes it.
     * @param document the composition, may be null
     * @return the stack profile, empty when no stack travels or the contract does not declare one
     */
    public Optional<String> profileOfComposition(CompositionDocument document) {
        if (!properties.isDispatchComponentStacks() || document == null || document.components() == null) {
            return Optional.empty();
        }
        return profileRules.serviceProfileOf(null, document);
    }

    /**
     * The Sandbox grading profile of the job for a frozen composition and the language of the challenge: the
     * profile of the first service stack of the composition that runs that language. A service of another language
     * is graded with its own stack profile and never decides the profile of the job.
     * @param published the frozen composition of the attempt, empty for an attempt pinned to none
     * @param language the language the challenge is graded in
     * @return the stack profile, empty when no stack of that language travels
     */
    public Optional<String> profileOf(Optional<PublishedComposition> published, ProgrammingLanguage language) {
        return profileRules.serviceProfileOf(language, published.map(PublishedComposition::document).orElse(null));
    }

    /**
     * The single place that decides the grading profile of the job and of each component.
     * @return the profile resolver of this deployment
     */
    public ComponentProfileResolver profiles() {
        return profileRules;
    }

    /**
     * The stacks and the profile of a run that has no publication, for a challenge declared with a web stack.
     * The rule lives here so a starter run, a preview and the copy of a first grade never disagree: the stacks
     * come from the composition of the challenge and the profile from the contract, and neither is guessed.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @param document the composition of the challenge, null when it could not be read
     * @param challengeId the challenge whose tests repository holds the commit, null when unknown
     * @param testsSha the tests commit the run is sent with, null when unknown
     * @return the plan, or empty when the challenge has no web stack or the stacks or the profile cannot be
     *         determined, which is a run that must not be sent
     */
    public Optional<StackPlan> planOf(String challengeStackId, CompositionDocument document, String challengeId,
            String testsSha) {
        return planOf(challengeStackId, document, () -> stacksOf(document, challengeId, testsSha));
    }

    /**
     * The plan of a run without a publication whose tests are the files of a draft that has no commit yet. It
     * follows the same rule as {@link #planOf(String, CompositionDocument, String, String)}.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @param document the composition of the challenge, null when it could not be read
     * @param testsFiles the private files of the draft, which carry its evaluation
     * @return the plan, or empty when the challenge has no web stack or the stacks or the profile cannot be
     *         determined, which is a run that must not be sent
     */
    public Optional<StackPlan> planOf(String challengeStackId, CompositionDocument document,
            List<WorkspaceFile> testsFiles) {
        return planOf(challengeStackId, document, () -> stacksOf(document, testsFiles));
    }

    private Optional<StackPlan> planOf(String challengeStackId, CompositionDocument document,
            Supplier<List<ComponentStack>> stacksOfRun) {
        if (!isWebChallenge(challengeStackId)) {
            return Optional.empty();
        }
        List<ComponentStack> stacks = stacksOfRun.get();
        Optional<String> profile = profileOfComposition(document).or(() -> webStackProfileOf(challengeStackId));
        if (stacks.isEmpty() || profile.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new StackPlan(stacks, profile.get()));
    }

    /**
     * The component stacks a run against saved tests travels with when the challenge has no web stack but its
     * composition gives a component a stack of its own, such as a JavaScript or TypeScript frontend graded with Vitest
     * next to a console backend. The backend keeps the profile of its language, as the dispatch of an attempt does.
     * Only stacks that run no service count: a service stack belongs to a challenge created with a web stack, which
     * {@link #planOf} serves, so a composition that declares one here keeps travelling without stacks, as before.
     * Like a first grade, only the components the evaluation at the tests commit declares travel.
     * @param document the composition of the challenge, null when it could not be read
     * @param challengeId the challenge whose tests repository holds the commit, null when unknown
     * @param testsSha the tests commit the run is sent with, null when unknown
     * @return empty when the composition declares no such stack, declares a service stack, or the evaluation declares
     *         none of them; otherwise the stacks that travel, an empty list when this deployment does not send
     *         component stacks, which is a run that must not be sent
     */
    public Optional<List<ComponentStack>> declaredStacksOf(CompositionDocument document, String challengeId,
            String testsSha) {
        return declaredStacksOf(document, () -> stacksOf(document, challengeId, testsSha));
    }

    /**
     * The component stacks a draft run travels with when the challenge has no web stack but its composition gives a
     * component a stack of its own. The evaluation is the one among the files of the draft.
     * @param document the composition of the challenge, null when it could not be read
     * @param testsFiles the private files of the draft, which carry its evaluation
     * @return as {@link #declaredStacksOf(CompositionDocument, String, String)}
     */
    public Optional<List<ComponentStack>> declaredStacksOf(CompositionDocument document,
            List<WorkspaceFile> testsFiles) {
        return declaredStacksOf(document, () -> stacksOf(document, testsFiles));
    }

    private Optional<List<ComponentStack>> declaredStacksOf(CompositionDocument document,
            Supplier<List<ComponentStack>> stacksOfRun) {
        if (document == null || document.components() == null) {
            return Optional.empty();
        }
        List<CompositionDocument.Component> stacked = document.components().stream()
                .filter(component -> component != null && component.stackId() != null
                        && !component.stackId().isBlank())
                .toList();
        boolean service = stacked.stream().anyMatch(component -> stackOf(component.stackId())
                .map(stack -> HTTP_SERVICE_MODE.equals(stack.mode())).orElse(true));
        if (stacked.isEmpty() || service) {
            return Optional.empty();
        }
        if (!properties.isDispatchComponentStacks()) {
            return Optional.of(List.of());
        }
        // The Sandbox refuses a component its evaluation does not declare, so one left out is not graded by this run.
        List<ComponentStack> stacks = stacksOfRun.get();
        return stacks.isEmpty() ? Optional.empty() : Optional.of(stacks);
    }

    /**
     * What a run without a publication travels with.
     * @param stacks the component stacks in composition order
     * @param profileId the Sandbox grading profile the contract declares for them
     */
    public record StackPlan(List<ComponentStack> stacks, String profileId) {

        /** Copies the stacks. */
        public StackPlan {
            stacks = List.copyOf(stacks);
        }
    }

    /**
     * The component stack of a challenge that has no frozen publication. Preview and baseline runs use it to
     * start the service and grade it with the stack profile without inventing a publication.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @param componentsLayout whether the challenge was provisioned under its backend component root
     * @return the single backend component stack, empty for no web stack, a layout that cannot express it or a
     *         deployment that does not send component stacks
     */
    public List<ComponentStack> stacksOfChallenge(String challengeStackId, boolean componentsLayout) {
        if (!properties.isDispatchComponentStacks() || !componentsLayout || !isWebChallenge(challengeStackId)) {
            return List.of();
        }
        return List.of(new ComponentStack(StackTemplateLayout.BACKEND_COMPONENT_ID, challengeStackId.trim()));
    }

    /**
     * Tells whether the contract declares a stack at all, even when it is a console stack. A challenge that names
     * an unknown stack must fail closed instead of silently running as a console.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @return true when the contract declares the stack
     */
    public boolean knowsStack(String challengeStackId) {
        return stackOf(challengeStackId).isPresent();
    }

    /**
     * Tells whether this deployment may send component stacks at all. It is the gate of
     * {@link #stacksOf(Optional, String, String)} and of {@link #profileOfComposition(CompositionDocument)}, and the dispatcher
     * refuses a challenge created with a web stack when it is off, because the run would be a console run.
     * @return true when {@code app.fullstack.dispatch-component-stacks} is on
     */
    public boolean dispatchesComponentStacks() {
        return properties.isDispatchComponentStacks();
    }

    /**
     * The Sandbox grading profile the contract declares for the web stack of a challenge, whether or not a
     * publication can send its components. The dispatch flag does not gate it: the flag only says whether
     * {@code component_stacks} may travel, and the profile is what keeps a service from being run as a console.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @return the profile of a web stack, empty for no stack, a console stack or a contract without one
     */
    public Optional<String> webStackProfileOf(String challengeStackId) {
        return stackOf(challengeStackId)
                .filter(stack -> HTTP_SERVICE_MODE.equals(stack.mode()))
                .map(WebStackContract.Stack::gradingProfile)
                .filter(profile -> profile != null && !profile.isBlank());
    }

    /**
     * Tells whether the challenge declares a web stack, which is what makes a console run a false zero.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @return true when the contract declares the stack as a service
     */
    public boolean isWebChallenge(String challengeStackId) {
        return stackOf(challengeStackId).map(stack -> HTTP_SERVICE_MODE.equals(stack.mode())).orElse(false);
    }

    /**
     * Tells whether a dispatch would grade a challenge created with a web stack as a console run. It is a
     * console run when no component stack travels (the service is never started) or when the run asks for a
     * profile other than the one the contract declares for that stack. The profile alone is not enough: the
     * contract can declare for a web stack the same profile as its language (ASP.NET declares
     * {@code dotnet10-mstest}), so a matching profile with no stacks is still a console. The dispatcher then
     * refuses the dispatch without calling the Sandbox, and the correction is closed at once as not graded for
     * a teacher. A challenge without a web stack is never affected.
     * @param challengeStackId the {@code stack_id} of the challenge, may be null
     * @param stacks the component stacks that will travel
     * @param profileId the profile the run will be asked for
     * @return true when the challenge has a web stack and no stack travels or the profile is not its stack profile
     */
    public boolean wouldGradeAWebChallengeAsAConsole(String challengeStackId, List<ComponentStack> stacks,
            String profileId) {
        return isWebChallenge(challengeStackId)
                && (stacks.isEmpty() || !matchesStackProfile(challengeStackId, profileId));
    }

    private boolean matchesStackProfile(String challengeStackId, String profileId) {
        return webStackProfileOf(challengeStackId).map(profile -> profile.equals(profileId)).orElse(false);
    }

    private Optional<WebStackContract.Stack> stackOf(String challengeStackId) {
        if (challengeStackId == null || challengeStackId.isBlank()) {
            return Optional.empty();
        }
        return contract.apply(challengeStackId.trim());
    }

    private static ComponentStack stackOf(CompositionDocument.Component component) {
        return new ComponentStack(component.id(), component.stackId());
    }
}
