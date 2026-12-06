package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.EvaluationDocumentWriter;
import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Gives a Spring Boot bug-fixing challenge a valid starter. The Spring Boot base templates ship a generic exercise
 * ({@code StudentService}) whose private test passes on its own code, so no test detects a bug and the first draft
 * preview could never be valid. Like the plain Java bug-fixing challenge, which gets a seeded bug, a Spring Boot one
 * gets the shipping-cost exercise of the editor's prepared sample: the comparison at the free-shipping threshold is
 * wrong, the private boundary tests fail on it and the private rule tests pass.
 *
 * <p>It runs after the stack layout, so the module already sits under {@code components/api}. The private tests go
 * straight to the backend component's folder, where the Sandbox reads them; the template's own hidden tests and
 * reference are removed from both the classic and the component folder, because they test the exercise that is
 * replaced and would no longer compile. The project around the exercise (build, application class, properties,
 * persistence files, composition and evaluation) is kept as the stack ships it.
 *
 * <p>The seed is idempotent and conservative: a module that holds neither the generic exercise nor the seeded one is
 * left as it is. The two branches are written by two commits, main first, so a failure between them leaves the
 * seeded exercise next to the private tests of the generic one; a retry that finds main seeded and the tests branch
 * without the seeded private tests writes the tests commit alone.
 *
 * <p>With a JavaScript or TypeScript frontend that is graded too, the tests commit also gives the frontend its own
 * hidden Vitest test (it passes on the template, like the one of {@link GradedFrontendBugFixSeed}), selects the
 * frontend component in the private evaluation next to the backend one, and splits the points of the grading file
 * between both: the backend suites are rescaled to 50 and the frontend suite takes the other 50. The main commit is
 * the same with or without a graded frontend, because the stack layout already placed the frontend in
 * {@code frontend/} with its public composition. Without a graded frontend (none, Angular) the output is unchanged.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
final class SpringBootBugFixSeed {

    /** The web stacks whose base template ships the generic Spring Boot exercise. */
    static final Set<String> STACKS = Set.of("spring-boot", "spring-boot-jpa-h2");

    /** Folder of the backend module. */
    private static final String ROOT = StackTemplateLayout.BACKEND_ROOT + "/";

    /** Folder of the generic exercise of the base template. */
    private static final String GENERIC_EXERCISE = ROOT + "src/main/java/ar/edu/utn/student/";

    /** Folder of the visible tests of the module. */
    private static final String VISIBLE_TESTS = ROOT + "src/test/java/ar/edu/utn/visible/";

    /** Classic folder of the hidden tests, before the stack layout moves them. */
    private static final String CLASSIC_HIDDEN = "tests/src/test/java/ar/edu/utn/hidden/";

    /** Folder of the hidden tests of the backend component. */
    private static final String COMPONENT_HIDDEN = "tests/" + ROOT + "src/test/java/ar/edu/utn/hidden/";

    /** Reference solutions of the template's exercise. */
    private static final String REFERENCE = "tests/reference/";

    /** File that holds the deliberate defect. */
    static final String CALCULATOR = ROOT + "src/main/java/ar/edu/utn/shipping/ShippingCalculator.java";

    /** Public regression test of the seeded exercise. */
    private static final String VISIBLE_TEST = VISIBLE_TESTS + "ShippingCalculatorVisibleTest.java";

    /** Private test that fails on the seeded defect. */
    private static final String BOUNDARY_TEST = COMPONENT_HIDDEN + "ShippingBoundaryTest.java";

    /** Private test of the rules the seeded defect does not break. */
    private static final String RULES_TEST = COMPONENT_HIDDEN + "ShippingRulesTest.java";

    /** Grading file on the tests branch. */
    private static final String GRADING_FILE = SuiteToComponentDerivation.GRADING_PATH;

    /** Line that opens the list of suites in a grading file. */
    private static final String SUITES_LINE = "suites:";

    /** Author of the platform commits, as the other provisioning seeds name it. */
    private static final String AUTHOR = "Platform";

    /** E-mail of the platform commits. */
    private static final String EMAIL = "platform@localhost";

