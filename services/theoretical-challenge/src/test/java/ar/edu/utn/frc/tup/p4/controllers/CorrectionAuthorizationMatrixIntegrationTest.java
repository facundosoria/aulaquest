package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Inventario de autorizacion de los endpoints de correccion (plan, punto 10.1): para cada endpoint, lo que responde
 * a un alumno, al profesor duenio del contenido, a un profesor ajeno, a un ADMIN y a una llamada sin identidad.
 *
 * <p>Corre con los servicios reales y la base H2: la pertenencia al contenido la decide el servicio, no el
 * controller, asi que el caso del profesor ajeno se prueba contra la misma consulta que usa produccion. Cada test
 * recorre un endpoint y deja al final la accion permitida al duenio, asi las denegaciones se comprueban con la
 * nota intacta. Lo que ya cubren otros tests (el listado {@code /settled} y su bulk en
 * {@code SettledCorrectionsIntegrationTest}, la identidad de los integrity en los controllers de contacto y
 * resolucion) no se repite aca.</p>
 *
 * <p>Tabla de respuestas: ver el informe de la rama. Los codigos son los que hoy devuelve el servicio; un cambio de
 * alguno tiene que ser una decision explicita y este test lo muestra.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
@Transactional
class CorrectionAuthorizationMatrixIntegrationTest {

