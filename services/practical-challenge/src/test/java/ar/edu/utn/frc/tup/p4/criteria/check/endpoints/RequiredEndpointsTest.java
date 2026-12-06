package ar.edu.utn.frc.tup.p4.criteria.check.endpoints;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El criterio de endpoints requeridos sobre servidores Spring, ASP.NET y el {@code HttpServer} del JDK, con las
 * variantes que un alumno escribe: prefijo de clase, grupos, constantes, arreglos de caminos y variables de ruta
 * con otro nombre.
 */
class RequiredEndpointsTest {

    private static final String SPRING = """
            package ar.edu.demo;

            import org.springframework.web.bind.annotation.*;

            @RestController
            @RequestMapping("/students")
            public class StudentController {

                @GetMapping
                public String list() {
                    return "";
                }

                @GetMapping("/{studentId}")
                public String get(@PathVariable String studentId) {
                    return studentId;
                }

                @PostMapping
                public String create() {
                    return "";
                }

                @DeleteMapping("/{id}")
                public void delete(@PathVariable String id) {
                }
            }
            """;

    private static final String SPRING_VARIANTS = """
            package ar.edu.demo;

            import org.springframework.web.bind.annotation.*;

            @RestController
            @RequestMapping(Routes.BASE + "/courses")
            public class CourseController {

                @GetMapping({"/", "/all"})
                public String list() {
                    return "";
                }

                @RequestMapping(value = "/{id}", method = RequestMethod.PUT)
                public String update() {
                    return "";
                }

                @RequestMapping(path = "/any")
                public String any() {
                    return "";
                }
            }
            """;

    private static final String ROUTES = """
            package ar.edu.demo;

            public final class Routes {
                public static final String BASE = "/api";
            }
            """;

    private static final String JDK = """
            package ar.edu.demo;

            import com.sun.net.httpserver.HttpServer;
            import java.net.InetSocketAddress;

            public class App {
                public static void main(String[] args) throws Exception {
                    HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
                    server.createContext("/students", exchange -> {
                        if ("GET".equals(exchange.getRequestMethod())) {
                            exchange.sendResponseHeaders(200, -1);
                        } else if (exchange.getRequestMethod().equals("POST")) {
                            exchange.sendResponseHeaders(201, -1);
                        }
                    });
                    server.createContext("/items", new ItemHandler());
                    server.start();
                }
            }
            """;

    private static final String JDK_HANDLER = """
            package ar.edu.demo;

            import com.sun.net.httpserver.HttpExchange;
            import com.sun.net.httpserver.HttpHandler;

            public class ItemHandler implements HttpHandler {
                @Override
                public void handle(HttpExchange exchange) {
                    switch (exchange.getRequestMethod()) {
                        case "GET":
                            break;
                        case "DELETE":
                            break;
                        default:
                            break;
                    }
                }
            }
            """;

    private static final String MINIMAL = """
            var builder = WebApplication.CreateBuilder(args);
            var app = builder.Build();

            app.MapGet("/health", () => "ok");

            var api = app.MapGroup("/api");
            api.MapGet("/students", () => "list");
            api.MapPost("/students", () => "create");

            var admin = api.MapGroup("/admin").RequireAuthorization();
            admin.MapDelete("/students/{id:int}", (int id) => id);

            app.Run();
            """;

    private static final String CONTROLLER = """
            using Microsoft.AspNetCore.Mvc;

            namespace Demo.Controllers
            {
                [ApiController]
                [Route("api/[controller]")]
                public class StudentsController : ControllerBase
                {
                    [HttpGet]
                    public string List() { return ""; }

                    [HttpGet("{studentId}")]
                    public string Get(int studentId) { return ""; }

                    [HttpPost]
                    public string Create() { return ""; }

                    [HttpDelete("{id}")]
                    public void Delete(int id) { }

                    [HttpGet("/health")]
                    public string Health() { return ""; }
                }
            }
            """;

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    @Test
    void routeVariablesAreComparedByPositionAndNotByName() {
        assertThat(Routes.normalize("/students/{id}")).isEqualTo(Routes.normalize("/students/{studentId}"))
                .isEqualTo(Routes.normalize("/students/:id")).isEqualTo(Routes.normalize("/Students/{id:int}/"))
                .isEqualTo("/students/{}");
        assertThat(Routes.normalize("//a///b?x=1")).isEqualTo("/a/b");
        assertThat(Routes.normalize("")).isEqualTo("/");
    }

    @Test
    void anEntryNeedsAMethodAndAPathThatStartsWithASlash() {
        assertThat(Routes.parse("get /students/{id}")).get().extracting(Routes.Endpoint::method, Routes.Endpoint::path)
                .containsExactly("GET", "/students/{}");
        assertThat(Routes.parse("students")).isEmpty();
        assertThat(Routes.parse("FETCH /students")).isEmpty();
        assertThat(Routes.parse("GET students")).isEmpty();
    }

