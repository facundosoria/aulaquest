package ar.edu.utn.frc.tup.p4.assessment.robotskin.web;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkin;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinNotOwnedException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinSelection;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinService;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.UnknownRobotSkinException;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RobotSkinController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({RobotSkinExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class RobotSkinControllerTest {

    private static final UUID SESSION = UUID.randomUUID();
    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String BASE = "/api/practical-challenge/assessment/sessions/";
    private static final String ERROR = "https://tpi.utn.frc/errors/";
    private static final SessionPrincipal PRINCIPAL = new SessionPrincipal(SESSION, ATTEMPT_ID, "student-1", "key",
            "spki", Set.of(SessionScope.INGEST));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RobotSkinService service;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder builder) {
        return builder.header("X-Principal-Type", "assessment")
                .header("X-User-Id", "student-1")
                .header("X-Attempt-Id", ATTEMPT_ID)
                .header("X-Assessment-Scopes", "assessment.ingest")
                .requestAttr(SessionPrincipal.ATTRIBUTE, PRINCIPAL);
    }

    private MockHttpServletRequestBuilder equip(UUID session, String body) {
        return authenticated(put(BASE + session + "/robot-skin")).contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    void listsTheSkinsInSnakeCase() throws Exception {
        when(service.selection(PRINCIPAL)).thenReturn(new RobotSkinSelection(RobotSkin.ROBOT_SKIN_RED,
                List.of(RobotSkin.ROBOT_SKIN_RED), RobotSkin.ROBOT_SKIN_BLUE));

        mockMvc.perform(authenticated(get(BASE + SESSION + "/robot-skins")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.equipped").value("ROBOT_SKIN_RED"))
                .andExpect(jsonPath("$.owned[0]").value("ROBOT_SKIN_RED"))
                .andExpect(jsonPath("$.default").value("ROBOT_SKIN_BLUE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void answers503WhenTheRoadmapOrTheMarketAreDown() throws Exception {
        when(service.selection(PRINCIPAL)).thenThrow(new RobotSkinUnavailableException("down", null));

        mockMvc.perform(authenticated(get(BASE + SESSION + "/robot-skins")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR + "robot-skin-unavailable"))
                .andExpect(jsonPath("$.code").value("robot-skin-unavailable"));
    }

    @Test
    void equipsASkinTakingTheStudentFromTheSession() throws Exception {
        when(service.equip(PRINCIPAL, "ROBOT_SKIN_GOLD")).thenReturn(RobotSkin.ROBOT_SKIN_GOLD);

        mockMvc.perform(equip(SESSION, "{\"skin_id\":\"ROBOT_SKIN_GOLD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.equipped").value("ROBOT_SKIN_GOLD"));
    }

    @Test
    void aSkinThatIsNotOwnedIs403WithItsStableCode() throws Exception {
        when(service.equip(eq(PRINCIPAL), any())).thenThrow(new RobotSkinNotOwnedException());

        mockMvc.perform(equip(SESSION, "{\"skin_id\":\"ROBOT_SKIN_GOLD\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "robot-skin-not-owned"))
                // The desktop tells "not yours" from an outage by this member, so it is part of the contract.
                .andExpect(jsonPath("$.code").value("robot-skin-not-owned"));
    }

    @Test
    void anUnknownSkinIs400() throws Exception {
        when(service.equip(eq(PRINCIPAL), any())).thenThrow(new UnknownRobotSkinException());

        mockMvc.perform(equip(SESSION, "{\"skin_id\":\"ROBOT_SKIN_PINK\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anUnavailableBridgeOnEquipIs503() throws Exception {
        when(service.equip(eq(PRINCIPAL), any())).thenThrow(new RobotSkinUnavailableException("down", null));

        mockMvc.perform(equip(SESSION, "{\"skin_id\":\"ROBOT_SKIN_RED\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void theStudentInTheBodyIsIgnored() throws Exception {
        when(service.equip(PRINCIPAL, "ROBOT_SKIN_RED")).thenReturn(RobotSkin.ROBOT_SKIN_RED);

        mockMvc.perform(equip(SESSION, "{\"skin_id\":\"ROBOT_SKIN_RED\",\"student_id\":\"someone-else\"}"))
                .andExpect(status().isOk());
        verify(service).equip(PRINCIPAL, "ROBOT_SKIN_RED");
    }

    @Test
    void aPathWithAnotherSessionIsNotFoundAndTouchesNothing() throws Exception {
        UUID other = UUID.randomUUID();

        mockMvc.perform(authenticated(get(BASE + other + "/robot-skins"))).andExpect(status().isNotFound());
        mockMvc.perform(equip(other, "{\"skin_id\":\"ROBOT_SKIN_RED\"}")).andExpect(status().isNotFound());
        verify(service, never()).selection(any());
        verify(service, never()).equip(any(), any());
    }
}
