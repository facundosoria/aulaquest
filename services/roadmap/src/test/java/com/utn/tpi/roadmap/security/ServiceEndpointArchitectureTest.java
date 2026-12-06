package com.utn.tpi.roadmap.security;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every mapping a service can reach through a scope declares {@code serviceScopes}, and the
 * service-readable cohort progress routes keep their dedicated scope.
 */
@SpringBootTest
class ServiceEndpointArchitectureTest {

    /** Scope that lets a service read aggregated cohort progress. */
    private static final String PROGRESS_SCOPE = RoadmapServiceScopes.PROGRESS_READ;

    @Autowired
    private ApplicationContext context;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    @Test
    void everyServiceReachableEndpointDeclaresItsServiceScopes() {
        ServiceEndpointArchitecture.assertServiceScopesDeclared(context, Map.of());
    }

    @Test
    void cohortProgressRoutesReadableByServicesDeclareTheirScope() {
        Map<String, String[]> declared = new java.util.TreeMap<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
            RequirePermission rule = AnnotatedElementUtils.findMergedAnnotation(
                    entry.getValue().getMethod(), RequirePermission.class);
            if (rule != null && "roadmap.cohort-progress.read".equals(rule.value())) {
                declared.put(entry.getKey().getPatternValues().toString(), rule.serviceScopes());
            }
        }

        assertThat(declared).containsOnlyKeys("[/api/roadmap/courses/{courseId}/progress]",
                "[/api/roadmap/roadmaps/{roadmapId}/progress]");
        declared.values().forEach(scopes -> assertThat(scopes).containsExactly(PROGRESS_SCOPE));
    }

    @Test
    void everyCustomServiceRouteDeclaresTheScopeEnforcedBySecurityConfig() {
        Map<String, String> expected = Map.of(
                "GET /api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility",
                RoadmapServiceScopes.GATE_READ,
                "GET /api/roadmap/courses/{courseId}/students/{studentId}/health",
                RoadmapServiceScopes.HEALTH_READ,
                "GET /api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window",
                RoadmapServiceScopes.RESTRICTIONS_READ,
                "GET /api/roadmap/courses/{courseId}/progress", RoadmapServiceScopes.PROGRESS_READ,
                "GET /api/roadmap/roadmaps/{roadmapId}/progress", RoadmapServiceScopes.PROGRESS_READ);
        Map<String, String> declared = new HashMap<>();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
            RequirePermission rule = AnnotatedElementUtils.findMergedAnnotation(
                    entry.getValue().getMethod(), RequirePermission.class);
            if (rule == null || rule.serviceScopes().length == 0) {
                continue;
            }
            Set<String> paths = entry.getKey().getPatternValues();
            Set<String> methods = entry.getKey().getMethodsCondition().getMethods().stream()
                    .map(Enum::name).collect(java.util.stream.Collectors.toSet());
            for (String path : paths) {
                for (String methodName : methods) {
                    declared.put(methodName + " " + path, String.join(",", rule.serviceScopes()));
                }
            }
        }

        assertThat(declared).containsAllEntriesOf(expected);
    }
}