    /** Starter of the exercise, with the comparison at the free-shipping threshold off by one. */
    private static final String CALCULATOR_SOURCE = """
            package ar.edu.utn.shipping;

            // Computes the shipping cost of a cart in integer cents, so no rounding is involved.
            public final class ShippingCalculator {

                // Standard shipping fee, in cents.
                private static final int standardFeeCents = 799;

                // Surcharge of the express service, in cents. It is charged on every express order.
                private static final int expressSurchargeCents = 1500;

                // Cart total from which the standard fee is waived, in cents.
                private static final int freeShippingThresholdCents = 5000;

                private ShippingCalculator() {
                }

                // Returns what the customer pays for shipping. A negative total is rejected.
                public static int shippingCostCents(int cartTotalCents, boolean express) {
                    if (cartTotalCents < 0) {
                        throw new IllegalArgumentException("The cart total cannot be negative");
                    }
                    int standard = qualifiesForFreeShipping(cartTotalCents) ? 0 : standardFeeCents;
                    return express ? standard + expressSurchargeCents : standard;
                }

                // Whether the cart total waives the standard fee.
                static boolean qualifiesForFreeShipping(int cartTotalCents) {
                    return cartTotalCents > freeShippingThresholdCents;
                }
            }
            """;

    /** Public tests of the exercise, which pass on the starter. */
    private static final String VISIBLE_TEST_SOURCE = """
            package ar.edu.utn.visible;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import ar.edu.utn.shipping.ShippingCalculator;
            import org.junit.jupiter.api.Test;

            class ShippingCalculatorVisibleTest {

                @Test
                void aSmallCartPaysTheStandardFee() {
                    assertEquals(799, ShippingCalculator.shippingCostCents(1999, false));
                }

                @Test
                void aLargeCartShipsForFree() {
                    assertEquals(0, ShippingCalculator.shippingCostCents(12000, false));
                }
            }
            """;

    /** Private tests at the threshold, which fail on the starter: they detect the bug. */
    private static final String BOUNDARY_TEST_SOURCE = """
            package ar.edu.utn.hidden;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import ar.edu.utn.shipping.ShippingCalculator;
            import org.junit.jupiter.api.Test;

            class ShippingBoundaryTest {

                @Test
                void aCartExactlyAtTheThresholdShipsForFree() {
                    assertEquals(0, ShippingCalculator.shippingCostCents(5000, false));
                }

                @Test
                void expressAtTheThresholdPaysOnlyTheSurcharge() {
                    assertEquals(1500, ShippingCalculator.shippingCostCents(5000, true));
                }

                @Test
                void oneCentBelowTheThresholdStillPaysTheStandardFee() {
                    assertEquals(799, ShippingCalculator.shippingCostCents(4999, false));
                }
            }
            """;

    /** Private tests of the other rules, which pass on the starter. */
    private static final String RULES_TEST_SOURCE = """
            package ar.edu.utn.hidden;

            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertThrows;

            import ar.edu.utn.shipping.ShippingCalculator;
            import org.junit.jupiter.api.Test;

            class ShippingRulesTest {

                @Test
                void expressAddsTheSurchargeToTheStandardFee() {
                    assertEquals(2299, ShippingCalculator.shippingCostCents(1000, true));
                }

                @Test
                void expressOnALargeCartPaysOnlyTheSurcharge() {
                    assertEquals(1500, ShippingCalculator.shippingCostCents(9000, true));
                }

                @Test
                void anEmptyCartPaysTheStandardFee() {
                    assertEquals(799, ShippingCalculator.shippingCostCents(0, false));
                }

                @Test
                void aNegativeTotalIsRejected() {
                    assertThrows(IllegalArgumentException.class, () -> ShippingCalculator.shippingCostCents(-1, false));
                }

                @Test
                void aVeryLargeCartDoesNotOverflow() {
                    assertEquals(0, ShippingCalculator.shippingCostCents(Integer.MAX_VALUE, false));
                    assertEquals(1500, ShippingCalculator.shippingCostCents(Integer.MAX_VALUE, true));
                }
            }
            """;