    @Test
    void springFindsTheClassPrefixPlusTheMethodMappings() {
        CriterionOutcome outcome = run(ProgrammingLanguage.JAVA, List.of(file("StudentController.java", SPRING)),
                "GET /students", "GET /students/{id}", "POST /students", "DELETE /students/{id}",
                "PUT /students/{id}");

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.score()).isEqualByComparingTo("80");
        assertThat(summary(outcome)).containsExactly("missing_endpoint Falta el endpoint PUT /students/{id}");
        assertThat(outcome.interpretation()).anyMatch(line -> line.equals(
                "Encontrado DELETE /students/{id} en StudentController.java:24"));
        assertThat(outcome.coverage()).isEqualTo(Applicability.APPLICABLE);
    }

    @Test
    void springResolvesConstantsArraysAndRequestMappingAttributes() {
        List<SourceFile> files = List.of(file("CourseController.java", SPRING_VARIANTS), file("Routes.java", ROUTES));

        CriterionOutcome outcome = run(ProgrammingLanguage.JAVA, files, "GET /api/courses", "GET /api/courses/all",
                "PUT /api/courses/{x}", "POST /api/courses/{x}", "DELETE /api/courses/any");

        assertThat(outcome.measures()).containsEntry("found", "4");
        assertThat(summary(outcome)).containsExactly("missing_endpoint Falta el endpoint POST /api/courses/{x}");
    }

    @Test
    void theJdkServerGivesTheMethodsItComparesInsideTheHandler() {
        List<SourceFile> files = List.of(file("App.java", JDK), file("ItemHandler.java", JDK_HANDLER));

        CriterionOutcome outcome = run(ProgrammingLanguage.JAVA, files, "GET /students", "POST /students",
                "DELETE /students", "GET /items", "DELETE /items", "POST /items");

        assertThat(outcome.measures()).containsEntry("found", "4");
        assertThat(summary(outcome)).containsExactlyInAnyOrder("missing_endpoint Falta el endpoint DELETE /students",
                "missing_endpoint Falta el endpoint POST /items");
    }

    @Test
    void aPathThatIsComputedLeavesTheCoveragePartialAndSaysSo() {
        String computed = SPRING.replace("@RequestMapping(\"/students\")", "@RequestMapping(Config.prefix())");

        CriterionOutcome outcome = run(ProgrammingLanguage.JAVA, List.of(file("StudentController.java", computed)),
                "GET /students");

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.measures()).containsEntry("routes_unresolved", "1");
        assertThat(String.join("\n", outcome.interpretation())).contains("Cobertura parcial");
    }

    @Test
    void minimalApisResolveGroupsAndTheirPrefixes() {
        CriterionOutcome outcome = run(ProgrammingLanguage.CSHARP, List.of(file("Program.cs", MINIMAL)),
                "GET /health", "GET /api/students", "POST /api/students", "DELETE /api/admin/students/{id}",
                "DELETE /api/students/{id}");

        assertThat(outcome.measures()).containsEntry("found", "4");
        assertThat(summary(outcome)).containsExactly("missing_endpoint Falta el endpoint DELETE /api/students/{id}");
        assertThat(outcome.interpretation()).anyMatch(line -> line.equals("Encontrado GET /api/students en Program.cs:7"));
    }

    @Test
    void controllersResolveTheControllerTokenAndAbsoluteTemplates() {
        CriterionOutcome outcome = run(ProgrammingLanguage.CSHARP, List.of(file("StudentsController.cs", CONTROLLER)),
                "GET /api/students", "GET /api/students/{id}", "POST /api/students", "DELETE /api/students/{id}",
                "GET /health", "PUT /api/students/{id}");

        assertThat(outcome.measures()).containsEntry("found", "5");
        assertThat(summary(outcome)).containsExactly("missing_endpoint Falta el endpoint PUT /api/students/{id}");
    }

    @Test
    void aMinimalApiPathThatIsNotALiteralIsCountedAsUnresolved() {
        CriterionOutcome outcome = run(ProgrammingLanguage.CSHARP,
                List.of(file("Program.cs", "var app = WebApplication.Create(); app.MapGet(Paths.Students, () => 1);")),
                "GET /students");

        assertThat(outcome.score()).isEqualByComparingTo("0");
        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
    }

    @Test
    void theBackendOfACombinationIsMeasuredWhenOnlyItsFilesAreGiven() {
        List<SourceFile> backend = CoverageFixtures.springFront().stream()
                .filter(item -> item.getPath().startsWith("api/")).toList();

        CriterionOutcome outcome = run(ProgrammingLanguage.JAVA, backend, "GET /students", "POST /students");

        assertThat(outcome.score()).isEqualByComparingTo("100");
    }

    @Test
    void anEmptyListMeansNothingToMeasureAndTheFrontLanguagesDoNotApply() {
        assertThat(run(ProgrammingLanguage.JAVA, List.of(file("A.java", SPRING))).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
        CriterionCheck check = catalog.find("required_endpoints").orElseThrow();
        assertThat(check.descriptor().supportFor(ProgrammingLanguage.JAVA).applicability())
                .isEqualTo(Applicability.APPLICABLE);
        assertThat(check.descriptor().supportFor(ProgrammingLanguage.CSHARP).applicability())
                .isEqualTo(Applicability.APPLICABLE);
        assertThat(check.descriptor().supportFor(ProgrammingLanguage.TYPESCRIPT).applicability())
                .isEqualTo(Applicability.NOT_APPLICABLE);
        assertThat(check.descriptor().supportFor(ProgrammingLanguage.SQL).applicability())
                .isEqualTo(Applicability.NOT_APPLICABLE);
    }

    @Test
    void anEntryThatIsNotAnEndpointIsRefusedWhenTheRubricIsSaved() {
        CriterionCheck check = catalog.find("required_endpoints").orElseThrow();

        assertThat(check.paramProblems(Map.of("endpoints", List.of("GET /students", "students"))))
                .containsKey("endpoints");
        assertThat(check.paramProblems(Map.of("endpoints", List.of("GET /students")))).isEmpty();
    }

    private CriterionOutcome run(ProgrammingLanguage language, List<SourceFile> files, String... endpoints) {
        CriterionCheck check = catalog.find("required_endpoints").orElseThrow();
        return check.evaluate(new CheckInput(language, files, Map.of("endpoints", List.of(endpoints))));
    }

    private static List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream().map(evidence -> evidence.rule() + " " + evidence.message()).toList();
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
