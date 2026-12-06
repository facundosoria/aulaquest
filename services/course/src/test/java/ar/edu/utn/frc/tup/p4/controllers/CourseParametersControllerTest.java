package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies organization-scoped service parameter responses. */
class CourseParametersControllerTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void readsOnlyTheEffectiveValuesForTheGatewayOrganization() {
        BackofficeParameterCache cache = mock(BackofficeParameterCache.class);
        BackofficeParameterResponse parameter = new BackofficeParameterResponse();
        parameter.setKey("PAR-12");
        parameter.setParameterType("COURSE");
        parameter.setValue(3);
        parameter.setVersion(1);
        when(cache.find(ORGANIZATION_A, "PAR-12", null)).thenReturn(List.of(parameter));
        CourseParametersController controller = new CourseParametersController(cache);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/course/parameters");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_A.toString());
        request.addParameter("organization_id", ORGANIZATION_A.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        var response = controller.getCourseParameters("PAR-12", null);

        assertEquals(1, response.getBody().size());
        assertEquals("PAR-12", response.getBody().getFirst().getKey());
        verify(cache).find(ORGANIZATION_A, "PAR-12", null);
    }
}