    /**
     * Suites of the grading file that select the private tests of the exercise, with the points of the boundary
     * and the rules suites as {@code %1$d} and {@code %2$d}.
     */
    private static final String SUITES = """
            suites:
              - id: boundary
                name: "Free shipping threshold"
                points: %1$d
                visibility: score
                scoring: all_or_nothing
                select:
                  classes:
                    - ar.edu.utn.hidden.ShippingBoundaryTest

              - id: rules
                name: "Shipping rules"
                points: %2$d
                visibility: score
                scoring: proportional
                select:
                  classes:
                    - ar.edu.utn.hidden.ShippingRulesTest
            """;

    /** Folder of the hidden Vitest files of the frontend component, relative to its tests root. */
    private static final String FRONTEND_HIDDEN = "tests/hidden/";
    /** Root of the frontend component, where the stack layout leaves the frontend. */
    private static final String FRONTEND_ROOT = "frontend";
    /** Points of the whole grading file: the Sandbox refuses one whose suites add up to anything else. */
    static final int TOTAL_POINTS = 100;
    /** Points of the frontend suite when the frontend is graded; the backend suites share the rest. */
    static final int FRONTEND_POINTS = 50;
    /** Share of the backend points the boundary suite takes, in percent; the rules suite takes the rest. */
    private static final int BOUNDARY_PERCENT = 40;

    private SpringBootBugFixSeed() {
    }

    /**
     * Tells whether a stack ships the generic Spring Boot exercise this seed replaces.
     * @param stackId the stack of the challenge, null when it has none
     * @return true for Spring Boot with or without the database
     */
    static boolean seeds(String stackId) {
        return stackId != null && STACKS.contains(stackId);
    }

    /**
     * Creates the commits that replace the generic exercise with the seeded bug.
     * @param mainFiles the files of the main branch, after the stack layout
     * @param testsFiles the files of the tests branch, with the {@code tests/} prefix
     * @return the commits still to write: both for a module with the generic exercise, the tests one alone when
     *         main was seeded and the tests branch was not, none when both are seeded or the module is neither
     */
    static List<CommitCommand> commands(List<WorkspaceFile> mainFiles, List<WorkspaceFile> testsFiles) {
        return commands(mainFiles, testsFiles, FrontendKind.NONE);
    }

    /**
     * Creates the commits that replace the generic exercise with the seeded bug, grading the frontend too when it is
     * one a runner grades.
     * @param mainFiles the files of the main branch, after the stack layout
     * @param testsFiles the files of the tests branch, with the {@code tests/} prefix
     * @param kind the frontend of the challenge, null or none for no frontend; only JavaScript and TypeScript are
     *        graded
     * @return the commits still to write: both for a module with the generic exercise, the tests one alone when
     *         main was seeded and the tests branch was not (or lacks the hidden test of a graded frontend), none
     *         when both are seeded or the module is neither
     */
    static List<CommitCommand> commands(List<WorkspaceFile> mainFiles, List<WorkspaceFile> testsFiles,
            FrontendKind kind) {
        List<WorkspaceFile> main = mainFiles == null ? List.of() : mainFiles;
        List<WorkspaceFile> tests = testsFiles == null ? List.of() : testsFiles;
        Placement evaluation = Placement.of(main, tests, kind);
        boolean generic = main.stream().anyMatch(file -> file.path().startsWith(GENERIC_EXERCISE));
        boolean seedsMain = generic && !hasPath(main, CALCULATOR);
        // The main commit is atomic: the seeded exercise without the generic one is a main this seed already wrote.
        boolean mainSeeded = !generic && hasPath(main, CALCULATOR) && hasPath(main, VISIBLE_TEST);
        boolean completesTests = mainSeeded
                && (!holdsSeededTests(tests, evaluation.graded(), kind) || evaluation.testsPending());
        boolean updatesMain = seedsMain || mainSeeded && evaluation.mainPending();
        List<CommitCommand> commands = new ArrayList<>();
        if (updatesMain) {
            commands.add(mainCommit(main, seedsMain, evaluation.mainUpdate()));
        }
        if (seedsMain || completesTests) {
            commands.add(testsCommit(tests, evaluation.graded() ? kind : FrontendKind.NONE, evaluation.effective(),
                    evaluation.onTests()));
        }
        return commands;
    }

