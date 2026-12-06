package ar.edu.utn.frc.tup.p4.community.shared.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.security.JwksRefreshJob;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Web slice tests for {@link JwksStatusController}.
 *
 * <p>Note: The field {@code updatedAt} is intentionally camelCase because this controller is an
 * internal operational/diagnostic endpoint returning a raw Map, not an external RFC 9457 /
 * snake-case-wire-java public API.
 */
@SpringJUnitWebConfig(classes = {
        JwksStatusControllerTest.WebConfig.class,
        JwksStatusController.class
})
@TestPropertySource(properties = {
        "app.api.private-path=/api/community"
})
class JwksStatusControllerTest {

    @Value("${app.api.private-path}")
    private String privatePath;

    @Autowired
    private JwksRefreshJob refreshJob;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig {

        @Bean
        JwksRefreshJob jwksRefreshJob() {
            return mock(JwksRefreshJob.class);
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        reset(refreshJob);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET jwks-status returns 200 with ok status and key list")
    void statusReturnsOkPayload() throws Exception {
        final JwksRefreshJob.Status mockStatus = new JwksRefreshJob.Status(
                "ok", 2, List.of("kid-auth-1", "kid-auth-2"), "2026-10-31T01:30:00Z"
        );
        when(refreshJob.status()).thenReturn(mockStatus);

        mockMvc.perform(get(privatePath + "/jwks-status")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("community-service"))
                .andExpect(jsonPath("$.result").value("ok"))
                .andExpect(jsonPath("$.keys").value(2))
                .andExpect(jsonPath("$.kids[0]").value("kid-auth-1"))
                .andExpect(jsonPath("$.kids[1]").value("kid-auth-2"))
                .andExpect(jsonPath("$.updatedAt").value("2026-10-31T01:30:00Z"));

        verify(refreshJob).status();
    }

    @Test
    @DisplayName("GET jwks-status returns failed status when last refresh failed")
    void statusReturnsFailedPayload() throws Exception {
        final JwksRefreshJob.Status mockStatus = new JwksRefreshJob.Status(
                "failed", 1, List.of("kid-old"), "2026-10-30T22:00:00Z"
        );
        when(refreshJob.status()).thenReturn(mockStatus);

        mockMvc.perform(get(privatePath + "/jwks-status")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("community-service"))
                .andExpect(jsonPath("$.result").value("failed"))
                .andExpect(jsonPath("$.keys").value(1))
                .andExpect(jsonPath("$.kids[0]").value("kid-old"))
                .andExpect(jsonPath("$.updatedAt").value("2026-10-30T22:00:00Z"));
    }

    @Test
    @DisplayName("GET jwks-status reports never when refresh job has not run yet")
    void statusReportsNeverWhenJobHasNotRun() throws Exception {
        final JwksRefreshJob.Status initialStatus = new JwksRefreshJob.Status(
                "never", 0, List.of(), null
        );
        when(refreshJob.status()).thenReturn(initialStatus);

        mockMvc.perform(get(privatePath + "/jwks-status")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("community-service"))
                .andExpect(jsonPath("$.result").value("never"))
                .andExpect(jsonPath("$.keys").value(0))
                .andExpect(jsonPath("$.kids").isEmpty())
                .andExpect(jsonPath("$.updatedAt").doesNotExist());
    }
}
