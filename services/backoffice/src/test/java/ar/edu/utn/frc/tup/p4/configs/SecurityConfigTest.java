package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for SecurityConfig with the Gateway header filter (US-03 T1),
 * including the catch around the chain build.
 */
class SecurityConfigTest {

    /** Anonymous prefix of the API Gateway contract v3. */
    private static final String PUBLIC_PATH = "/api/backoffice/public";

    private SecurityConfig securityConfig;
    private HttpSecurity http;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        securityConfig = new SecurityConfig(new GatewayTrustProperties());
        http = mock(HttpSecurity.class);
        objectMapper = new ObjectMapper();
        when(http.csrf(any())).thenReturn(http);
        when(http.sessionManagement(any())).thenReturn(http);
        when(http.authorizeHttpRequests(any())).thenReturn(http);
        when(http.exceptionHandling(any())).thenReturn(http);
        when(http.addFilterBefore(any(GatewayAuthenticationFilter.class),
                eq(UsernamePasswordAuthenticationFilter.class))).thenReturn(http);
    }

    @Test
    @DisplayName("A successful build returns the constructed filter chain")
    void securityFilterChain_buildExitoso_devuelveLaCadenaConstruida() {
        DefaultSecurityFilterChain expectedChain = mock(DefaultSecurityFilterChain.class);
        when(http.build()).thenReturn(expectedChain);

        SecurityFilterChain result = securityConfig.securityFilterChain(http, objectMapper, PUBLIC_PATH);

        assertSame(expectedChain, result);
    }

    @Test
    @DisplayName("A failed build wraps the cause in an IllegalStateException")
    void securityFilterChain_buildFalla_lanzaIllegalStateExceptionConLaCausaOriginal() {
        // HttpSecurity#build() no longer declares "throws Exception" in Spring
        // Security 7 (Boot 4), but the method's catch(Exception) is still
        // reachable for unchecked failures while building the chain.
        RuntimeException buildFailure = new IllegalArgumentException("simulated configuration failure");
        when(http.build()).thenThrow(buildFailure);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> securityConfig.securityFilterChain(http, objectMapper, PUBLIC_PATH));

        assertEquals("Could not build the security filter chain", thrown.getMessage());
        assertSame(buildFailure, thrown.getCause());
    }
}