    /**
     * Where the private evaluation lives and what it still needs. Provisioning leaves it where the stack layout wrote
     * it, on main, and the sanitizer moves it to the tests branch only afterwards, copying a file the tests branch
     * lacks and refusing one it holds with other content. So it is read and updated in place: on main before the
     * move, on the tests branch after it, and on both, identically, when a cut sanitization left a copy on each.
     * @param graded whether the frontend is graded: a JavaScript or TypeScript one with a readable evaluation
     * @param main the evaluation main holds, empty when it holds none
     * @param tests the evaluation the tests branch holds, empty when it holds none
     */
    private record Placement(boolean graded, Optional<EvaluationDocument> main, Optional<EvaluationDocument> tests) {

        static Placement of(List<WorkspaceFile> mainFiles, List<WorkspaceFile> testsFiles, FrontendKind kind) {
            Optional<EvaluationDocument> onMain = evaluationOf(mainFiles);
            Optional<EvaluationDocument> onTests = evaluationOf(testsFiles);
            return new Placement(GradedFrontendBugFixSeed.grades(kind)
                    && (onMain.isPresent() || onTests.isPresent()), onMain, onTests);
        }

        /** @return whether main holds an evaluation that does not select the frontend yet */
        boolean mainPending() {
            return graded && main.filter(evaluation -> !selectsFrontend(evaluation)).isPresent();
        }

        /** @return whether the tests branch holds an evaluation that does not select the frontend yet */
        boolean testsPending() {
            return graded && tests.filter(evaluation -> !selectsFrontend(evaluation)).isPresent();
        }

        /** @return the evaluation of main to update in the main commit, empty when main needs none */
        Optional<EvaluationDocument> mainUpdate() {
            return mainPending() ? main : Optional.empty();
        }

        /** @return whether the tests commit writes the evaluation, because the tests branch holds one */
        boolean onTests() {
            return graded && tests.isPresent();
        }

        /** @return the effective evaluation selecting the frontend, empty when the frontend is not graded */
        Optional<EvaluationDocument> effective() {
            return graded ? main.or(() -> tests).map(SpringBootBugFixSeed::withFrontend) : Optional.empty();
        }
    }

    /**
     * Tells whether the tests branch already holds the private tests of the seeded exercise, which one commit writes.
     * @param tests the files of the tests branch
     * @param frontend whether the frontend is graded
     * @param kind the frontend of the challenge
     * @return true when both seeded private tests are there, and the hidden test of the frontend too when it is
     *         graded
     */
    private static boolean holdsSeededTests(List<WorkspaceFile> tests, boolean frontend, FrontendKind kind) {
        return hasPath(tests, BOUNDARY_TEST) && hasPath(tests, RULES_TEST)
                && (!frontend || hasPath(tests, frontendTestPath(kind)));
    }

    /**
     * Tells whether an evaluation already selects the frontend component.
     * @param evaluation the private evaluation
     * @return true when the frontend is among the selected components
     */
    private static boolean selectsFrontend(EvaluationDocument evaluation) {
        return evaluation.selectedComponents() != null
                && evaluation.selectedComponents().contains(GradedFrontendBugFixSeed.FRONTEND_ID);
    }