    private static final String CORRECTIONS = "/api/theoretical-challenge/corrections";
    private static final String TRAY = CORRECTIONS + "/appeals";
    private static final String INTEGRITY = CORRECTIONS + "/integrity";
    private static final String OWNER = "00000000-0000-4000-8000-000000000101";
    private static final String OTHER_TEACHER = "00000000-0000-4000-8000-000000000102";
    private static final String ADMIN = "00000000-0000-4000-8000-000000000103";
    private static final String STUDENT = "00000000-0000-4000-8000-000000000104";
    private static final String PROFESSOR_ROLE = "PROFESSOR";
    private static final String ADMIN_ROLE = "ADMIN";
    private static final String STUDENT_ROLE = "STUDENT";
    private static final BigDecimal POINTS = new BigDecimal("100.00");
    private static final BigDecimal GRADE = new BigDecimal("60.00");
    private static final String FLAG_MISSING = "no existe la alerta";
    private static final String EVALUATION_MISSING = "no existe la evaluaci";
    private static final String CONTENT_MISSING = "no existe el contenido";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentRepository contents;
    @Autowired
    private ItemRepository items;
    @Autowired
    private EvaluationRepository evaluations;
    @Autowired
    private EvaluationItemRepository details;
    @Autowired
    private ManualCorrectionRepository corrections;
    @Autowired
    private GradeAppealRepository appeals;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TestPermissions users;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS teoricos.integrity_access_audit ("
                + "id UUID PRIMARY KEY, evaluation_id UUID NOT NULL, actor_id VARCHAR(64) NOT NULL, "
                + "accessed_at TIMESTAMP WITH TIME ZONE NOT NULL, deleted_at TIMESTAMP WITH TIME ZONE)");
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("10.1 / D25 GET /corrections/pending: el duenio ve su respuesta con el alumno, el ajeno no ve nada, "
            + "ADMIN/alumno 403, sin identidad 401")
    void pendingQueueIsScopedToTheOwner() throws Exception {
        final Seed seed = seed(true);

        as(get(CORRECTIONS + "/pending"), OWNER, PROFESSOR_ROLE).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].correction_id").value(seed.correction().getId().toString()))
                .andExpect(jsonPath("$[0].student_id").value(STUDENT));
        as(get(CORRECTIONS + "/pending"), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isOk())
                .andExpect(content().json("[]"));
        as(get(CORRECTIONS + "/pending"), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(get(CORRECTIONS + "/pending"), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(CORRECTIONS + "/pending")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 GET /corrections/recalculation-conflicts: el ajeno no ve conflictos ajenos, ADMIN/alumno 403, sin identidad 401")
    void recalculationConflictsAreScopedToTheOwner() throws Exception {
        seed(false);

        as(get(CORRECTIONS + "/recalculation-conflicts"), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isOk())
                .andExpect(content().json("[]"));
        as(get(CORRECTIONS + "/recalculation-conflicts"), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(get(CORRECTIONS + "/recalculation-conflicts"), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(CORRECTIONS + "/recalculation-conflicts")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 POST /corrections/{id}: el ajeno y ADMIN no cambian la nota (403), el alumno 403, sin identidad 401; el duenio si")
    void settleOnlyChangesTheGradeForTheOwner() throws Exception {
        final Seed seed = seed(false);
        final String path = CORRECTIONS + "/" + seed.correction().getId();
        final String body = "{\"points\":50}";

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OTHER_TEACHER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), ADMIN, ADMIN_ROLE)
                .andExpect(status().isForbidden());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), STUDENT, STUDENT_ROLE)
                .andExpect(status().isForbidden());
        anonymous(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        assertThat(pointsOf(seed)).isEqualByComparingTo(GRADE);

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OWNER, PROFESSOR_ROLE)
                .andExpect(status().isOk());
        assertThat(pointsOf(seed)).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("10.1 POST /attempts/{id}/teacher-total-grade: el ajeno 404, ADMIN 403 sin tocar la nota, alumno 403, "
            + "sin identidad 401; el duenio 200")
    void totalGradeOnlyChangesForTheOwner() throws Exception {
        final Seed seed = seed(false);
        final String path = "/api/theoretical-challenge/attempts/" + seed.evaluation().getDeliveryId()
                + "/teacher-total-grade";
        final String body = "{\"grade\":50}";

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OTHER_TEACHER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), ADMIN, ADMIN_ROLE)
                .andExpect(status().isForbidden());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), STUDENT, STUDENT_ROLE)
                .andExpect(status().isForbidden());
        anonymous(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        assertThat(gradeOf(seed)).isEqualByComparingTo(GRADE);

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OWNER, PROFESSOR_ROLE)
                .andExpect(status().isOk());
        assertThat(gradeOf(seed)).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("10.1 POST /corrections/{id}/accept-suggestion: el ajeno y ADMIN 403, alumno 403, sin identidad "
            + "401; el duenio llega al servicio (409 sin sugerencia)")
    void acceptSuggestionIsOwnerOnly() throws Exception {
        final Seed seed = seed(false);
        final String path = CORRECTIONS + "/" + seed.correction().getId() + "/accept-suggestion";

        as(post(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound());
        as(post(path), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(post(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(post(path)).andExpect(status().isUnauthorized());

        as(post(path), OWNER, PROFESSOR_ROLE).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Re-analisis POST /corrections/{id}/reanalyze: el ajeno 404, ADMIN y alumno 403, sin identidad 401; "
            + "el duenio llega al servicio (409, la respuesta no tiene sugerencia)")
    void reanalyzeIsOwnerOnly() throws Exception {
        final Seed seed = seed(true);
        final String path = CORRECTIONS + "/" + seed.correction().getId() + "/reanalyze";

        as(post(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound());
        as(post(path), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(post(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(post(path)).andExpect(status().isUnauthorized());

        as(post(path), OWNER, PROFESSOR_ROLE).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_REANALYSIS_NOT_AVAILABLE"));
    }

    @Test
    @DisplayName("10.1 GET /corrections/{id}/history: el duenio y ADMIN 200, el ajeno 404, alumno 403, sin identidad 401")
    void historyIsOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = CORRECTIONS + "/" + seed.correction().getId() + "/history";

        as(get(path), OWNER, PROFESSOR_ROLE).andExpect(status().isOk());
        as(get(path), ADMIN, ADMIN_ROLE).andExpect(status().isOk());
        as(get(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound());
        as(get(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 GET /corrections/{id}/rectifications: el duenio y ADMIN 200, el ajeno 404, alumno 403, sin identidad 401")
    void rectificationsAreOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = CORRECTIONS + "/" + seed.correction().getId() + "/rectifications";

        as(get(path), OWNER, PROFESSOR_ROLE).andExpect(status().isOk());
        as(get(path), ADMIN, ADMIN_ROLE).andExpect(status().isOk());
        as(get(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound());
        as(get(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 GET /corrections/appeals: el ajeno ve una bandeja vacia, ADMIN/alumno 403, sin identidad 401")
    void appealTrayIsScopedToTheOwner() throws Exception {
        seed(false);

        as(get(TRAY), OWNER, PROFESSOR_ROLE).andExpect(status().isOk());
        as(get(TRAY), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isOk())
                .andExpect(content().json("[]"));
        as(get(TRAY), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(get(TRAY), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(TRAY)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 POST /corrections/appeals/{id}/resolve: el ajeno 404 sin cambiar la apelacion, "
            + "ADMIN/alumno 403, sin identidad 401; el duenio resuelve")
    void resolvingAnAppealIsOwnerOnly() throws Exception {
        final Seed seed = seed(false);
        final UUID appealId = UUID.randomUUID();
        appeals.saveAndFlush(new GradeAppealEntity(appealId, seed.correction().getId(), STUDENT, "Mi respuesta era correcta",
                GRADE, Instant.now()));
        final String path = TRAY + "/" + appealId + "/resolve";
        final String body = "{\"decision\":\"MODIFIED\",\"points\":20.00,\"teacher_response\":\"Tenias razon\"}";

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OTHER_TEACHER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT status FROM teoricos.grade_appeal WHERE id = ?", String.class, appealId))
                .isEqualTo("PENDING");

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OWNER, PROFESSOR_ROLE).andExpect(status().isOk());
    }

    @Test
    @DisplayName("10.1 GET /corrections/integrity: el profesor 200 y ADMIN 200, alumno 403, sin identidad 401")
    void integrityQueueIsTeacherOrAdmin() throws Exception {
        seed(false);

        as(get(INTEGRITY), OWNER, PROFESSOR_ROLE).andExpect(status().isOk());
        as(get(INTEGRITY), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isOk());
        as(get(INTEGRITY), ADMIN, ADMIN_ROLE).andExpect(status().isOk());
        as(get(INTEGRITY), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(INTEGRITY)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 GET /corrections/integrity/{evaluationId}: el duenio y ADMIN 200, el ajeno 404 (no revela "
            + "la evaluacion), alumno 403, sin identidad 401")
    void integrityDetailIsOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = INTEGRITY + "/" + seed.evaluation().getId();

        // En H2 la tabla integrity_access_audit no existe (la crea solo Flyway y la escribe JDBC): el duenio y el ADMIN
        // pasan la autorizacion y llegan a esa escritura. Su 200 se prueba en PostgreSQL (IntegrityReviewPostgresTest) y
        // con el servicio simulado (CorrectionControllerTest); aca se comprueba que no los deniega.
        as(get(path), OWNER, PROFESSOR_ROLE).andExpect(result -> assertPassedAuthorization(result));
        as(get(path), ADMIN, ADMIN_ROLE).andExpect(result -> assertPassedAuthorization(result));
        as(get(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(CONTENT_MISSING)));
        as(get(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 POST /corrections/integrity/{ev}/flags/{flag}/contact: el ajeno da 404 por la evaluacion "
            + "y el duenio llega a la alerta; alumno 403, sin identidad 401")
    void contactingTheStudentIsOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = INTEGRITY + "/" + seed.evaluation().getId() + "/flags/" + UUID.randomUUID() + "/contact";
        final String body = "{\"message\":\"Revisa la consigna\"}";

        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OTHER_TEACHER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(CONTENT_MISSING)));
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), OWNER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(FLAG_MISSING)));
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 GET /corrections/integrity/{ev}/flags/{flag}/contacts: el ajeno 404 por la evaluacion, "
            + "duenio y ADMIN llegan a la alerta, alumno 403, sin identidad 401")
    void contactHistoryIsOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = INTEGRITY + "/" + seed.evaluation().getId() + "/flags/" + UUID.randomUUID() + "/contacts";

        as(get(path), OTHER_TEACHER, PROFESSOR_ROLE).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(CONTENT_MISSING)));
        as(get(path), OWNER, PROFESSOR_ROLE).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(FLAG_MISSING)));
        as(get(path), ADMIN, ADMIN_ROLE).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(FLAG_MISSING)));
        as(get(path), STUDENT, STUDENT_ROLE).andExpect(status().isForbidden());
        anonymous(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10.1 PATCH /corrections/integrity/{ev}/flags/{flag}: el ajeno 404 por la evaluacion, duenio y "
            + "ADMIN llegan a la alerta, alumno 403, sin identidad 401")
    void resolvingAnIntegrityFlagIsOwnerOrAdmin() throws Exception {
        final Seed seed = seed(false);
        final String path = INTEGRITY + "/" + seed.evaluation().getId() + "/flags/" + UUID.randomUUID();
        final String body = "{\"action\":\"DISMISS\"}";

        as(patch(path).contentType(MediaType.APPLICATION_JSON).content(body), OTHER_TEACHER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(CONTENT_MISSING)));
        as(patch(path).contentType(MediaType.APPLICATION_JSON).content(body), OWNER, PROFESSOR_ROLE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString(FLAG_MISSING)));
        as(patch(path).contentType(MediaType.APPLICATION_JSON).content(body), ADMIN, ADMIN_ROLE).andExpect(status().isForbidden());
        as(patch(path).contentType(MediaType.APPLICATION_JSON).content(body), STUDENT, STUDENT_ROLE)
                .andExpect(status().isForbidden());
        anonymous(patch(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
    }

    /**
     * Una llamada como usuario del gateway con el rol dado; la identidad la arma el gateway, aca se simula.
     *
     * @param request la peticion
     * @param userId  el id del gateway
     * @param role    el rol del gateway
     * @return el resultado de la llamada
     * @throws Exception si la llamada falla
     */
    private ResultActions as(final MockHttpServletRequestBuilder request, final String userId, final String role)
            throws Exception {
        users.account(UUID.fromString(userId), TestOrganizations.PRIMARY, role);
        return mvc.perform(request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, role));
    }

    /**
     * Una llamada sin identidad del gateway: lo que llega de afuera sin pasar por el.
     *
     * @param request la peticion
     * @return el resultado de la llamada
     * @throws Exception si la llamada falla
     */
    private ResultActions anonymous(final MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    /**
     * Comprueba que la llamada paso la autorizacion: cualquier cosa menos 401, 403 o 404.
     *
     * @param result la respuesta
     */
    private static void assertPassedAuthorization(final MvcResult result) {
        assertThat(result.getResponse().getStatus()).isNotIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value(),
                HttpStatus.NOT_FOUND.value());
    }

    private BigDecimal pointsOf(final Seed seed) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT points_obtained FROM teoricos.evaluation_item WHERE id = ?", BigDecimal.class,
                seed.detail().getId());
    }

    private BigDecimal gradeOf(final Seed seed) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE id = ?", BigDecimal.class,
                seed.evaluation().getId());
    }

    /**
     * Arma un contenido del duenio con una respuesta abierta, su entrega y su respuesta en la cola.
     *
     * @param pending {@code true} si la entrega sigue esperando la nota del profesor; {@code false} si ya tiene nota
     * @return lo creado, para pedir por sus ids
     */
    private Seed seed(final boolean pending) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, OWNER, now);
        item.addVersion("Enunciado de la matriz", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explicar\"}",
                "{\"rubric\":\"Fundamentar\"}", now);
        final var version = items.saveAndFlush(item).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), OWNER, now);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(version, 1, POINTS);
        final ContentEntity savedContent = contents.saveAndFlush(content);
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(savedContent.getId()).contentVersion(1).studentId(STUDENT)
                .status(pending ? EvaluationStatus.PENDING : EvaluationStatus.FINAL).correction("DEFERRED")
                .grade(pending ? null : GRADE).createdAt(now).closedAt(pending ? null : now)
                .answersSnapshot("[{\"item_version_id\":" + version.getId()
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                savedContent.getItems().getFirst().getId(), POINTS, pending ? null : GRADE));
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), now);
        if (!pending) {
            correction.markCorrected(OWNER, now);
        }
        return new Seed(savedContent, evaluation, detail, corrections.saveAndFlush(correction));
    }

    /**
     * Lo que armo {@link #seed(boolean)}.
     *
     * @param content    el contenido del duenio
     * @param evaluation la entrega
     * @param detail     la respuesta dentro de la entrega
     * @param correction la correccion manual de la respuesta
     */
    private record Seed(ContentEntity content, EvaluationEntity evaluation, EvaluationItemEntity detail,
                        ManualCorrectionEntity correction) {
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
