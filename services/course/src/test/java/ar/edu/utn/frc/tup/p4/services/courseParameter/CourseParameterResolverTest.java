package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortParameterOverride;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortParameterOverrideRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Verifies organization-effective parameter resolution without an HTTP dependency. */
class CourseParameterResolverTest {

    private static final UUID COHORT_ID = UUID.fromString("75bef306-61f2-494a-b7d1-7fbc96c870c1");
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String KEY = "t02.restrictions.max_conditions_per_content";

    private CourseCohortParameterOverrideRepository overrideRepository;
    private BackofficeParameterCache defaults;
    private CourseParameterResolver resolver;

    @BeforeEach
    void setUp() {
        RequestContextHolder.resetRequestAttributes();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/course/course-cohorts");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchCourseDefaults(ORGANIZATION_ID)).thenReturn(List.of(parameter(KEY, 10)));
        defaults = new BackofficeParameterCache(client);
        overrideRepository = mock(CourseCohortParameterOverrideRepository.class);
        resolver = new CourseParameterResolver(defaults, overrideRepository, mock(CourseCohortRepository.class));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void returnsTheOrganizationDefaultWhenTheCohortHasNoOverride() {
        when(overrideRepository.findByCourseCohortIdAndParamKey(COHORT_ID, KEY)).thenReturn(Optional.empty());

        ResolvedCourseParameter resolved = resolver.resolve(COHORT_ID, KEY).orElseThrow();

        assertEquals(10, resolved.value());
        assertFalse(resolved.overridden());
        assertEquals(1, resolved.globalVersion());
    }

    @Test
    void returnsTheCohortOverrideWhenItExists() {
        CourseCohortParameterOverride override = new CourseCohortParameterOverride();
        override.setCourseCohortId(COHORT_ID);
        override.setParamKey(KEY);
        override.setValue(CourseParameterJson.write(6));
        override.setBasedOnGlobalVersion(1);
        when(overrideRepository.findByCourseCohortIdAndParamKey(COHORT_ID, KEY))
                .thenReturn(Optional.of(override));

        ResolvedCourseParameter resolved = resolver.resolve(COHORT_ID, KEY).orElseThrow();

        assertEquals(6, resolved.value());
        assertTrue(resolved.overridden());
        assertEquals(1, resolved.basedOnGlobalVersion());
    }

    @Test
    void integerHelperRejectsAnInvalidOverrideInsteadOfUsingAFallback() {
        CourseCohortParameterOverride override = new CourseCohortParameterOverride();
        override.setCourseCohortId(COHORT_ID);
        override.setParamKey(KEY);
        override.setValue(CourseParameterJson.write(50));
        when(overrideRepository.findByCourseCohortIdAndParamKey(COHORT_ID, KEY))
                .thenReturn(Optional.of(override));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.getInteger(COHORT_ID, KEY, 1, 20));

        assertEquals(503, exception.getStatusCode().value());
    }

    @Test
    void resolveAllExcludesAnOverrideWhoseDefaultNoLongerExists() {
        CourseCohortParameterOverride orphan = new CourseCohortParameterOverride();
        orphan.setParamKey("t02.removed.rule");
        orphan.setValue(CourseParameterJson.write(1));
        when(overrideRepository.findAllByCourseCohortId(COHORT_ID)).thenReturn(List.of(orphan));

        assertEquals(List.of(KEY), resolver.resolveAll(COHORT_ID).keySet().stream().toList());
    }

    private BackofficeParameterResponse parameter(String key, int value) {
        BackofficeParameterResponse parameter = new BackofficeParameterResponse();
        parameter.setKey(key);
        parameter.setParameterType("COURSE");
        parameter.setValueType("INTEGER");
        parameter.setValue(value);
        parameter.setVersion(1);
        return parameter;
    }
}