    /**
     * Reads the private evaluation a branch holds, at the same path on both branches.
     * @param files the files of the branch
     * @return the evaluation, empty when the branch has none or it cannot be read
     */
    private static Optional<EvaluationDocument> evaluationOf(List<WorkspaceFile> files) {
        String raw = contentAt(files, EvaluationDocument.PATH);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(CompositionParser.parseEvaluation(raw.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * The hidden Vitest file of the frontend, in the tests root of the frontend component.
     * @param kind the frontend of the challenge, JavaScript or TypeScript
     * @return the path on the tests branch
     */
    private static String frontendTestPath(FrontendKind kind) {
        return EvaluationDocument.HIDDEN_ROOT + GradedFrontendBugFixSeed.FRONTEND_ID + "/" + FRONTEND_HIDDEN
                + "bug-fix" + (kind == FrontendKind.TYPESCRIPT ? ".test.ts" : ".test.js");
    }

    /**
     * The main commit: the seeded exercise in place of the generic one and its visible tests, and the evaluation
     * that also selects the frontend when main still holds it, so the sanitizer moves that one and no other.
     * @param main the files of the main branch
     * @param seedsExercise whether the generic exercise is replaced
     * @param evaluation the evaluation main holds and that must select the frontend, empty when none is updated
     * @return the commit
     */
    private static CommitCommand mainCommit(List<WorkspaceFile> main, boolean seedsExercise,
            Optional<EvaluationDocument> evaluation) {
        List<String> mainDeleted = seedsExercise ? main.stream().map(WorkspaceFile::path)
                .filter(path -> path.startsWith(GENERIC_EXERCISE) || path.startsWith(VISIBLE_TESTS))
                .toList() : List.of();
        List<WorkspaceFile> mainWritten = new ArrayList<>();
        if (seedsExercise) {
            mainWritten.add(new WorkspaceFile(CALCULATOR, CALCULATOR_SOURCE));
            mainWritten.add(new WorkspaceFile(VISIBLE_TEST, VISIBLE_TEST_SOURCE));
        }
        evaluation.ifPresent(current -> mainWritten.add(new WorkspaceFile(EvaluationDocument.PATH,
                EvaluationDocumentWriter.write(withFrontend(current)))));
        return new CommitCommand(WorkspaceService.MAIN_BRANCH,
                "Seed the bug-fixing exercise of the Spring Boot module", AUTHOR, EMAIL, mainWritten, mainDeleted);
    }

    /**
     * The commit that replaces the private tests, the reference and the suites of the generic exercise.
     * @param tests the files of the tests branch, with the {@code tests/} prefix
     * @param kind the frontend graded next to the backend, none when only the backend is graded; a graded one adds
     *        its hidden test and its suite
     * @param evaluation the effective evaluation, already selecting the frontend, wherever it lives; empty when the
     *        frontend is not graded. The suite map is derived with it even while it is still on main
     * @param writesEvaluation whether the tests branch holds the evaluation, so this commit writes it
     * @return the commit
     */
    private static CommitCommand testsCommit(List<WorkspaceFile> tests, FrontendKind kind,
            Optional<EvaluationDocument> evaluation, boolean writesEvaluation) {
        List<WorkspaceFile> hidden = new ArrayList<>(List.of(new WorkspaceFile(BOUNDARY_TEST, BOUNDARY_TEST_SOURCE),
                new WorkspaceFile(RULES_TEST, RULES_TEST_SOURCE)));
        List<WorkspaceFile> beside = new ArrayList<>();
        List<WorkspaceFile> derivationOnly = new ArrayList<>();
        if (evaluation.isPresent()) {
            hidden.add(new WorkspaceFile(frontendTestPath(kind), GradedFrontendBugFixSeed.frontendTestSource()));
            WorkspaceFile written = new WorkspaceFile(EvaluationDocument.PATH,
                    EvaluationDocumentWriter.write(evaluation.get()));
            (writesEvaluation ? beside : derivationOnly).add(written);
        }
        List<String> testsDeleted = tests.stream().map(WorkspaceFile::path)
                .filter(path -> path.startsWith(CLASSIC_HIDDEN) || path.startsWith(COMPONENT_HIDDEN)
                        || path.startsWith(REFERENCE))
                .filter(path -> hidden.stream().noneMatch(file -> file.path().equals(path)))
                .toList();
        String grading = grading(contentAt(tests, GRADING_FILE), evaluation.isPresent() ? kind : FrontendKind.NONE);
        List<WorkspaceFile> resultingTests = new ArrayList<>(tests.stream()
                .filter(file -> !testsDeleted.contains(file.path()) && !GRADING_FILE.equals(file.path()))
                .filter(file -> hidden.stream().noneMatch(seed -> seed.path().equals(file.path()))
                        && beside.stream().noneMatch(seed -> seed.path().equals(file.path()))
                        && derivationOnly.stream().noneMatch(seed -> seed.path().equals(file.path())))
                .toList());
        resultingTests.addAll(hidden);
        resultingTests.addAll(beside);
        // The tests branch the sanitizer completes: the evaluation that is still on main joins it there.
        resultingTests.addAll(derivationOnly);
        resultingTests.add(new WorkspaceFile(GRADING_FILE, grading));
        List<WorkspaceFile> testsWritten = new ArrayList<>(hidden);
        testsWritten.addAll(beside);
        testsWritten.add(new WorkspaceFile(GRADING_FILE, mapped(resultingTests).orElse(grading)));
        return new CommitCommand(WorkspaceService.TESTS_BRANCH, "Seed the private tests that detect the bug",
                AUTHOR, EMAIL, testsWritten, testsDeleted);
    }

    /**
     * The grading file with the suites of the seeded exercise. What the template writes before its suites (schema,
     * profile, image, limits) is kept as it is; the suites are replaced, because they select the generic exercise.
     * @param current the grading file of the template, null when it has none
     * @param kind the frontend whose suite is added, none for the backend suites alone
     * @return the new grading file, without the map of suites to components
     */
    private static String grading(String current, FrontendKind kind) {
        String header = Optional.ofNullable(current).map(text -> {
            int suites = text.indexOf(SUITES_LINE);
            return suites < 0 ? text : text.substring(0, suites);
        }).orElse("schemaVersion: 1\nprofile: java21-spring\n");
        return (header.isEmpty() || header.endsWith("\n") ? header : header + "\n") + suitesOf(kind);
    }

    /**
     * The suites of the grading file: the two backend ones, or, with a graded frontend, the backend ones rescaled to
     * half the points next to a frontend suite that selects the hidden Vitest file and takes the other half.
     * @param kind the frontend of the challenge
     * @return the {@code suites:} section
     */
    private static String suitesOf(FrontendKind kind) {
        if (!GradedFrontendBugFixSeed.grades(kind)) {
            return backendSuites(TOTAL_POINTS);
        }
        String frontendTest = FRONTEND_HIDDEN + "bug-fix"
                + (kind == FrontendKind.TYPESCRIPT ? ".test.ts" : ".test.js");
        return backendSuites(TOTAL_POINTS - FRONTEND_POINTS) + """
                  - id: frontend
                    name: "Frontend tests"
                    points: %d
                    visibility: score
                    scoring: proportional
                    select:
                      classes: ["%s"]
                """.formatted(FRONTEND_POINTS, frontendTest);
    }

    /**
     * The two backend suites, sharing the backend points: the boundary suite takes its share and the rules suite
     * the rest, so the two always add up to what they were given.
     * @param backendPoints the points of the backend suites together
     * @return the {@code suites:} section with the backend suites
     */
    private static String backendSuites(int backendPoints) {
        int boundary = backendPoints * BOUNDARY_PERCENT / TOTAL_POINTS;
        return SUITES.formatted(boundary, backendPoints - boundary);
    }

    /**
     * The private evaluation with the frontend component selected next to the ones it already selects, rooted in
     * the frontend folder the stack layout gave it. What the evaluation already says is kept.
     * @param current the evaluation of the tests branch
     * @return the evaluation that also grades the frontend
     */
    private static EvaluationDocument withFrontend(EvaluationDocument current) {
        List<String> selected = new ArrayList<>(current.selectedComponents() == null ? List.of()
                : current.selectedComponents());
        if (!selected.contains(GradedFrontendBugFixSeed.FRONTEND_ID)) {
            selected.add(GradedFrontendBugFixSeed.FRONTEND_ID);
        }
        List<EvaluationDocument.ComponentEvaluation> components = new ArrayList<>(current.components() == null
                ? List.of() : current.components());
        boolean declared = components.stream()
                .anyMatch(component -> GradedFrontendBugFixSeed.FRONTEND_ID.equals(component.componentId()));
        if (!declared) {
            components.add(new EvaluationDocument.ComponentEvaluation(GradedFrontendBugFixSeed.FRONTEND_ID,
                    FRONTEND_ROOT, List.of()));
        }
        return new EvaluationDocument(current.compositionVersion(), selected, components);
    }

    /**
     * The grading file with the map of suites to components, when the evaluation selects components.
     * @param testsBranch the files the tests branch will hold
     * @return the mapped grading file, empty when nothing is mapped
     */
    private static Optional<String> mapped(List<WorkspaceFile> testsBranch) {
        try {
            return SuiteToComponentDerivation.derive(testsBranch);
        } catch (GradingSuiteMappingException unmapped) {
            // The grading contract of the first save reports it with the professor's context.
            return Optional.empty();
        }
    }

    private static String contentAt(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content).findFirst()
                .orElse(null);
    }

    private static boolean hasPath(List<WorkspaceFile> files, String path) {
        return files.stream().anyMatch(file -> path.equals(file.path()));
    }
}
