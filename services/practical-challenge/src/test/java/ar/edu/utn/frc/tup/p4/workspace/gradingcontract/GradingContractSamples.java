package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

/**
 * Real grading content copied from two challenge repositories, so the contract is pinned against what teachers and
 * templates actually produce.
 *
 * <ul>
 * <li>{@code prueba-final-c-sqlite-js-ramiroreyna421291}, branch {@code tests}: a stack composition (api on
 * {@code aspnet-core-efcore-sqlite} plus a web support component) whose grading.yml lacked
 * {@code suite_to_component} until commit {@code ec78de92} added it by hand.</li>
 * <li>{@code test-ingreso-async-ramiroreyna421291} at {@code 390b6cf5}: a Spring Boot template whose grading.yml
 * declares {@code java21-spring}, rejected by the Sandbox for jobs dispatched as {@code java21-junit}.</li>
 * </ul>
 */
final class GradingContractSamples {

    /** grading.yml of the C# composition before the manual fix (commit {@code 5f40bc4d}). */
    static final String CSHARP_GRADING_BEFORE_FIX = """
            schemaVersion: 1
            profile: dotnet10-mstest
            limits:
              timeoutSec: 60
              memoryMb: 512
            suites:
              - id: students
                name: Students by prefix
                points: 100
                visibility: score
                select:
                  classes: [Exercise.Hidden.StudentQueryTests]
                scoring: proportional
            """;

    /** grading.yml of the C# composition after the manual fix (commit {@code ec78de92}). */
    static final String CSHARP_GRADING_AFTER_FIX = CSHARP_GRADING_BEFORE_FIX + """
            suite_to_component:
              students: api
            """;

    /** tests/composition-evaluation.json of the C# composition. */
    static final String CSHARP_EVALUATION = """
            {
              "composition_version" : 2,
              "selected_components" : [ "api" ],
              "components" : [ {
                "component_id" : "api",
                "hidden_tests" : [ ]
              } ]
            }
            """;

    /** .tpi/composition.json of the C# composition: api with a stack, web as a support component. */
    static final String CSHARP_COMPOSITION = """
            {
              "composition_version" : 2,
              "catalog_version" : 1,
              "components" : [ {
                "id" : "api",
                "technology_id" : "csharp",
                "runtime_ref" : "dotnet",
                "function" : "BACKEND",
                "mode" : "HTTP_SERVICE",
                "root" : "components/api",
                "tasks" : [ { "id" : "run", "kind" : "RUN" }, { "id" : "test", "kind" : "TEST" } ],
                "depends_on" : [ ],
                "tests" : [ { "id" : "unit", "task" : "test", "path" : "components/api/visible" } ],
                "stack_id" : "aspnet-core-efcore-sqlite"
              }, {
                "id" : "web",
                "technology_id" : "javascript",
                "runtime_ref" : "node",
                "function" : "FRONTEND",
                "mode" : "BROWSER_DEV_SERVER",
                "root" : "frontend",
                "tasks" : [ { "id" : "run", "kind" : "RUN" } ],
                "depends_on" : [ ],
                "tests" : [ ]
              } ]
            }
            """;

    /** tests/grading.yml of the Spring Boot template at {@code 390b6cf5}. */
    static final String SPRING_GRADING = """
            schemaVersion: 1
            profile: java21-spring
            limits:
              timeoutSec: 60
              memoryMb: 512
            suites:
              - id: students
                name: Students by prefix
                points: 100
                visibility: score
                select:
                  classes: [ar.edu.utn.hidden.StudentPrefixHiddenTest]
                scoring: proportional
            """;

    /** A composition whose api component carries the {@code spring-boot} web stack. */
    static final String SPRING_COMPOSITION = CSHARP_COMPOSITION.replace("\"csharp\"", "\"java\"")
            .replace("\"dotnet\"", "\"java\"").replace("aspnet-core-efcore-sqlite", "spring-boot");

    private GradingContractSamples() {
    }
}
