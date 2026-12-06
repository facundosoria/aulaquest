package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Exercises the person barrier on every protected handler, not just annotation metadata. */
class PersonEndpointSecurityTest {
    @AfterEach void clearsIdentity() { SecurityContextHolder.clearContext(); }

    @ParameterizedTest
    @ValueSource(strings = {"service:MS", "service:PERSON,ROLE_PERSON", "assessment:PERSON,ROLE_PERSON"})
    void excludedPrincipalsCannotReachAnyPersonHandler(String identity) throws Exception {
        String[] parts = identity.split(":", 2);
        var request = new MockHttpServletRequest();
        request.setRequestURI("/api/practical-challenge/assessment/security-matrix");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, parts[0]);
        request.addHeader(IdentityHeaders.SERVICE_ID, "security-test-service");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, "attempt");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, parts[1]);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, parts[1]);
        new GatewayIdentityFilter("/api/practical-challenge").doFilter(request,
                new MockHttpServletResponse(), (incoming, outgoing) -> { });
        int protectedHandlers = 0;
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (var candidate : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            Class<?> type = Class.forName(candidate.getBeanClassName());
            List<Method> methods = Arrays.stream(type.getMethods())
                    .filter(method -> AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class) != null)
                    .filter(method -> method.isAnnotationPresent(RequirePerson.class)
                            || type.isAnnotationPresent(RequirePerson.class)).toList();
            if (methods.isEmpty()) { continue; }
            List<Object> dependencies = new ArrayList<>();
            Object target = instantiate(type, dependencies);
            var factory = new ProxyFactory(target);
            factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
            Object proxy = factory.getProxy();
            for (Method method : methods) {
                Object[] arguments = Arrays.stream(method.getParameterTypes()).map(PersonEndpointSecurityTest::defaultValue)
                        .toArray();
                assertThatThrownBy(() -> method.invoke(proxy, arguments)).as("%s.%s", type.getSimpleName(), method.getName())
                        .hasCauseInstanceOf(AccessDeniedException.class);
                protectedHandlers++;
            }
            verifyNoInteractions(dependencies.toArray());
        }
        assertThat(protectedHandlers).isPositive();
    }

    @Test
    void everyPersonPermissionHandlerHasAnIdentityBarrier() throws Exception {
        Set<String> serviceRoutes = Set.of("AttemptQueryController.findAll", "ChallengeProvisioningController.status",
                "AttemptQueryController.provisioningStatus", "TemplateAuthoringController.contentStatus",
                "TemplateSnapshotController.templateSnapshot");
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (var candidate : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            Class<?> type = Class.forName(candidate.getBeanClassName());
            for (Method method : type.getMethods()) {
                if (AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class) == null) { continue; }
                RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class);
                if (permission == null) {
                    permission = AnnotatedElementUtils.findMergedAnnotation(type, RequirePermission.class);
                }
                String route = type.getSimpleName() + "." + method.getName();
                if (permission == null || Arrays.asList(permission.legacyRoles()).contains("MS")
                        || permission.serviceScopes().length > 0
                        || serviceRoutes.contains(route) || route.equals("EvidenceErasureController.erase")
                        || route.equals("CompositionMigrationController.migrate")) { continue; }
                assertThat(method.isAnnotationPresent(RequirePerson.class) || type.isAnnotationPresent(RequirePerson.class))
                        .as("person identity barrier of %s", route).isTrue();
            }
        }
    }

    private static Object instantiate(Class<?> type, List<Object> dependencies) throws Exception {
        Constructor<?> constructor = type.getDeclaredConstructors()[0];
        Object[] arguments = new Object[constructor.getParameterCount()];
        Class<?>[] parameters = constructor.getParameterTypes();
        for (int index = 0; index < parameters.length; index++) {
            if (parameters[index].isPrimitive() || parameters[index] == String.class) {
                arguments[index] = defaultValue(parameters[index]);
            } else {
                arguments[index] = mock(parameters[index]);
                dependencies.add(arguments[index]);
            }
        }
        return constructor.newInstance(arguments);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == String.class) { return "/api/practical-challenge"; }
        if (type == boolean.class) { return false; }
        if (type == int.class) { return 0; }
        if (type == long.class) { return 0L; }
        if (type == double.class) { return 0.0; }
        return null;
    }
}
