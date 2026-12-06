package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Llamadas HTTP que comparten los escenarios de reglas combinadas (HT-20): el
 * profesor arma el grafo y sus reglas por la API; el Motor consulta el gate y
 * el alumno consulta su avance. Todo con los headers que pondría el Gateway.
 */
final class GateReglasBddHttp {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Cliente MVC con los filtros de seguridad reales. */
    private final MockMvc mvc;

    /** Cohorte del escenario. */
    private final UUID courseId;

    /** Profesor dueño de la cohorte. */
    private final UUID professorId;

    /**
     * Arma el cliente de un escenario.
     * @param client cliente MVC
     * @param course cohorte aislada del escenario
     * @param professor profesor que edita el roadmap
     */
    GateReglasBddHttp(MockMvc client, UUID course, UUID professor) {
        this.mvc = client;
        this.courseId = course;
        this.professorId = professor;
    }

    /**
     * Crea una unidad en el roadmap del curso.
     * @param name nombre de la unidad
     * @param order posición de la unidad
     * @return identificador de la unidad
     * @throws Exception si falla el request
     */
    UUID createSection(String name, int order) throws Exception {
        String json = "{\"name\":\"" + name + " " + UUID.randomUUID() + "\",\"sort_order\":" + order + "}";
        return created(post(API + "/courses/" + courseId + "/sections"), json);
    }

    /**
     * Crea un desafío obligatorio de vidas estándar en la unidad.
     * @param sectionId unidad destino
     * @param order posición del nodo
     * @param challengeId desafío del Motor, publicado y del profesor
     * @return identificador del nodo
     * @throws Exception si falla el request
     */
    UUID createChallenge(UUID sectionId, int order, UUID challengeId) throws Exception {
        String json = "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Desafío " + UUID.randomUUID()
                + "\",\"sort_order\":" + order + ",\"challenge_id\":\"" + challengeId
                + "\",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}";
        return created(post(API + "/sections/" + sectionId + "/nodes"), json);
    }

    /**
     * Guarda las reglas de una unidad.
     * @param sectionId unidad que exige los requisitos
     * @param body cuerpo del PATCH, plano o con árbol
     * @return la respuesta, para que el paso decida qué esperar
     * @throws Exception si falla el request
     */
    ResultActions patchSectionRules(UUID sectionId, String body) throws Exception {
        return mvc.perform(patch(API + "/sections/" + sectionId + "/rules").with(professor())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /**
     * Guarda las reglas de un nodo.
     * @param nodeId nodo que exige los requisitos
     * @param body cuerpo del PATCH, plano o con árbol
     * @return la respuesta, para que el paso decida qué esperar
     * @throws Exception si falla el request
     */
    ResultActions patchNodeRules(UUID nodeId, String body) throws Exception {
        return mvc.perform(patch(API + "/nodes/" + nodeId + "/rules").with(professor())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /**
     * Da de baja una unidad.
     * @param sectionId unidad
     * @throws Exception si falla el request
     */
    void deleteSection(UUID sectionId) throws Exception {
        mvc.perform(delete(API + "/sections/" + sectionId).with(professor())).andExpect(status().isNoContent());
    }

    /**
     * Lo que responde el Gate cuando el Motor consulta la elegibilidad.
     * @param studentId alumno consultado
     * @param nodeId nodo consultado
     * @return el campo {@code data} de la respuesta: {@code eligible} y {@code reason}
     * @throws Exception si falla el request
     */
    Map<String, Object> gate(UUID studentId, UUID nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId
                        + "/nodes/" + nodeId + "/eligibility")
                        .header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString())
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "roadmap.gate.read"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, Object> data = JsonPath.read(body, "$.data");
        assertEquals(courseId.toString(), data.get("course_cohort_id"));
        return data;
    }

    /**
     * Lo que ve el alumno en su avance para un nodo.
     * @param studentId alumno que consulta con su sesión
     * @param nodeId nodo buscado
     * @return {@code status} y {@code block_reason} del nodo
     * @throws Exception si falla el request
     */
    Map<String, Object> progressOf(UUID studentId, UUID nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .header("X-Principal-Type", "user")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", Roles.STUDENT))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertEquals(1, found.size(), "el nodo debe aparecer una sola vez en el avance");
        return found.getFirst();
    }

    private UUID created(MockHttpServletRequestBuilder request, String json) throws Exception {
        MockHttpServletResponse response = mvc.perform(request.with(professor())
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn().getResponse();
        String body = response.getContentAsString();
        assertEquals(201, response.getStatus(), body);
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
