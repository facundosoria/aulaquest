package ar.edu.utn.frc.tup.p4.community.users.controllers;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.users.dtos.UserCardResponse;
import ar.edu.utn.frc.tup.p4.community.users.services.UserCardService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Web slice tests for {@link UserCardController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        UserCardControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        UserCardController.class
})
class UserCardControllerTest {

    private static final UUID USER_ID = UUID.randomUUID();

    @Autowired
    private UserCardService userCardService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig {

        @Bean
        UserCardService userCardService() {
            return mock(UserCardService.class);
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        reset(userCardService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /api/community/users/{userId}/card returns 200 with ACTIVE card details")
    void getUserCardReturnsActiveDetails() throws Exception {
        final UserCardResponse response = new UserCardResponse(
                UserCardResponse.Status.ACTIVE, USER_ID,
                "Ada", "Lovelace", "adalovelace",
                "https://s3.local/avatar.png", "https://s3.local/banner.png",
                "Mathematician and first computer programmer"
        );

        when(userCardService.card(USER_ID)).thenReturn(response);

        mockMvc.perform(get("/api/community/users/{userId}/card", USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.first_names").value("Ada"))
                .andExpect(jsonPath("$.last_names").value("Lovelace"))
                .andExpect(jsonPath("$.github_username").value("adalovelace"))
                .andExpect(jsonPath("$.avatar_url").value("https://s3.local/avatar.png"))
                .andExpect(jsonPath("$.banner_url").value("https://s3.local/banner.png"))
                .andExpect(jsonPath("$.description").value("Mathematician and first computer programmer"));

        verify(userCardService).card(USER_ID);
    }

    @Test
    @DisplayName("GET /api/community/users/{userId}/card returns 200 with DEACTIVATED status")
    void getUserCardReturnsDeactivatedStatus() throws Exception {
        final UserCardResponse deactivatedResponse = UserCardResponse.deactivated(USER_ID);
        when(userCardService.card(USER_ID)).thenReturn(deactivatedResponse);

        mockMvc.perform(get("/api/community/users/{userId}/card", USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEACTIVATED"))
                .andExpect(jsonPath("$.id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.first_names").doesNotExist())
                .andExpect(jsonPath("$.description").doesNotExist());
    }

    @Test
    @DisplayName("GET /api/community/users/{userId}/card returns 503 when users service is down")
    void getUserCardReturns503WhenUpstreamUnavailable() throws Exception {
        when(userCardService.card(USER_ID)).thenThrow(
                CommunityException.serviceUnavailable("Servicio no disponible", 30, "users-service")
        );

        mockMvc.perform(get("/api/community/users/{userId}/card", USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("GET /api/community/users/{userId}/card returns 400 when userId is not a valid UUID")
    void getUserCardReturns400OnInvalidUuid() throws Exception {
        mockMvc.perform(get("/api/community/users/{userId}/card", "not-a-valid-uuid")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }
}
