package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentProfileResolver.ComponentProfile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver.StackState;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractInput.DispatchExpectation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The profile half of the contract. The Sandbox accepts a job with the profile Practical sends and then reads
 * {@code grading.yml} against that profile only ({@code GradingProfileLimitPolicy.frozen}): a descriptor that
 * declares another profile fails every run as {@code invalid_grading_config} before anything executes. Practical
 * keeps choosing the profile itself (from the toolchain of the language or the declared web stack); this check
 * only makes a disagreement visible while the teacher can still fix it.
 *
 * <p>A challenge created with a web service stack is refused by the dispatcher when the deployment cannot send its
 * component stacks ({@code app.fullstack.dispatch-component-stacks}), because the run would grade the service as a
 * console; that state is reported on its own, since no {@code grading.yml} can satisfy it.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class DispatchProfileCheck implements GradingContractCheck {

    /** Profiles from which the components of a job are graded apart. */
    private static final int MIN_DISTINCT_PROFILES = 2;

    @Override
    public List<GradingContractProblem> check(GradingContractInput input) {
        DispatchExpectation dispatch = input.dispatch();
        if (dispatch == null || !dispatch.applies()) {
            return List.of();
        }
        if (dispatch.stackState() == StackState.DISPATCH_DISABLED) {
            return List.of(new GradingContractProblem(GradingContractProblem.WEB_STACK_NOT_DISPATCHED,
                    "el desafío se creó con " + dispatch.source() + ", pero este deployment no despacha los stacks "
                            + "de los componentes (app.fullstack.dispatch-component-stacks está apagado), así que "
                            + "Practical correría el servicio como consola y rechazaría cada entrega. Un "
                            + "administrador tiene que habilitar el despacho de stacks"));
        }
        if (dispatch.stackState() == StackState.NOT_COMPOSED) {
            return List.of(new GradingContractProblem(GradingContractProblem.WEB_STACK_NOT_COMPOSED,
                    "el desafío se creó con " + dispatch.source() + ", pero " + CompositionDocument.PATH
                            + " no tiene un componente con ese stack: Practical no puede levantar el servicio y "
                            + "rechazaría cada entrega sin corregirla. Agregá el componente del stack a la composición"));
        }
        String declared = input.descriptor().profile();
        if (declared == null) {
            return List.of(new GradingContractProblem(GradingContractProblem.PROFILE_MISSING,
                    "falta profile" + suggestion(dispatch)));
        }
        if (dispatch.profile() == null) {
            return List.of(new GradingContractProblem(GradingContractProblem.PROFILE_UNRESOLVED,
                    "declara profile '" + declared + "', pero no hay un perfil de corrección habilitado para "
                            + dispatch.source() + ", así que el desafío no se puede corregir"));
        }
        if (!declared.equals(dispatch.profile())) {
            return List.of(new GradingContractProblem(GradingContractProblem.PROFILE_MISMATCH,
                    "declara profile '" + declared + "', pero Practical corrige este desafío con '"
                            + dispatch.profile() + "' por " + dispatch.source() + ". El Sandbox rechazaría cada "
                            + "entrega: cambiá profile a '" + dispatch.profile() + "' o creá el desafío con el "
                            + "lenguaje o el stack que use '" + declared + "'"));
        }
        return componentProblems(input, dispatch);
    }

    // Each selected component is graded with the profile of its own stack, so the profile of grading.yml is only the
    // primary one. The Sandbox reads the components with their own profile only from a v3 manifest, which needs the
    // source_root of every selected component; without it the job falls back to the primary profile for all of them.
    private static List<GradingContractProblem> componentProblems(GradingContractInput input,
            DispatchExpectation dispatch) {
        List<ComponentProfile> components = distinct(dispatch.components());
        List<GradingContractProblem> problems = new ArrayList<>();
        for (ComponentProfile component : components) {
            if (component.profile() == null) {
                problems.add(new GradingContractProblem(GradingContractProblem.PROFILE_UNRESOLVED,
                        "el componente '" + component.componentId() + "' declara el stack '" + component.stackId()
                                + "', pero no hay un perfil de corrección habilitado para ese stack, así que el "
                                + "componente no se puede corregir"));
            } else if (component.stackRequired()) {
                problems.add(new GradingContractProblem(GradingContractProblem.COMPONENT_STACK_REQUIRED,
                        "el componente '" + component.componentId() + "' no declara un stack, pero corre un "
                                + "lenguaje distinto del desafío: heredaría el perfil '" + dispatch.profile()
                                + "' y el Sandbox lo corregiría con un runner que no es el suyo. Asignale un stack "
                                + "que corra su lenguaje o no lo selecciones"));
            }
        }
        if (!problems.isEmpty()) {
            return problems;
        }
        Set<String> distinct = new LinkedHashSet<>();
        distinct.add(dispatch.profile());
        components.forEach(component -> distinct.add(component.profile()));
        Set<String> intended = new LinkedHashSet<>();
        intended.add(dispatch.profile());
        components.forEach(component -> intended.add(component.stackProfile() == null ? dispatch.profile()
                : component.stackProfile()));
        if (!dispatch.stacksTravel() && intended.size() >= MIN_DISTINCT_PROFILES) {
            return List.of(new GradingContractProblem(GradingContractProblem.COMPONENT_STACKS_NOT_DISPATCHED,
                    "los componentes seleccionados necesitan perfiles distintos (" + String.join(", ", intended)
                            + "), pero este deployment no despacha los stacks de los componentes "
                            + "(app.fullstack.dispatch-component-stacks está apagado), así que el Sandbox "
                            + "corregiría todos con el perfil '" + dispatch.profile() + "'. Un administrador tiene "
                            + "que habilitar el despacho de stacks"));
        }
        // The Sandbox caps the selection only when it grades per component, which a job does once every selected
        // component declares a source_root; without one it grades the job as a whole and the cap never applies.
        boolean perComponent = distinct.size() >= MIN_DISTINCT_PROFILES
                || components.stream().allMatch(component -> hasSourceRoot(input.evaluation(), component.componentId()));
        if (perComponent && components.size() > CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS) {
            problems.add(new GradingContractProblem(GradingContractProblem.COMPONENT_LIMIT_EXCEEDED,
                    "los componentes seleccionados se corrigen uno por uno (perfiles: " + String.join(", ", distinct)
                            + ") pero son " + components.size() + " y el Sandbox corrige como máximo "
                            + CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS + " componentes"));
        }
        if (distinct.size() < MIN_DISTINCT_PROFILES) {
            return problems;
        }
        List<String> withoutRoot = components.stream().map(ComponentProfile::componentId)
                .filter(id -> !hasSourceRoot(input.evaluation(), id)).toList();
        if (!withoutRoot.isEmpty()) {
            problems.add(new GradingContractProblem(GradingContractProblem.COMPONENT_SOURCE_ROOT_MISSING,
                    "los componentes seleccionados se corrigen con perfiles distintos (" + String.join(", ", distinct)
                            + "), así que " + EvaluationDocument.PATH + " tiene que declarar source_root en cada "
                            + "componente seleccionado; falta en: " + String.join(", ", withoutRoot)
                            + ". Sin source_root el Sandbox corrige todos con el perfil '" + dispatch.profile()
                            + "' y rechaza los demás"));
        }
        return problems;
    }

    // A component selected twice is one component: the Sandbox grades it once.
    private static List<ComponentProfile> distinct(List<ComponentProfile> components) {
        Set<String> seen = new LinkedHashSet<>();
        return components.stream().filter(component -> seen.add(component.componentId())).toList();
    }

    private static boolean hasSourceRoot(EvaluationDocument evaluation, String componentId) {
        return evaluation != null && evaluation.components() != null && evaluation.components().stream()
                .anyMatch(entry -> entry != null && componentId.equals(entry.componentId())
                        && entry.sourceRoot() != null && !entry.sourceRoot().isBlank());
    }

    private static String suggestion(DispatchExpectation dispatch) {
        return dispatch.profile() == null ? "" : ": declará profile: " + dispatch.profile();
    }
}
