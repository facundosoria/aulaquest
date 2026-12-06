package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de las relaciones con tipo guardadas en Postgres (HU-65, T-65.5):
 * crear las informativas sin bloquear, ver los requires que arman las reglas,
 * rechazar un requires suelto o un tipo fuera del catálogo, relacionar
 * unidades, ocultar tipos y borrar. Flujo real contra H2 por HTTP. Frases
 * propias: el estado no se comparte entre clases de steps.
 */
public class TypedRelationsApiBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Matrícula del alumno en el curso. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Roadmap principal de la cohorte. */
    private String roadmapId;

    /** Primera unidad, con los temas. */
    private String firstSectionId;

    /** Ids de los temas y de la segunda unidad, por nombre. */
    private final Map<String, String> ids = new HashMap<>();

    /** Relación creada en el escenario. */
    private String relationId;

    /** Última respuesta. */
    private ResultActions response;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        roadmapId = null;
        firstSectionId = null;
        relationId = null;
        response = null;
        ids.clear();
        ownership.setOwner(true);
    }

    /**
     * Una unidad con dos temas de contenido obligatorios, sin requisitos entre ellos.
     * @param first primer tema
     * @param second segundo tema
     */
    @Dado("los temas {string} y {string} en una unidad del roadmap")
    public void twoTopics(String first, String second) throws Exception {
        firstSectionId = createSection("Fundamentos", 1);
        ids.put(first, createTopic(first, 1));
        ids.put(second, createTopic(second, 2));
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        roadmapId = JsonPath.read(roadmap, "$.data.roadmap_id");
    }

    /**
     * Otra unidad del mismo roadmap.
     * @param name nombre de la unidad
     */
    @Dado("una segunda unidad {string} en el roadmap")
    public void secondUnit(String name) throws Exception {
        ids.put(name, createSection(name, 2));
    }

    /**
     * Un alumno con matrícula activa en la cohorte.
     */
    @Dado("un alumno inscripto en el curso de los temas")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /**
     * Una relación ya creada antes de la acción del escenario.
     * @param source tema origen
     * @param target tema destino
     * @param type tipo del catálogo
     */
    @Dado("el profesor relacionó {string} con {string} como {word}")
    public void existingRelation(String source, String target, String type) throws Exception {
        String body = postRelation(ids.get(source), ids.get(target), type)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        relationId = JsonPath.read(body, "$.data.id");
    }

    /**
     * Alta de una relación entre dos temas por la API nueva.
     * @param source tema origen
     * @param target tema destino
     * @param type valor del tipo, del catálogo o no
     */
    @Cuando("el profesor relaciona {string} con {string} como {word}")
    public void relateTopics(String source, String target, String type) throws Exception {
        response = postRelation(ids.get(source), ids.get(target), type);
    }

    /**
     * Alta de una relación entre la primera unidad y otra.
     * @param target unidad destino
     * @param type tipo del catálogo
     */
    @Cuando("el profesor relaciona la primera unidad con {string} como {word}")
    public void relateUnits(String target, String type) throws Exception {
        response = postRelation(firstSectionId, ids.get(target), type);
    }

    /**
     * El requires se arma con el alta de prerrequisito de siempre (regla del nodo).
     * @param node tema que queda bloqueado
     * @param prerequisite tema que hay que completar antes
     */
    @Cuando("el profesor arma la regla de {string} pidiendo {string}")
    public void addRule(String node, String prerequisite) throws Exception {
        mvc.perform(post(API + "/nodes/" + ids.get(node) + "/prerequisites").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + ids.get(prerequisite) + "\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * Oculta un tipo en el mapa del roadmap.
     * @param type tipo a ocultar
     */
    @Cuando("el profesor oculta el tipo {word}")
    public void hideType(String type) throws Exception {
        replaceHiddenTypes("[\"" + type + "\"]");
    }

    /**
     * Deja todos los tipos visibles.
     */
    @Cuando("el profesor vuelve a mostrar todos los tipos")
    public void showAllTypes() throws Exception {
        replaceHiddenTypes("[]");
    }

    /**
     * Borra la relación creada en el Dado.
     */
    @Cuando("el profesor borra esa relación")
    public void deleteRelation() throws Exception {
        mvc.perform(delete(API + "/roadmaps/" + roadmapId + "/relations/" + relationId).with(professor()))
                .andExpect(status().isNoContent());
    }

    /**
     * La relación quedó guardada con su tipo y no cuenta para el desbloqueo.
     * @param type tipo esperado
     */
    @Entonces("la relación queda guardada como {word} sin afectar el desbloqueo")
    public void savedWithoutUnlock(String type) throws Exception {
        response.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.relation_type").value(type))
                .andExpect(jsonPath("$.data.affects_unlock").value(false));
        assertEquals(List.of(type), relationTypes());
    }

    /**
     * La relación quedó guardada entre dos unidades.
     * @param type tipo esperado
     */
    @Entonces("la relación queda guardada como {word} entre unidades")
    public void savedBetweenUnits(String type) throws Exception {
        response.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.element").value("section"))
                .andExpect(jsonPath("$.data.relation_type").value(type));
    }

    /**
     * El alumno tiene el tema habilitado aunque no completó el otro.
     * @param target tema que debería estar habilitado
     * @param source tema que no completó
     */
    @Entonces("el alumno puede empezar {string} sin haber completado {string}")
    public void studentCanStart(String target, String source) throws Exception {
        assertEquals("enabled", statusOf(target));
        assertEquals("enabled", statusOf(source));
    }

    /**
     * El listado de relaciones trae el requires de la regla.
     * @param source tema que hay que completar antes
     * @param target tema bloqueado
     */
    @Entonces("las relaciones del roadmap muestran {string} requires {string}")
    public void listShowsRequires(String source, String target) throws Exception {
        mvc.perform(get(API + "/roadmaps/" + roadmapId + "/relations").with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].relation_type").value("requires"))
                .andExpect(jsonPath("$.data[0].source_id").value(ids.get(source)))
                .andExpect(jsonPath("$.data[0].target_id").value(ids.get(target)))
                .andExpect(jsonPath("$.data[0].affects_unlock").value(true));
    }

    /**
     * El alumno ve el tema bloqueado en su progreso.
     * @param topic tema bloqueado
     */
    @Entonces("el alumno ve {string} bloqueado")
    public void studentSeesLocked(String topic) throws Exception {
        assertEquals("locked", statusOf(topic));
    }

    /**
     * La API rechazó el alta con el código del catálogo de errores.
     * @param code código esperado
     */
    @Entonces("la relación se rechaza con el código {word}")
    public void rejectedWithCode(String code) throws Exception {
        response.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));
    }

    /**
     * El roadmap no tiene ninguna relación.
     */
    @Entonces("el roadmap no tiene relaciones")
    public void noRelations() throws Exception {
        assertEquals(List.of(), relationTypes());
    }

    /**
     * Los tipos ocultos del roadmap son exactamente el indicado.
     * @param type único tipo oculto esperado
     */
    @Entonces("los tipos ocultos del roadmap son {word}")
    public void hiddenTypesAre(String type) throws Exception {
        assertEquals(List.of(type), hiddenTypes());
    }

    /**
     * El roadmap no oculta ningún tipo.
     */
    @Entonces("el roadmap no tiene tipos ocultos")
    public void noHiddenTypes() throws Exception {
        assertEquals(List.of(), hiddenTypes());
    }

    private ResultActions postRelation(String source, String target, String type) throws Exception {
        return mvc.perform(post(API + "/roadmaps/" + roadmapId + "/relations").with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"source_id\":\"" + source + "\",\"target_id\":\"" + target
                        + "\",\"relation_type\":\"" + type + "\"}"));
    }

    private void replaceHiddenTypes(String typesJson) throws Exception {
        mvc.perform(put(API + "/roadmaps/" + roadmapId + "/hidden-relation-types").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hidden_types\":" + typesJson + "}"))
                .andExpect(status().isOk());
    }

    private List<String> relationTypes() throws Exception {
        String body = mvc.perform(get(API + "/roadmaps/" + roadmapId + "/relations").with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].relation_type");
    }

    private List<String> hiddenTypes() throws Exception {
        String body = mvc.perform(get(API + "/roadmaps/" + roadmapId + "/graph").with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.layout.hidden_types");
    }

    private String statusOf(String topic) throws Exception {
        String progress = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(student()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> statuses = JsonPath.read(progress,
                "$.data.nodes[?(@.node_id == '" + ids.get(topic) + "')].status");
        return statuses.get(0);
    }

    private String createSection(String name, int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createTopic(String name, int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + firstSectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"" + name + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\","
                                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /**
     * Headers que inyecta el Gateway para el profesor.
     * @return post-procesador del request
     */
    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }

    /**
     * Headers del alumno del escenario.
     * @return post-procesador del request
     */
    private RequestPostProcessor student() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", studentId.toString());
            request.addHeader("X-User-Roles", Roles.STUDENT);
            return request;
        };
    }
}
