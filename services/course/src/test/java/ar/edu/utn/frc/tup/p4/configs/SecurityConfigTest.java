package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.controllers.ErrorTypes;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

import java.lang.reflect.Method;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class SecurityConfigTest {

    @Test
    void writeProblemGeneratesCorrectJsonWithAndWithoutRequestId() throws Exception {
        SecurityConfig config = new SecurityConfig();
        ObjectMapper mapper = new ObjectMapper();

        Method writeProblemMethod = SecurityConfig.class.getDeclaredMethod(
                "writeProblem", HttpServletResponse.class, ObjectMapper.class,
                HttpServletRequest.class, HttpStatus.class, URI.class, String.class, String.class);
        writeProblemMethod.setAccessible(true);

        MockHttpServletRequest requestWithId = new MockHttpServletRequest("GET", "/api/protected");
        requestWithId.addHeader(IdentityHeaders.REQUEST_ID, "req-12345");
        MockHttpServletResponse responseWithId = new MockHttpServletResponse();

        writeProblemMethod.invoke(config, responseWithId, mapper, requestWithId,
                HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                CourseErrorCodeDto.FORBIDDEN.getValue(), "Access is denied");

        assertEquals(403, responseWithId.getStatus());
        assertTrue(responseWithId.getContentAsString().contains("req-12345"));
        assertTrue(responseWithId.getContentAsString().contains(CourseErrorCodeDto.FORBIDDEN.getValue()));

        MockHttpServletRequest requestNoId = new MockHttpServletRequest("GET", "/api/unauth");
        MockHttpServletResponse responseNoId = new MockHttpServletResponse();

        writeProblemMethod.invoke(config, responseNoId, mapper, requestNoId,
                HttpStatus.UNAUTHORIZED, ErrorTypes.NOT_AUTHENTICATED,
                CourseErrorCodeDto.UNAUTHENTICATED.getValue(), "Authentication is required");

        assertEquals(401, responseNoId.getStatus());
        assertFalse(responseNoId.getContentAsString().contains("request_id"));
    }

    @Test
    void securityFilterChainThrowsIllegalStateExceptionOnFailure() {
        SecurityConfig config = new SecurityConfig();
        ObjectMapper mapper = new ObjectMapper();

        HttpSecurity mockHttp = mock(HttpSecurity.class, invocation -> {
            throw new RuntimeException("Security configuration failure");
        });

        assertThrows(IllegalStateException.class, () ->
                config.securityFilterChain(mockHttp, mapper, "/api/course/public", null,
                        new MockEnvironment()));
    }
}
