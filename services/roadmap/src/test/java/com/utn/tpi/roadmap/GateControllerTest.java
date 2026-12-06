package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.GateController;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;
import java.util.function.Supplier;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-15: contrato web del gate que consulta el Motor, y pre-chequeo del alumno (HU-48).
 * Slice MVC con el filtro real del Gateway: el gate del Motor solo admite
 * servicio; el pre-chequeo, solo al alumno de su propio token.
 */
@WebMvcTest(GateController.class)
@Import(SecurityConfig.class)
@EnableWebSecurity
class GateControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Evaluación funcional, simulada. */
    @MockitoBean
    private GateService gateService;

    /** Local organization source for the service route. */
    @MockitoBean
    private RoadmapResolver roadmaps;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Alumno consultado. */
    private final UUID studentId = UUID.randomUUID();

    /** Nodo consultado. */
    private final UUID nodeId = UUID.randomUUID();

    /**
     * El Motor habilitado recibe eligible true sin motivo.
     */
    @Test
    void serviceSeesEligible() throws Exception {
        UUID challengeId = UUID.randomUUID();
        when(gateService.evaluateForMotor(courseId, nodeId, studentId, true))
                .thenReturn(GateEvaluation.allowed(challengeId, AttemptType.NORMAL, true, courseId, true));

        mvc.perform(eligibility().with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data.attempt_type").value("NORMAL"))
                .andExpect(jsonPath("$.data.is_mandatory").value(true))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data.is_exam").value(true));

        verify(gateService).evaluateForMotor(courseId, nodeId, studentId, true);
    }

    @Test
    void serviceWithProgressReadScopeIsForbidden() throws Exception {
        mvc.perform(eligibility().with(actingAsService("roadmap.progress.read")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(gateService);
    }

    /**
     * HU-41, T-41.2: el gate agrega los parámetros efectivos sin romper los campos existentes.
     */
    @Test
    void serviceSeesChallengeParameters() throws Exception {
        UUID challengeId = UUID.randomUUID();
        when(gateService.evaluateForMotor(courseId, nodeId, studentId, true))
                .thenReturn(GateEvaluation.allowed(challengeId, AttemptType.NORMAL, true, courseId, false)
                        .withChallengeParameters(new ChallengeParameters(3, 45, null, false)));

        mvc.perform(eligibility().with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data.is_mandatory").value(true))

                .andExpect(jsonPath("$.data.custom_parameters.allowed_retries").value(3))
                .andExpect(jsonPath("$.data.custom_parameters.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.data.custom_parameters.is_exam").value(false));

        verify(gateService).evaluateForMotor(courseId, nodeId, studentId, true);
    }

    /**
     * HU-41, T-41.2: los nulls de parámetros viajan explícitos también en el slice MVC.
     */
    @Test
    void serviceSeesExplicitNullsInChallengeParameters() throws Exception {
        when(gateService.evaluateForMotor(courseId, nodeId, studentId, true))
                .thenReturn(GateEvaluation.allowed(UUID.randomUUID(), AttemptType.LLM, false, courseId, true)
                        .withChallengeParameters(new ChallengeParameters(null, null, null, true)));

        mvc.perform(eligibility().with(actingAsService()))
                .andExpect(status().isOk())

                .andExpect(jsonPath("$.data.custom_parameters.allowed_retries").value(nullValue()))
                .andExpect(jsonPath("$.data.custom_parameters.time_limit_minutes").value(nullValue()))
                .andExpect(jsonPath("$.data.custom_parameters.is_exam").value(true));

        verify(gateService).evaluateForMotor(courseId, nodeId, studentId, true);
    }

    /**
     * El bloqueo funcional viaja con el motivo del vocabulario v3.
     */
    @Test
    void serviceSeesBlockedReason() throws Exception {
        when(gateService.evaluateForMotor(courseId, nodeId, studentId, true))
                .thenReturn(GateEvaluation.blocked(GateReason.NO_LIVES, null, AttemptType.NORMAL, false, courseId));

        mvc.perform(eligibility().with(actingAsService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("no_lives"))
                .andExpect(jsonPath("$.data.is_mandatory").value(false))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()));

        verify(gateService).evaluateForMotor(courseId, nodeId, studentId, true);
    }

    /**
     * Un servicio sin el scope dedicado no puede evaluar el gate.
     */
    @Test
    void serviceWithoutGateScopeIsForbidden() throws Exception {
        mvc.perform(eligibility()
                        .header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString())
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "some-other.scope"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(gateService);
    }

    /**
     * DT-01: el scope de otro endpoint (ventana de desafío) no habilita el gate, y el 403 es problem+json.
     */
    @Test
    void serviceWithAnotherRoadmapScopeIsForbiddenWithProblemJson() throws Exception {
        mvc.perform(eligibility().with(actingAsService("roadmap.restrictions.read")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(gateService);
    }

    /**
     * DT-01: el scope se compara entero; un valor parecido no alcanza.
     * @param scopes valor de X-Service-Scopes
     */
    @ParameterizedTest
    @ValueSource(strings = {"roadmap.gate.readonly", "roadmap.gate", "ROADMAP.GATE.READ", "xroadmap.gate.read"})
    void serviceWithLookalikeScopeIsForbidden(String scopes) throws Exception {
        mvc.perform(eligibility().with(actingAsService(scopes)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(gateService);
    }

    /**
     * DT-01: el scope del gate se acepta aunque el servicio tenga otros en la lista.
     */
    @Test
    void serviceWithGateScopeAmongOthersSeesEligible() throws Exception {
        when(gateService.evaluateForMotor(courseId, nodeId, studentId, true))
                .thenReturn(GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, true, courseId, false));

        mvc.perform(eligibility().with(actingAsService("roadmap.progress.read, roadmap.gate.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true));

        verify(gateService).evaluateForMotor(courseId, nodeId, studentId, true);
    }

    /**
     * La identidad de usuario no es servicio: 403 sin evaluar.
     */
    @Test
    void userPrincipalIsForbidden() throws Exception {
        mvc.perform(eligibility().with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());
    }

    /**
     * Sin identidad del Gateway: 401.
     */
    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(eligibility()).andExpect(status().isUnauthorized());
    }

    /**
     * HU-48, T-31.5: el alumno pregunta con su sesión y se evalúa con el id de su token.
     */
    @Test
    void studentAsksForOwnEligibility() throws Exception {
        when(gateService.evaluateForStudent(courseId, nodeId, studentId))
                .thenReturn(GateEvaluation.blocked(GateReason.CONTENT_NOT_READ, null, AttemptType.NORMAL, true,
                        courseId).withChallengeType(ChallengeType.THEORETICAL));

        mvc.perform(get(API + "/courses/" + courseId + "/nodes/" + nodeId + "/eligibility")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("content_not_read"))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data.challenge_type").value("THEORETICAL"));

        // #377: the student path asks for the challenge type; the Motor's path never does.
        verify(gateService).evaluateForStudent(courseId, nodeId, studentId);
        verify(gateService, never()).evaluateForMotor(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    /**
     * El pre-chequeo es solo del alumno: un profesor recibe 403 sin evaluar.
     */
    @Test
    void professorCannotUseTheStudentPreCheck() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/nodes/" + nodeId + "/eligibility")
                        .with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(gateService);
    }

    /**
     * Arma el GET de elegibilidad.
     * @return el request sin autenticar
     */
    private MockHttpServletRequestBuilder eligibility() {
        return get(API + "/courses/" + courseId + "/students/" + studentId + "/nodes/" + nodeId
                + "/eligibility");
    }

    /**
     * Identidad técnica que el Gateway ya validó.
     * @return el procesador que agrega los headers de servicio
     */
    private static RequestPostProcessor actingAsService() {
        return actingAsService("roadmap.gate.read");
    }

    /**
     * Identidad técnica con el scope que inyecta el Gateway.
     * @param scopes scope declarado por el servicio
     * @return el procesador que agrega los headers de servicio
     */
    private static RequestPostProcessor actingAsService(String scopes) {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", scopes);
            return request;
        };
    }

    /**
     * Headers que inyecta el Gateway.
     * @param role rol en X-User-Roles
     * @param userId X-User-Id
     * @return el procesador que agrega los headers
     */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
