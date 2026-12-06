package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.RobotSkinService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("RobotSkinController: skin ownership for the student and for a service")
class RobotSkinControllerTest {

    private static final String STUDENT = "usr-student-001";
    private static final String BASE = "/api/market/students";

    @Mock
    private RobotSkinService robotSkinService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new RobotSkinController(robotSkinService))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    @Test
    @DisplayName("GET /students/me/robot-skins answers the skins the caller owns, as {owned: [...]}")
    void myRobotSkins() throws Exception {
        when(robotSkinService.ownedSkins(TestOrganizations.ORG_A, STUDENT)).thenReturn(List.of("ROBOT_SKIN_RED"));

        mockMvc.perform(get(BASE + "/me/robot-skins").header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owned[0]").value("ROBOT_SKIN_RED"))
                .andExpect(jsonPath("$.owned.length()").value(1));
    }

    @Test
    @DisplayName("A student with no skins gets an empty list, never the free blue skin")
    void myRobotSkinsEmpty() throws Exception {
        when(robotSkinService.ownedSkins(TestOrganizations.ORG_A, STUDENT)).thenReturn(List.of());

        mockMvc.perform(get(BASE + "/me/robot-skins").header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owned.length()").value(0));
    }

    @Test
    @DisplayName("GET /students/{id}/robot-skins: a service reads any student of its organization")
    void serviceReadsAnyStudent() throws Exception {
        when(robotSkinService.ownedSkins(TestOrganizations.ORG_A, "usr-other"))
                .thenReturn(List.of("ROBOT_SKIN_SILVER", "ROBOT_SKIN_GOLD"));

        mockMvc.perform(get(BASE + "/usr-other/robot-skins").header(IdentityHeaders.PRINCIPAL_TYPE, "service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owned[0]").value("ROBOT_SKIN_SILVER"))
                .andExpect(jsonPath("$.owned[1]").value("ROBOT_SKIN_GOLD"));
    }

    @Test
    @DisplayName("The organization comes from the gateway context, not from the path")
    void usesTheCallerOrganization() throws Exception {
        when(robotSkinService.ownedSkins(TestOrganizations.ORG_A, "usr-other")).thenReturn(List.of());

        mockMvc.perform(get(BASE + "/usr-other/robot-skins").header(IdentityHeaders.PRINCIPAL_TYPE, "service"))
                .andExpect(status().isOk());

        verify(robotSkinService).ownedSkins(TestOrganizations.ORG_A, "usr-other");
    }
}
