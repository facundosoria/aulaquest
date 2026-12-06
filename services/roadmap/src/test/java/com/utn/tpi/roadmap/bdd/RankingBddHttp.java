package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Llamada al ranking y armado de matrículas que comparten los pasos BDD del
 * ranking (HU-24 y HU-45): la ruta y los headers del Gateway viven en un solo lugar.
 */
final class RankingBddHttp {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Clase de utilidades. */
    private RankingBddHttp() {
    }

    /**
     * Cliente MVC con los filtros de seguridad reales.
     * @param context contexto web de la aplicación
     * @return el cliente
     */
    static MockMvc mvc(WebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /**
     * Pide el ranking de la cohorte con la identidad que pondría el Gateway.
     * @param mvc cliente MVC
     * @param courseId cohorte consultada
     * @param role rol del usuario
     * @param userId usuario que consulta
     * @return la respuesta del endpoint
     * @throws Exception si falla el request
     */
    static ResultActions ranking(MockMvc mvc, UUID courseId, String role, UUID userId) throws Exception {
        return ranking(mvc, courseId, role, userId, null);
    }

    /**
     * Pide el ranking de la cohorte con la identidad que pondría el Gateway y filtro opcional de comisión.
     * @param mvc cliente MVC
     * @param courseId cohorte consultada
     * @param role rol del usuario
     * @param userId usuario que consulta
     * @param groupId comisión para filtrar o null
     * @return la respuesta del endpoint
     * @throws Exception si falla el request
     */
    static ResultActions ranking(MockMvc mvc, UUID courseId, String role, UUID userId, UUID groupId) throws Exception {
        var request = get(API + "/courses/" + courseId + "/ranking")
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role);
        if (groupId != null) {
            request.param("group_id", groupId.toString());
        }
        return mvc.perform(request);
    }

    /**
     * Pide el ranking de la cohorte con parámetros de URL arbitrarios (paginación).
     * @param mvc cliente MVC
     * @param courseId cohorte consultada
     * @param role rol del usuario
     * @param userId usuario que consulta
     * @param params parámetros de la URL
     * @return la respuesta del endpoint
     * @throws Exception si falla el request
     */
    static ResultActions rankingWith(MockMvc mvc, UUID courseId, String role, UUID userId, Map<String, String> params)
            throws Exception {
        var request = get(API + "/courses/" + courseId + "/ranking")
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role);
        params.forEach(request::param);
        return mvc.perform(request);
    }

    /**
     * Matrícula activa de un alumno nuevo, todavía sin guardar.
     * @param courseId cohorte
     * @param totalXp XP de la cohorte del alumno
     * @return la matrícula
     */
    static StudentCourseEntity enrollment(UUID courseId, long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        return enrollment;
    }
}
