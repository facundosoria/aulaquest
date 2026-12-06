package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** Exercises real method security: the denial must reach the advice as a 403 problem. */
@SpringJUnitWebConfig(classes = {GlobalExceptionHandlerMethodSecurityTest.SecurityTestConfig.class,
        GlobalExceptionHandler.class, GlobalExceptionHandlerMethodSecurityTest.AdminController.class})
class GlobalExceptionHandlerMethodSecurityTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void preAuthorizeDenialIs403Problem() throws Exception {
        mvc.perform(get("/test/admin").with(user("u").roles("STUDENT"))
                        .header(IdentityHeaders.REQUEST_ID, "req-sec"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type", endsWith("/access-denied")))
                .andExpect(jsonPath("$.instance").value("/test/admin"))
                .andExpect(jsonPath("$.requestId").value("req-sec"));
    }

    @Test
    void preAuthorizeAllowsTheRequiredRole() throws Exception {
        mvc.perform(get("/test/admin").with(user("a").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    /** Enables MVC, web security and method security. */
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class SecurityTestConfig {
    }

    /** Controller protected by method security. */
    @RestController
    static class AdminController {

        @GetMapping("/test/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "ok";
        }
    }
}
