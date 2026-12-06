package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.inventory.InventoryItem;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos HTTP de los escenarios BDD del inventario (HU-40, T-40.2).
 * <p>
 * Solo lectura: el puerto de Inventario expone {@code fetchEquipSummary} y no
 * tiene operación de equipar, que es de Accounting y del Mercado. Ningún paso
 * de estos escenarios escribe estado, y eso es justamente lo que el tercer
 * escenario verifica.
 */
public class ItemInventoryBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Tablas funcionales que una lectura de inventario nunca debe modificar. */
    private static final List<String> STATE_TABLES = List.of(
            "student_course", "content_reading", "completed_node", "node_unlock", "xp_movement");

    /** Ítem del escenario, comprado en el Mercado. */
    private static final InventoryItem SHIELD = InventoryHttpScenario.item(
            "SHIELD-001", "SHIELD x2", "SHIELD", "LIFE_PROTECTION", "ALL", "EQUIPPED", 2, 2);

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas funcionales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Accounting guionado, sin red. */
    @Autowired
    private InventoryHttpScenario inventory;

    /** Conteo independiente de las tablas funcionales. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Respuestas obtenidas en orden. */
    private final java.util.ArrayList<ResultActions> responses = new java.util.ArrayList<>();

    /** Foto de las tablas antes de la lectura. */
    private Map<String, Long> stateBefore;

    /** Prepara cliente MVC e isola el escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        responses.clear();
        stateBefore = Map.of();
        inventory.reset();
        inventory.setSingleItem(SHIELD);
    }

    /** Matricula al alumno activo con un ítem comprado en el Mercado. */
    @Dado("un alumno inscripto con un ítem comprado en el Mercado")
    public void enrolledStudentWithMarketItem() {
        enroll();
        inventory.setSingleItem(SHIELD);
    }

    /** Matricula al alumno activo; el último dato queda ya consultado. */
    @Dado("un alumno inscripto que ya consultó su inventario")
    public void enrolledStudentWithPriorRead() throws Exception {
        enroll();
        inventory.setSingleItem(SHIELD);
        responses.add(callInventory());
    }

    /** Matricula al alumno activo y lee una vez para dejar dato conocido. */
    @Dado("un alumno inscripto que ve su inventario")
    public void enrolledStudentWithRead() throws Exception {
        enrolledStudentWithPriorRead();
    }

    /** Matricula al alumno activo sin ninguna lectura previa. */
    @Dado("un alumno inscripto que nunca consultó su inventario")
    public void enrolledStudentWithoutPriorRead() {
        enroll();
    }

    /** Mantiene al alumno sin fila de matrícula. */
    @Dado("un alumno que no está matriculado en el curso")
    public void studentWithoutEnrollment() {
        // La ausencia de fila es el estado funcional que debe observar la lectura.
    }

    /** Accounting deja de responder; sin lectura previa no hay dato conocido. */
    @Dado("el servicio de inventario deja de estar disponible")
    public void inventoryServiceGoesDown() {
        inventory.setUnavailable();
    }

    /** Accounting informa el mismo ítem pero ya sin equipar. */
    @Dado("Accounting informa que su ítem ya no está equipado")
    public void accountingReportsTheItemUnequipped() {
        inventory.setSingleItem(InventoryHttpScenario.item(
                "SHIELD-001", "SHIELD x2", "SHIELD", "LIFE_PROTECTION", "ALL", "AVAILABLE", 2, 2));
    }

    /** El alumno abre su inventario en la pantalla del recorrido. */
    @Cuando("el alumno abre su inventario en el roadmap")
    public void studentOpensInventory() throws Exception {
        stateBefore = persistentState();
        responses.add(callInventory());
    }

    /** El alumno repite la lectura, como al recargar la pantalla. */
    @Cuando("el alumno abre su inventario dos veces")
    public void studentOpensInventoryTwice() throws Exception {
        stateBefore = persistentState();
        responses.add(callInventory());
        responses.add(callInventory());
    }

    /** El alumno reintenta la lectura con la dependencia caída. */
    @Cuando("el alumno vuelve a consultar su inventario")
    public void studentReopensInventory() throws Exception {
        stateBefore = persistentState();
        responses.add(callInventory());
    }

    /** El alumno consulta sin tener dato conocido alguno. */
    @Cuando("el alumno consulta su inventario")
    public void studentQueriesInventory() throws Exception {
        responses.add(callInventory());
    }

    /** El ítem llega con efecto, estado y cargas, y el dato es vigente. */
    @Entonces("ve el ítem con su efecto y su estado reales")
    public void seesItemWithRealEffectAndStatus() throws Exception {
        responses.getLast().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].catalog_item_id").value("SHIELD-001"))
                .andExpect(jsonPath("$.data.items[0].item_name").value("SHIELD x2"))
                .andExpect(jsonPath("$.data.items[0].item_effect").value("LIFE_PROTECTION"))
                .andExpect(jsonPath("$.data.items[0].applicable_challenge_scope").value("ALL"))
                .andExpect(jsonPath("$.data.items[0].status").value("EQUIPPED"))
                .andExpect(jsonPath("$.data.items[0].max_charges").value(2))
                .andExpect(jsonPath("$.data.items[0].remaining_uses").value(2));
    }

    /** El dato vigente no se marca desactualizado ni lleva aviso. */
    @Entonces("la respuesta informa que el dato está vigente")
    public void responseIsMarkedAsCurrent() throws Exception {
        responses.getLast().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.notice").doesNotExist());
    }

    /** Dos lecturas seguidas devuelven el mismo estado de ítems. */
    @Entonces("las dos respuestas traen los mismos ítems en el mismo estado")
    public void bothReadsReturnTheSameItems() throws Exception {
        assertEquals(2, responses.size());
        for (ResultActions response : responses) {
            response.andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[0].item_instance_id")
                            .value(SHIELD.itemInstanceId().toString()))
                    .andExpect(jsonPath("$.data.items[0].status").value("EQUIPPED"))
                    .andExpect(jsonPath("$.data.stale").value(false));
        }
    }

    /** La lectura no escribe en ninguna tabla funcional. */
    @Entonces("la consulta no modifica el estado persistido")
    public void readDoesNotModifyState() {
        assertEquals(stateBefore, persistentState());
    }

    /** La respuesta muestra el dato viejo marcado como desactualizado. */
    @Entonces("ve el último dato conocido con aviso de desactualización")
    public void seesLastKnownWithStaleNotice() throws Exception {
        responses.getLast().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stale").value(true))
                .andExpect(jsonPath("$.data.notice").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].catalog_item_id").value("SHIELD-001"))
                .andExpect(jsonPath("$.data.items[0].status").value("EQUIPPED"));
    }

    /** La degradación no bloquea la lectura: sigue habiendo inventario visible. */
    @Entonces("el alumno puede seguir leyendo su inventario")
    public void studentCanStillReadInventory() throws Exception {
        responses.getLast().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].item_name").value("SHIELD x2"));
    }

    /** Sin dato conocido no se inventa un inventario vacío: es un 503. */
    @Entonces("la respuesta es 503 y no lista ningún ítem")
    public void responseIs503WithoutAnyItem() throws Exception {
        responses.getLast().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.items").doesNotExist());
    }

    /** El alumno ajeno no ve nada del curso. */
    @Entonces("la respuesta es 403 y no lista ningún ítem")
    public void responseIs403WithoutAnyItem() throws Exception {
        responses.getLast().andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.items").doesNotExist());
    }

    /** El estado nuevo de Accounting aparece tal cual en la próxima lectura. */
    @Entonces("ve el estado nuevo del ítem sin pasar por el roadmap")
    public void seesNewStateFromAccounting() throws Exception {
        responses.getLast().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].catalog_item_id").value("SHIELD-001"))
                .andExpect(jsonPath("$.data.items[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.stale").value(false));
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    private ResultActions callInventory() throws Exception {
        String url = API + "/courses/" + courseId + "/inventory";
        return mvc.perform(get(url).with(actingAsStudent()).header("X-Request-Id", "bdd-inventory"));
    }

    private Map<String, Long> persistentState() {
        Map<String, Long> state = new LinkedHashMap<>();
        for (String table : STATE_TABLES) {
            Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
            state.put(table, count);
        }
        return state;
    }

    /** Headers que inyecta el Gateway para el alumno del escenario. */
    private RequestPostProcessor actingAsStudent() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", studentId.toString());
            request.addHeader("X-User-Roles", Roles.STUDENT);
            return request;
        };
    }
}



