package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import java.time.Instant;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * HU112 - Role x endpoint matrix in {@code on} mode, the evidence of the role-to-permission table of the PR.
 *
 * <p>For every person endpoint and every factory role (ESTUDIANTE, PROFESOR, GESTOR, ADMIN) the account gets only
 * its factory pack. The endpoint must answer 403 exactly when the pack lacks the endpoint's permission, and the pack
 * must hold that permission exactly when the role passed the old {@code @PreAuthorize}: no role gains or loses
 * access (the copy of {@code UsersRoleEquivalenceTest} for this service). Loose {@code ALLOW}/{@code DENY} grants
 * and the independence from the role header are checked below.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
class AuthorizationMatrixTest {

    private static final String API = "/api/theoretical-challenge";

    private static final String ITEM_BODY = "{\"statement\":\"x\",\"type\":\"TRUE_FALSE\",\"payload\":{},"
            + "\"criterion\":{\"correct_value\":true}}";

    private static final List<String> ROLES = List.of(Permissions.STUDENT, Permissions.PROFESSOR, "GESTOR",
            Permissions.ADMIN);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TestPermissions users;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    /** The course membership is CourseBankIntegrationTest's business; here every cohort is the professor's. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /**
     * One row per person endpoint: the request, the permission it declares and the roles its old
     * {@code @PreAuthorize} accepted.
     *
     * @return the endpoints of the matrix
     */
    static Stream<Arguments> endpoints() {
        final UUID any = UUID.randomUUID();
        final String course = "?cohortId=" + UUID.randomUUID();
        return Stream.of(
                row("GET /courses/{cohortId}/saved-criteria", () -> get(API + "/courses/" + any + "/saved-criteria"),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-criteria/{criterionId}", () -> get(API + "/courses/" + any + "/saved-criteria/" + any + ""),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("POST /courses/{cohortId}/saved-criteria", () -> post(API + "/courses/" + any + "/saved-criteria").contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Comprender el tema\"}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /courses/{cohortId}/saved-criteria/{criterionId}", () -> put(API + "/courses/" + any + "/saved-criteria/" + any + "").contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Comprender el tema\"}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /courses/{cohortId}/saved-criteria/{criterionId}", () -> delete(API + "/courses/" + any + "/saved-criteria/" + any + ""),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-rubrics", () -> get(API + "/courses/" + any + "/saved-rubrics"),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-rubrics/{rubricId}", () -> get(API + "/courses/" + any + "/saved-rubrics/" + any + ""),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("POST /courses/{cohortId}/saved-rubrics", () -> post(API + "/courses/" + any + "/saved-rubrics").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Rubrica\",\"criteria\":[{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Comprender el tema\",\"weight\":100}]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /courses/{cohortId}/saved-rubrics/{rubricId}", () -> put(API + "/courses/" + any + "/saved-rubrics/" + any + "").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Rubrica\",\"criteria\":[{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Comprender el tema\",\"weight\":100}]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /courses/{cohortId}/saved-rubrics/{rubricId}", () -> delete(API + "/courses/" + any + "/saved-rubrics/" + any + ""),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-penalties", () -> get(API + "/courses/" + any + "/saved-penalties"),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-penalties/{penaltyId}", () -> get(API + "/courses/" + any + "/saved-penalties/" + any + ""),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("POST /courses/{cohortId}/saved-penalties", () -> post(API + "/courses/" + any + "/saved-penalties").contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"formato\",\"name\":\"Formato\",\"description\":\"Respeta el formato\"}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /courses/{cohortId}/saved-penalties/{penaltyId}", () -> put(API + "/courses/" + any + "/saved-penalties/" + any + "").contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"formato\",\"name\":\"Formato\",\"description\":\"Respeta el formato\"}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /courses/{cohortId}/saved-penalties/{penaltyId}", () -> delete(API + "/courses/" + any + "/saved-penalties/" + any + ""),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-penalty-sets", () -> get(API + "/courses/" + any + "/saved-penalty-sets"),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/saved-penalty-sets/{setId}", () -> get(API + "/courses/" + any + "/saved-penalty-sets/" + any + ""),
                        Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("POST /courses/{cohortId}/saved-penalty-sets", () -> post(API + "/courses/" + any + "/saved-penalty-sets").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Conjunto\",\"penalties\":[{\"key\":\"formato\",\"name\":\"Formato\",\"description\":\"Respeta el formato\",\"weight\":30}]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /courses/{cohortId}/saved-penalty-sets/{setId}", () -> put(API + "/courses/" + any + "/saved-penalty-sets/" + any + "").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Conjunto\",\"penalties\":[{\"key\":\"formato\",\"name\":\"Formato\",\"description\":\"Respeta el formato\",\"weight\":30}]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /courses/{cohortId}/saved-penalty-sets/{setId}", () -> delete(API + "/courses/" + any + "/saved-penalty-sets/" + any + ""),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /contents/by-challenge/{challengeId}/history", () -> get(API + "/contents/by-challenge/" + any + "/history"),
                        Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("POST /contents/by-challenge/{challengeId}/restore", () -> post(API + "/contents/by-challenge/" + any + "/restore").contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + any + "\"}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("POST /contents/{contentId}/points/impact", () -> post(API + "/contents/" + any + "/points/impact").contentType(MediaType.APPLICATION_JSON).content("{\"items\":[{\"item_version_id\":1,\"points\":100}]}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("GET /contents/by-challenge/{challengeId}/deactivation-check", () -> get(API + "/contents/by-challenge/" + any + "/deactivation-check"),
                        Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("GET /contents/by-challenge/{challengeId}/audience", () -> get(API + "/contents/by-challenge/" + any + "/audience"),
                        Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("PUT /contents/by-challenge/{challengeId}/audience", () -> put(API + "/contents/by-challenge/" + any + "/audience").contentType(MediaType.APPLICATION_JSON).content("{\"groups\":[],\"students\":[]}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("GET /contents/by-challenge/{challengeId}/eligibility", () -> get(API + "/contents/by-challenge/" + any + "/eligibility"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("POST /contents/eligibility", () -> post(API + "/contents/eligibility").contentType(MediaType.APPLICATION_JSON).content("{\"challenge_ids\":[]}"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("GET /contents/{contentId}/attempts", () -> get(API + "/contents/" + any + "/attempts"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("GET /contents/{contentId}/attempts/{attemptId}", () -> get(API + "/contents/" + any + "/attempts/" + any + ""),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("GET /attempts/{attemptId}/teacher-review", () -> get(API + "/attempts/" + any + "/teacher-review"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("POST /attempts/{attemptId}/teacher-total-grade", () -> post(API + "/attempts/" + any + "/teacher-total-grade").contentType(MediaType.APPLICATION_JSON).content("{\"grade\":100}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("POST /attempts/{attemptId}/total-grade-conflict", () -> post(API + "/attempts/" + any + "/total-grade-conflict").contentType(MediaType.APPLICATION_JSON).content("{\"choice\":\"KEEP_MANUAL\"}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("PUT /contents/{contentId}", () -> put(API + "/contents/" + any + "").contentType(MediaType.APPLICATION_JSON).content("{\"content\":{\"challenge_id\":\"" + any + "\",\"items\":[{\"item_version_id\":1,\"order\":1,\"points\":100}]}}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("GET /contents/by-challenge/{challengeId}", () -> get(API + "/contents/by-challenge/" + any + ""),
                        Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("GET /corrections/settled", () -> get(API + "/corrections/settled").param("content_id", any.toString()),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("GET /corrections/settled/versions", () -> get(API + "/corrections/settled/versions").param("challenge_id", any.toString()).param("cohortId", any.toString()),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("POST /corrections/bulk", () -> post(API + "/corrections/bulk").contentType(MediaType.APPLICATION_JSON).content("{}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("GET /corrections/total-grade-conflicts", () -> get(API + "/corrections/total-grade-conflicts"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("PUT /item-categories/{categoryId}", () -> put(API + "/item-categories/1").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Procesos\"}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("POST /items/{itemId}/impact", () -> post(API + "/items/1/impact").contentType(MediaType.APPLICATION_JSON).content(ITEM_BODY),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("POST /items/impact-preview", () -> post(API + "/items/impact-preview").contentType(MediaType.APPLICATION_JSON).content("{\"question_edits\":[{\"item_id\":1,\"question\":" + ITEM_BODY + "}]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("POST /items", () -> post(API + "/items" + course).contentType(MediaType.APPLICATION_JSON)
                        .content(ITEM_BODY), Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /items/{id}", () -> put(API + "/items/1").contentType(MediaType.APPLICATION_JSON)
                        .content(ITEM_BODY), Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /items/{id}", () -> delete(API + "/items/1"), Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("PUT /items/{id}/categories", () -> put(API + "/items/1/categories")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"category_ids\":[]}"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /items", () -> get(API + "/items"), Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /items/{id}", () -> get(API + "/items/1"), Permissions.ITEM_READ, Permissions.PROFESSOR),
                row("GET /items/{id}/contents", () -> get(API + "/items/1/contents"), Permissions.ITEM_READ,
                        Permissions.PROFESSOR),
                row("GET /item-categories", () -> get(API + "/item-categories").param("cohortId", any.toString()),
                        Permissions.ITEM_READ,
                        Permissions.PROFESSOR),
                row("POST /item-categories", () -> post(API + "/item-categories").param("cohortId", any.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Procesos\"}"), Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("DELETE /item-categories/{id}", () -> delete(API + "/item-categories/1"), Permissions.ITEM_WRITE,
                        Permissions.PROFESSOR),
                row("GET /courses/{cohortId}/quiz-draft", () -> get(API + "/courses/" + any + "/quiz-draft"), Permissions.CONTENT_WRITE,
                        Permissions.PROFESSOR),
                // Issue #169: el catalogo real tambien da correction.read a ADMIN y GESTOR (tpi-system-compose#317),
                // pero los paquetes de TestPermissions todavia no; esos dos roles se prueban en CohortSummaryPermissionTest.
                row("GET /courses/{cohortId}/summary", () -> get(API + "/courses/" + any + "/summary"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                // Resumen de entregas: ADMIN y GESTOR se prueban en SubmissionsSummaryPermissionTest, como el #169.
                row("GET /courses/{cohortId}/submissions-summary",
                        () -> get(API + "/courses/" + any + "/submissions-summary"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("PUT /courses/{cohortId}/quiz-draft", () -> put(API + "/courses/" + any + "/quiz-draft")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":{}}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("DELETE /courses/{cohortId}/quiz-draft", () -> delete(API + "/courses/" + any + "/quiz-draft"), Permissions.CONTENT_WRITE,
                        Permissions.PROFESSOR),
                row("PUT /items/{id}/sharing", () -> put(API + "/items/1/sharing"), Permissions.MARKETPLACE_WRITE,
                        Permissions.PROFESSOR),
                row("DELETE /items/{id}/sharing", () -> delete(API + "/items/1/sharing"), Permissions.MARKETPLACE_WRITE,
                        Permissions.PROFESSOR),
                row("POST /items/marketplace/{id}/copy", () -> post(API + "/items/marketplace/1/copy" + course),
                        Permissions.MARKETPLACE_WRITE, Permissions.PROFESSOR),
                row("GET /items/marketplace", () -> get(API + "/items/marketplace"), Permissions.MARKETPLACE_READ,
                        Permissions.PROFESSOR),
                row("GET /contents", () -> get(API + "/contents"), Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("POST /contents", () -> post(API + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + any + "\",\"items\":[{\"item_version_id\":1,"
                                + "\"order\":1,\"points\":100}]}"), Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("POST /items/imports", () -> multipart(API + "/items/imports" + course).file(new MockMultipartFile(
                        "file", "items.csv", "text/csv", "statement".getBytes(StandardCharsets.UTF_8))),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("POST /items/imports/preview", () -> multipart(API + "/items/imports/preview" + course)
                        .file(new MockMultipartFile("file", "items.csv", "text/csv",
                                "statement".getBytes(StandardCharsets.UTF_8))),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /items/imports/formats", () -> get(API + "/items/imports/formats"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("GET /items/imports/template", () -> get(API + "/items/imports/template"),
                        Permissions.ITEM_WRITE, Permissions.PROFESSOR),
                row("POST /corrections/{id}", () -> post(API + "/corrections/" + any)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"points\":1}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("GET /corrections/appeals", () -> get(API + "/corrections/appeals"), Permissions.CORRECTION_READ,
                        Permissions.PROFESSOR),
                row("GET /corrections/appeals/count", () -> get(API + "/corrections/appeals/count"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("POST /corrections/appeals/{id}/resolve", () -> post(API + "/corrections/appeals/" + any + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"UPHELD\",\"teacher_response\":\"Se mantiene la nota\"}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("POST /attempts/{id}/questions/{versionId}/appeal", () -> post(API + "/attempts/" + any
                        + "/questions/1/appeal").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"No se considero el segundo punto\"}"),
                        Permissions.ATTEMPT_WRITE, Permissions.STUDENT),
                row("GET /attempts/{id}/appeals", () -> get(API + "/attempts/" + any + "/appeals"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("POST /attempts/{id}/wizard/answers", () -> post(API + "/attempts/" + any + "/wizard/answers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"item_version_id\":1,\"response\":{\"selected_index\":0}}"),
                        Permissions.ATTEMPT_WRITE, Permissions.STUDENT),
                row("GET /contents/{id}/teacher-view", () -> get(API + "/contents/" + any + "/teacher-view"),
                        Permissions.CONTENT_READ, Permissions.PROFESSOR),
                row("PUT /contents/{id}/points", () -> put(API + "/contents/" + any + "/points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"item_version_id\":1,\"points\":100}]}"),
                        Permissions.CONTENT_WRITE, Permissions.PROFESSOR),
                row("GET /corrections/pending", () -> get(API + "/corrections/pending"), Permissions.CORRECTION_READ,
                        Permissions.PROFESSOR),
                row("GET /corrections/pending/count", () -> get(API + "/corrections/pending/count"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("GET /corrections/recalculation-conflicts", () -> get(API + "/corrections/recalculation-conflicts"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("POST /corrections/{id}/accept-suggestion", () -> post(API + "/corrections/" + any
                        + "/accept-suggestion"), Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("POST /corrections/{id}/reanalyze", () -> post(API + "/corrections/" + any
                        + "/reanalyze"), Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("GET /corrections/{id}/key-terms", () -> get(API + "/corrections/" + any + "/key-terms"),
                        Permissions.CORRECTION_READ, Permissions.PROFESSOR),
                row("PUT /corrections/{id}/key-terms", () -> put(API + "/corrections/" + any + "/key-terms")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key_terms\":[]}"),
                        Permissions.CORRECTION_WRITE, Permissions.PROFESSOR),
                row("GET /attempts/{id}/student-view", () -> get(API + "/attempts/" + any + "/student-view"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("GET /attempts/{id}/result", () -> get(API + "/attempts/" + any + "/result"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("GET /attempts/{id}/review", () -> get(API + "/attempts/" + any + "/review"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("GET /attempts/{id}/wizard/current", () -> get(API + "/attempts/" + any + "/wizard/current"),
                        Permissions.ATTEMPT_READ, Permissions.STUDENT),
                row("POST /attempts/{id}/submit", () -> post(API + "/attempts/" + any + "/submit"),
                        Permissions.ATTEMPT_WRITE, Permissions.STUDENT),
                row("PUT /attempts/{id}/draft", () -> put(API + "/attempts/" + any + "/draft")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"answers\":[]}"),
                        Permissions.ATTEMPT_WRITE, Permissions.STUDENT),
                row("GET /admin/anonymizations", () -> get(API + "/admin/anonymizations"),
                        Permissions.ANONYMIZATION_READ, Permissions.ADMIN),
                row("POST /admin/anonymizations", () -> post(API + "/admin/anonymizations")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"student_ids\":[\"" + any + "\"]}"),
                        Permissions.ANONYMIZATION_WRITE, Permissions.ADMIN),
                row("POST /attempts/{id}/telemetry", () -> post(API + "/attempts/" + any + "/telemetry")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"events\":[{\"seq\":1,\"type\":\"WINDOW_BLUR\",\"client_ts\":\"" + Instant.now() + "\","
                                + "\"data\":{}}]}"),
                        Permissions.TELEMETRY_WRITE, Permissions.STUDENT),
                row("GET /items/export", () -> get(API + "/items/export?format=csv"), Permissions.ITEM_EXPORT,
                        Permissions.PROFESSOR, Permissions.ADMIN),
                row("GET /items/export/check", () -> get(API + "/items/export/check?format=csv"), Permissions.ITEM_EXPORT,
                        Permissions.PROFESSOR, Permissions.ADMIN),
                row("GET /corrections/integrity", () -> get(API + "/corrections/integrity"),
                        Permissions.INTEGRITY_READ, Permissions.PROFESSOR, Permissions.ADMIN),
                row("GET /corrections/integrity/{evaluationId}", () -> get(API + "/corrections/integrity/" + any),
                        Permissions.INTEGRITY_READ, Permissions.PROFESSOR, Permissions.ADMIN),
                row("GET /corrections/integrity/{evaluationId}/flags/{flagId}/contacts",
                        () -> get(API + "/corrections/integrity/" + any + "/flags/" + any + "/contacts"),
                        Permissions.INTEGRITY_READ, Permissions.PROFESSOR, Permissions.ADMIN),
                row("POST /corrections/integrity/{evaluationId}/flags/{flagId}/contact",
                        () -> post(API + "/corrections/integrity/" + any + "/flags/" + any + "/contact")
                                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hola\"}"),
                        Permissions.INTEGRITY_WRITE, Permissions.PROFESSOR, Permissions.ADMIN),
                row("PATCH /corrections/integrity/{evaluationId}/flags/{flagId}",
                        () -> patch(API + "/corrections/integrity/" + any + "/flags/" + any)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"DISMISS\"}"),
                        Permissions.INTEGRITY_WRITE, Permissions.PROFESSOR, Permissions.ADMIN));
    }

    @Test
    @DisplayName("TST-02: cada endpoint de persona registrado tiene fila o excepcion justificada")
    void everyRegisteredPersonEndpointIsRepresented() {
        final Set<String> covered = endpoints().map(arguments -> canonical((String) arguments.get()[0]))
                .collect(Collectors.toSet());
        final Map<String, String> exceptions = Map.of(
                "CorrectionController.correctionHistory", "La regla OR read/audit tiene su test HTTP dedicado en esta misma clase",
                "CorrectionController.rectifications", "Misma regla OR; cubierta junto al historial en esta clase");
        final Set<String> missing = new TreeSet<>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            final PreAuthorize access = handler.getMethodAnnotation(PreAuthorize.class);
            if (access == null || !Permissions.PERSON.equals(access.value())) {
                return;
            }
            final String method = handler.getBeanType().getSimpleName() + "." + handler.getMethod().getName();
            if (exceptions.containsKey(method)) {
                return;
            }
            mapping.getPatternValues().forEach(path -> mapping.getMethodsCondition().getMethods().forEach(verb -> {
                final String endpoint = canonical(verb.name() + " " + path.substring(API.length()));
                if (!covered.contains(endpoint)) {
                    missing.add(endpoint + " (" + method + ")");
                }
            }));
        });
        assertThat(missing).as("rutas nuevas que necesitan ALLOW/DENY en la matriz").isEmpty();
    }

    private static String canonical(final String endpoint) {
        return endpoint.replaceAll("\\{[^}]+}", "{}");
    }

    @ParameterizedTest(name = "ALLOW/DENY {0}")
    @MethodSource("endpoints")
    @DisplayName("TST-02: ALLOW habilita y DENY explicito bloquea cada ruta en modo on")
    void explicitGrantsControlEveryEndpoint(final String name,
            final Supplier<AbstractMockHttpServletRequestBuilder<?>> request,
            final String permission, final List<String> legacyRoles) throws Exception {
        final UUID allowed = UUID.randomUUID();
        users.account(allowed, TestOrganizations.PRIMARY, "GESTOR");
        users.allow(allowed, permission);
        final var accepted = mvc.perform(asAny(request.get(), allowed, Permissions.PROFESSOR)).andReturn().getResponse();
        assertThat(accepted.getContentAsString()).as(name).doesNotContain(PERMISSION_DENIAL);
        assertThat(accepted.getStatus()).as(name).isNotEqualTo(401).isLessThan(500);
        final UUID deniedUser = UUID.randomUUID();
        users.account(deniedUser, TestOrganizations.PRIMARY, Permissions.PROFESSOR);
        users.deny(deniedUser, permission);
        final var denied = mvc.perform(asAny(request.get(), deniedUser, Permissions.PROFESSOR)).andReturn().getResponse();
        assertThat(denied.getStatus()).as(name).isEqualTo(403);
        assertThat(denied.getContentAsString()).as(name).contains(PERMISSION_DENIAL);
    }

    /** The {@code params.reason} of the 403 the starter answers ({@code AuthzConfig}), not a domain 403. */
    private static final String PERMISSION_DENIAL = "\"reason\":\"permission\"";

    /** The 403 of a leftover role {@code @PreAuthorize} ({@code AccessDeniedResponse}). */
    private static final String ROLE_DENIAL = "\"reason\":\"role\"";

    /** The 403 of a caller-type rule ({@code CallerDeniedException}). */
    private static final String CALLER_DENIAL = "\"reason\":\"caller\"";

    private static Arguments row(final String name, final Supplier<AbstractMockHttpServletRequestBuilder<?>> request,
                                 final String permission, final String... legacyRoles) {
        return Arguments.of(name, request, permission, List.of(legacyRoles));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("HU112 CA5: rol x endpoint en modo on; 403 solo si el paquete no tiene el permiso, igual que antes")
    void everyFactoryPackKeepsTheAccessOfItsRole(final String name,
                                                 final Supplier<AbstractMockHttpServletRequestBuilder<?>> request,
                                                 final String permission, final List<String> legacyRoles)
            throws Exception {
        for (final String role : ROLES) {
            final Set<String> pack = TestPermissions.PACKS.get(role);
            assertThat(pack.contains(permission)).as("%s: el paquete de %s y el rol de antes coinciden", name, role)
                    .isEqualTo(legacyRoles.contains(role));
            final UUID user = UUID.randomUUID();
            users.account(user, TestOrganizations.PRIMARY, role);
            final MockHttpServletResponse response = mvc.perform(asAny(request.get(), user, role)).andReturn()
                    .getResponse();
            final String body = response.getContentAsString();
            final boolean deniedByPermission = response.getStatus() == 403 && body.contains(PERMISSION_DENIAL);
            final boolean deniedByAccessRule = response.getStatus() == 403
                    && (body.contains(ROLE_DENIAL) || body.contains(CALLER_DENIAL));
            if (pack.contains(permission)) {
                // Past authorization the request reaches the endpoint: its own answer (2xx, or 400/403/404/409 of a
                // domain rule for the fake ids and bodies of this matrix), never the permission denial nor a 5xx.
                assertThat(deniedByPermission).as("%s con %s: denegado por permiso", name, role).isFalse();
                assertThat(deniedByAccessRule).as("%s con %s: un @PreAuthorize de rol o de caller mas estricto que el "
                        + "permiso", name, role).isFalse();
                assertThat(response.getStatus()).as("%s con %s", name, role).isNotEqualTo(401).isLessThan(500);
            } else {
                assertThat(deniedByPermission).as("%s con %s: 403 por permiso (status %s)", name, role,
                        response.getStatus()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("HU112 CA5: el historial de una correccion lo abre correction.read (PROFESOR) o correction.audit (ADMIN)")
    void theCorrectionHistoryIsOpenToTheReaderOrTheAuditor() throws Exception {
        for (final String role : ROLES) {
            final UUID user = UUID.randomUUID();
            users.account(user, TestOrganizations.PRIMARY, role);
            final int status = mvc.perform(as(get(API + "/corrections/" + UUID.randomUUID() + "/history"), user, role))
                    .andReturn().getResponse().getStatus();
            final boolean opened = Permissions.PROFESSOR.equals(role) || Permissions.ADMIN.equals(role);
            assertThat(status == 403).as("historial con %s", role).isEqualTo(!opened);
            final int rectifications = mvc.perform(as(get(API + "/corrections/" + UUID.randomUUID()
                    + "/rectifications"), user, role)).andReturn().getResponse().getStatus();
            assertThat(rectifications == 403).as("rectificaciones con %s", role).isEqualTo(!opened);
        }
    }

    @Test
    @DisplayName("HU112 CA5: un ALLOW suelto habilita a quien no tiene el paquete")
    void aLooseAllowOpensTheEndpoint() throws Exception {
        final UUID student = UUID.randomUUID();
        users.account(student, TestOrganizations.PRIMARY, Permissions.STUDENT);
        users.allow(student, Permissions.ITEM_READ);

        assertThat(mvc.perform(as(get(API + "/items"), student, Permissions.STUDENT)).andReturn().getResponse()
                .getStatus()).isNotEqualTo(403);
    }

    @Test
    @DisplayName("HU112 CA5 / BDD 4: un DENY gana sobre el paquete y responde 403 sin crear nada")
    void aLooseDenyBeatsThePack() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);
        users.deny(professor, Permissions.ITEM_WRITE);

        assertThat(mvc.perform(as(post(API + "/items?cohortId=" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content(ITEM_BODY), professor, Permissions.PROFESSOR))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(as(get(API + "/items"), professor, Permissions.PROFESSOR)).andReturn().getResponse()
                .getStatus()).as("el resto del paquete sigue").isNotEqualTo(403);
    }

    @Test
    @DisplayName("HU112: en modo on decide el permiso, no el header de rol")
    void theRoleHeaderDoesNotDecide() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);

        assertThat(mvc.perform(as(get(API + "/items"), professor, Permissions.STUDENT)).andReturn().getResponse()
                .getStatus()).as("paquete PROFESOR con header STUDENT").isNotEqualTo(403);
    }

    @Test
    @DisplayName("HU112: un permiso de otra organizacion no vale: el snapshot tiene que ser de la organizacion del pedido")
    void aSnapshotOfAnotherOrganizationAllowsNothing() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.OTHER, Permissions.PROFESSOR);

        assertThat(mvc.perform(as(get(API + "/items"), professor, Permissions.PROFESSOR)).andReturn().getResponse()
                .getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("HU112: un servicio no entra a un endpoint de persona aunque el starter lo deje pasar")
    void aServiceCannotCallAPersonEndpoint() throws Exception {
        assertThat(mvc.perform(get(API + "/items")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    /**
     * {@link #as} for any request builder of the matrix, multipart included.
     */
    private static RequestBuilder asAny(final AbstractMockHttpServletRequestBuilder<?> request, final UUID user,
                                        final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role);
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final UUID user,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role);
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
