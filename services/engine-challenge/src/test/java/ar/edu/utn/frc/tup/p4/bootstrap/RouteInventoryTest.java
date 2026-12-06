package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import com.jayway.jsonpath.JsonPath;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Compares the explicit new-runtime HTTP composition with legacy routes and OpenAPI visibility. */
@SpringBootTest(classes = EngineTestConfiguration.class,
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "app.outbox.publisher-enabled=false",
            "app.correction.expiration-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "springdoc.swagger-ui.enabled=false"
        })
@AutoConfigureMockMvc
class RouteInventoryTest {
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^/{}]+}");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private MockMvc http;

    @Autowired
    private ChallengeRepository challenges;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @Test
    void exposesTheSameHttpMethodsAndPathsAsTheLegacyInventory() throws IOException {
        Set<String> expected = legacyRoutes();
        Set<String> actual = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(mapping -> mapping.getPatternValues().stream()
                        .filter(path -> !path.startsWith("/v3/api-docs"))
                        .flatMap(path -> mapping.getMethodsCondition().getMethods().isEmpty()
                                ? Stream.of(route("*", path))
                                : mapping.getMethodsCondition().getMethods().stream()
                                        .map(method -> route(method.name(), path))))
                .collect(Collectors.toSet());

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void mapsEachHttpMethodAndPathOnce() {
        Map<String, Integer> mappings = new TreeMap<>();
        handlerMapping.getHandlerMethods().forEach((info, method) -> {
            String httpMethods = info.getMethodsCondition().getMethods().isEmpty()
                    ? "*" : info.getMethodsCondition().getMethods().toString();
            info.getPatternValues().forEach(pattern ->
                    mappings.merge(httpMethods + " " + pattern, 1, Integer::sum));
        });

        assertThat(mappings.entrySet()).allSatisfy(entry ->
                assertThat(entry.getValue()).as("owners of %s", entry.getKey()).isEqualTo(1));
    }

    @Test
    void selectedAttemptReviewRouteKeepsItsRoleBoundary() throws Exception {
        UUID challengeId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID authorId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        challenges.save(ChallengeEntity.builder()
                .id(challengeId)
                .authorId(authorId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .build());
        String route = "/api/engine-challenge/challenges/00000000-0000-0000-0000-000000000001/intentos";

        http.perform(get(route)).andExpect(status().isUnauthorized());
        http.perform(get(route)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-0000-0000-000000000002")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        http.perform(get(route)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-0000-0000-000000000004")
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
        http.perform(get(route)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-0000-0000-000000000003")
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                // A page since issue #493: empty content, the default size and zero totals.
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(0))
                .andExpect(jsonPath("$.total_pages").value(0))
                .andExpect(jsonPath("$.totalElements").doesNotExist());
        http.perform(get(route).param("page", "2").param("size", "100")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-0000-0000-000000000003")
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(100));
        for (String[] bad : new String[][] {{"0", "0"}, {"0", "101"}, {"-1", "20"}}) {
            http.perform(get(route).param("page", bad[0]).param("size", bad[1])
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", "00000000-0000-0000-0000-000000000003")
                            .header("X-User-Roles", "PROFESSOR")
                            .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void selectedOutboxAdminRouteRejectsUnauthenticatedAndStudentRequests() throws Exception {
        String route = "/api/engine-challenge/admin/outbox/failed";

        http.perform(get(route)).andExpect(status().isUnauthorized());
        http.perform(get(route)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-0000-0000-000000000004")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void selectedStudentAndStaffRoutesPreserveRoleBoundaries() throws Exception {
        String challengeId = "00000000-0000-0000-0000-000000000010";
        String attemptId = "00000000-0000-0000-0000-000000000011";
        String openingRoute = "/api/engine-challenge/challenges/%s/intentos".formatted(challengeId);
        String annulmentRoute = openingRoute + "/" + attemptId + "/anulacion";
        String deliveryRoute = openingRoute + "/" + attemptId + "/entrega";

        String openingBody = "{\"course_id\":\"00000000-0000-0000-0000-000000000012\","
                + "\"node_id\":\"00000000-0000-0000-0000-000000000013\","
                + "\"attempt_type\":\"NORMAL\"}";
        MockHttpServletRequestBuilder opening = post(openingRoute)
                .contentType(MediaType.APPLICATION_JSON)
                .content(openingBody);
        http.perform(opening).andExpect(status().isUnauthorized());
        http.perform(asUser(post(openingRoute)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(openingBody), "PROFESSOR"))
                .andExpect(status().isForbidden());

        String annulmentBody = "{\"reason\":\"Test authorization boundary\"}";
        MockHttpServletRequestBuilder annulment = post(annulmentRoute)
                .contentType(MediaType.APPLICATION_JSON)
                .content(annulmentBody);
        http.perform(annulment).andExpect(status().isUnauthorized());
        http.perform(asUser(post(annulmentRoute)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(annulmentBody), "STUDENT"))
                .andExpect(status().isForbidden());

        String deliveryBody = "{\"resolution\":{\"source\":\"ignored\"}}";
        MockHttpServletRequestBuilder delivery = post(deliveryRoute)
                .contentType(MediaType.APPLICATION_JSON)
                .content(deliveryBody);
        http.perform(delivery).andExpect(status().isUnauthorized());
        http.perform(asUser(post(deliveryRoute)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(deliveryBody), "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void openApiPreservesOperationIdsAndResponseContracts() throws Exception {
        String body = http.perform(asUser(get("/v3/api-docs"), "STUDENT"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var document = JsonPath.parse(body);
        String challenges = "$.paths['/api/engine-challenge/challenges']";
        String opening = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos'].post";
        String annulment = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/anulacion'].post";
        String reversal = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/reversion'].post";
        String delivery = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/entrega'].post";
        String callback = "$.paths['/api/intentos/{intentoId}/resultado'].post";
        String archive = "$.paths['/api/engine-challenge/courses/{courseId}/archive-readiness'].get";

        assertThat(document.<String>read(challenges + ".get.operationId")).isEqualTo("listChallenges");
        assertThat(document.<String>read(opening + ".operationId")).isEqualTo("start");
        assertThat(document.<String>read(annulment + ".operationId")).isEqualTo("annulAttempt");
        assertThat(document.<String>read(reversal + ".operationId")).isEqualTo("reverseAttempt");
        assertThat(document.<String>read(delivery + ".operationId")).isEqualTo("deliverAttempt");
        assertThat(document.<String>read(callback + ".operationId")).isEqualTo("receiveResult");
        assertThat(document.<String>read(archive + ".operationId")).isEqualTo("getCourseArchiveReadiness");
        assertThat(document.<Map<String, Object>>read(archive + ".responses"))
                .containsOnlyKeys("200", "400", "401", "403", "503");
        assertThat(document.<String>read(archive + ".responses['503'].content['application/problem+json'].schema['$ref']"))
                .isEqualTo("#/components/schemas/ProblemDetail");
        assertThat(document.<Map<String, Object>>read("$.components.schemas.CourseArchiveReadinessResponse.properties"))
                .containsOnlyKeys("course_id", "ready", "open_count", "missing_score_count", "completed_result_count");
        assertThat(document.<String>read("$.paths['/api/engine-challenge/challenges/{id}/intentos'].get.operationId"))
                .isEqualTo("listAttempts");
        assertThat(document.<Map<String, Object>>read(opening + ".responses"))
                .containsOnlyKeys("201", "400", "401", "403", "404", "409", "422", "502", "503");
        assertThat(document.<String>read(opening + ".responses['503'].content['application/problem+json'].schema['$ref']"))
                .isEqualTo("#/components/schemas/ProblemDetail");
        assertThat(document.<Map<String, Object>>read(annulment + ".responses"))
                .containsOnlyKeys("200", "400", "401", "403", "404", "409");
        assertThat(document.<Map<String, Object>>read(reversal + ".responses"))
                .containsOnlyKeys("200", "400", "401", "403", "404", "409");
        assertThat(document.<Map<String, Object>>read(delivery + ".responses"))
                .containsOnlyKeys("200", "401", "403", "404", "409", "503");
        assertThat(document.<Map<String, Object>>read(callback + ".responses"))
                .containsOnlyKeys("200", "400", "401", "404", "409");
        assertThat(document.<String>read(callback + ".parameters[0].name")).isEqualTo("intentoId");
        assertThat(document.<Map<String, Object>>read(challenges + ".get.responses"))
                .containsOnlyKeys("200", "401", "403");
        assertThat(document.<Map<String, Object>>read("$.paths['/api/engine-challenge/challenges/{challengeId}'].get.responses"))
                .containsOnlyKeys("200", "401", "403", "404");
        assertThat(document.<Map<String, Object>>read("$.paths['/api/engine-challenge/challenges/{id}/intentos'].get.responses"))
                .containsOnlyKeys("200", "400", "401", "403");
        String progress = "$.paths['/api/engine-challenge/courses/{courseId}/progress'].get";
        assertThat(document.<Map<String, Object>>read(progress + ".responses"))
                .containsOnlyKeys("200", "400", "401", "403", "404");
        assertThat(document.<List<Integer>>read(progress + ".parameters[?(@.name == 'size')].schema.maximum"))
                .containsExactly(48);
    }

    @Test
    void openApiPreservesControllerTags() throws Exception {
        String body = http.perform(asUser(get("/v3/api-docs"), "STUDENT"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var document = JsonPath.parse(body);
        String attempts = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos']";
        String annulment = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/anulacion']";
        String reversal = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/reversion']";
        String delivery = "$.paths['/api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/entrega']";
        String challenge = "$.paths['/api/engine-challenge/challenges/{id}']";
        String context = "$.paths['/api/engine-challenge/challenges/{id}/practical-authoring-context']";
        String versions = "$.paths['/api/engine-challenge/challenges/{id}/versiones']";
        String version = "$.paths['/api/engine-challenge/challenges/{id}/versiones/{numero}']";

        assertThat(document.<List<String>>read(attempts + ".post.tags")).containsExactly("attempt-controller");
        assertThat(document.<List<String>>read(annulment + ".post.tags")).containsExactly("attempt-controller");
        assertThat(document.<List<String>>read(reversal + ".post.tags")).containsExactly("attempt-controller");
        assertThat(document.<List<String>>read(delivery + ".post.tags")).containsExactly("attempt-controller");
        assertThat(document.<List<String>>read(challenge + ".put.tags"))
                .containsExactly("challenge-edition-controller");
        assertThat(document.<List<String>>read(context + ".get.tags"))
                .containsExactly("practical-authoring-context-controller");
        assertThat(document.<List<String>>read(
                "$.paths['/api/engine-challenge/challenges/{id}/theoretical-authoring-context'].get.tags"))
                .containsExactly("theoretical-authoring-context-controller");
        assertThat(document.<List<String>>read(versions + ".get.tags"))
                .containsExactly("challenge-version-controller");
        assertThat(document.<List<String>>read(version + ".get.tags"))
                .containsExactly("challenge-version-controller");
        assertThat(document.<List<String>>read("$.tags[*].name"))
                .containsExactlyInAnyOrder(
                        "Progreso e Historial", "Calificaciones", "Diagnostics", "Outbox Administration");
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", "00000000-0000-0000-0000-000000000020")
                .header("X-User-Roles", role)
                .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private static Set<String> legacyRoutes() throws IOException {
        ClassPathResource inventory = new ClassPathResource("routes.txt");
        try (var reader = new BufferedReader(
                new InputStreamReader(inventory.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines()
                    .filter(line -> !line.isBlank())
                    .map(line -> line.split(" ", 2))
                    .map(parts -> route(parts[0], parts[1]))
                    .collect(Collectors.toSet());
        }
    }

    private static String route(String method, String path) {
        return method + " " + PATH_VARIABLE.matcher(path).replaceAll("{}");
    }
}
