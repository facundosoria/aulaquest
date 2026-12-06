package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptAnnulmentRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDeliveryRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ManualGradeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeStatusChangeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.CopyToCohortRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The role by endpoint matrix in on mode, over real HTTP with the complete engine and Users replaced
 * by a fixed permission source. Each account reaches a route exactly when it holds the route's
 * permission, whatever its role header. A last advisor stands in for the use case, so the matrix
 * shows authorization only. Routes that bind a body get a valid one, since binding and validation
 * happen before any advice.
 */
@SpringBootTest(classes = {EngineTestConfiguration.class, PermissionMatrixHttpTest.Users.class},
        properties = {
            "authz.mode=on",
            "spring.datasource.url=jdbc:h2:mem:permission-matrix;DB_CLOSE_ON_EXIT=FALSE",
            "spring.kafka.listener.auto-startup=false",
            "app.outbox.publisher-enabled=false",
            "app.correction.expiration-enabled=false",
            "app.administration.events-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "springdoc.swagger-ui.enabled=false"
        })
@AutoConfigureMockMvc
@DirtiesContext
@SuppressWarnings("PMD.CommentSize")
class PermissionMatrixHttpTest {

    private static final List<String> ROLES = List.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR");
    private static final String ACCESS_DENIED = "https://tpi.utn.frc/errors/access-denied";
    private static final Pattern VARIABLE = Pattern.compile("\\{(\\w+)}");
    /** A valid body for each request type a person route binds. */
    private static final Map<Class<?>, String> BODIES = Map.ofEntries(
            Map.entry(ChallengeCreateRequest.class, "{\"title\":\"t\",\"type\":\"THEORETICAL\","
                    + "\"difficulty\":\"BASIC\",\"retries\":1,\"approval_threshold\":60}"),
            Map.entry(ChallengeUpdateRequest.class, "{\"title\":\"t\",\"difficulty\":\"BASIC\",\"retries\":1,"
                    + "\"approval_threshold\":60,\"base_version\":1}"),
            Map.entry(ChallengeStatusChangeRequest.class, "{\"status\":\"PUBLISHED\"}"),
            Map.entry(PublicationFreezeRequest.class, "{\"operation_id\":\"" + UUID.randomUUID() + "\"}"),
            Map.entry(CopyToCohortRequest.class, "{\"destination_course_cohort_id\":\""
                    + UUID.randomUUID() + "\"}"),
            Map.entry(AttemptStartRequest.class, "{\"course_id\":\"" + UUID.randomUUID() + "\",\"node_id\":\""
                    + UUID.randomUUID() + "\",\"attempt_type\":\"NORMAL\"}"),
            Map.entry(AttemptDeliveryRequest.class, "{\"resolution\":{}}"),
            Map.entry(ManualGradeRequest.class, "{\"score\":50.00}"),
            Map.entry(AttemptAnnulmentRequest.class, "{\"reason\":\"r\"}"),
            Map.entry(AttemptReversalRequest.class, "{\"reason\":\"r\"}"),
            Map.entry(AiEvaluationRequest.class, "{\"source_event_id\":\"00000000-0000-4000-8000-000000000001\","
                    + "\"source_event_type\":\"AI_EVALUATION_COMPLETED\","
                    + "\"course_cohort_id\":\"00000000-0000-4000-8000-000000000002\","
                    + "\"learner_id\":\"00000000-0000-4000-8000-000000000003\",\"score_uso_ia\":50}"));
    /** Effective permissions Users would answer, by account. */
    private static final Map<UUID, PermissionSnapshot> ACCOUNTS = new ConcurrentHashMap<>();
    /** Routes whose use case was reached by the current request. */
    private static final Set<String> REACHED = ConcurrentHashMap.newKeySet();

    @Autowired
    private MockMvc http;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;
    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    private List<Route> routes;

    @BeforeEach
    void collectRoutes() {
        routes = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            RequirePermission permission = handler.getMethodAnnotation(RequirePermission.class);
            if (permission != null && permission.legacyRoles().length > 0) {
                for (String pattern : info.getPatternValues()) {
                    routes.add(new Route(method(info), pattern, handler, permission.value()));
                }
            }
        });
    }

    @Test
    void everyPermissionIsExercisedOverHttp() {
        assertThat(routes.stream().map(Route::permission).collect(Collectors.toSet()))
                .isEqualTo(PermissionCatalogueTest.ROLES_OF.keySet());
    }

    @Test
    void eachRoleReachesExactlyTheRoutesItReachesToday() throws Exception {
        for (String role : ROLES) {
            Set<String> granted = PermissionCatalogueTest.permissionsOf(role);

            assertDecisions(account(granted), role, granted);
        }
    }

    @Test
    void aLoosePermissionOpensItsRoutesWhateverTheRole() throws Exception {
        for (String permission : PermissionCatalogueTest.ROLES_OF.keySet()) {
            Set<String> granted = Set.of(permission);

            assertDecisions(account(granted), "STUDENT", granted);
        }
    }

    @Test
    void aDeniedPermissionClosesOnlyItsRoutesForAnAdmin() throws Exception {
        for (String denied : PermissionCatalogueTest.permissionsOf("ADMIN")) {
            Set<String> granted = new HashSet<>(PermissionCatalogueTest.permissionsOf("ADMIN"));
            granted.remove(denied);

            assertDecisions(account(granted), "ADMIN", granted);
        }
    }

    @Test
    void anAccountWithoutPermissionsReachesNothing() throws Exception {
        for (String role : ROLES) {
            assertDecisions(account(Set.of()), role, Set.of());
        }
    }

    private void assertDecisions(UUID user, String role, Set<String> granted) throws Exception {
        List<String> wrong = new ArrayList<>();
        for (Route route : routes) {
            REACHED.clear();
            MockHttpServletResponse response = http.perform(route.request()
                    .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                    .header(IdentityHeaders.USER_ID, user.toString())
                    .header(IdentityHeaders.USER_ROLES, role)
                    .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)).andReturn().getResponse();
            boolean reached = REACHED.contains(route.handler().getMethod().toGenericString());
            boolean expected = granted.contains(route.permission());
            if (reached != expected || !expected && !deniedLikeTheEngine(response)) {
                wrong.add("%s %s as %s with %s: reached=%s status=%d".formatted(route.method(), route.pattern(),
                        role, granted, reached, response.getStatus()));
            }
        }
        assertThat(wrong).isEmpty();
    }

    private static boolean deniedLikeTheEngine(MockHttpServletResponse response) throws Exception {
        return response.getStatus() == 403
                && ACCESS_DENIED.equals(JsonPath.read(response.getContentAsString(), "$.type"));
    }

    private static UUID account(Set<String> permissions) {
        UUID user = UUID.randomUUID();
        ACCOUNTS.put(user, new PermissionSnapshot(user, TestOrganizations.TEST_ORGANIZATION, 1, Set.copyOf(permissions)));
        return user;
    }

    private static HttpMethod method(RequestMappingInfo info) {
        Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
        return methods.isEmpty() ? HttpMethod.GET : methods.iterator().next().asHttpMethod();
    }

    /** One person route and the permission that opens it. */
    private record Route(HttpMethod method, String pattern, HandlerMethod handler, String permission) {

        MockHttpServletRequestBuilder request() {
            Map<String, MethodParameter> variables = new HashMap<>();
            for (MethodParameter parameter : handler.getMethodParameters()) {
                parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
                PathVariable variable = parameter.getParameterAnnotation(PathVariable.class);
                if (variable != null) {
                    variables.put(variable.value().isEmpty() ? parameter.getParameterName() : variable.value(),
                            parameter);
                }
            }
            Matcher matcher = VARIABLE.matcher(pattern);
            StringBuilder path = new StringBuilder();
            while (matcher.find()) {
                MethodParameter parameter = variables.get(matcher.group(1));
                matcher.appendReplacement(path, sample(parameter == null ? UUID.class : parameter.getParameterType()));
            }
            matcher.appendTail(path);
            MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path.toString());
            for (MethodParameter parameter : handler.getMethodParameters()) {
                RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
                if (param != null && param.required() && ValueConstants.DEFAULT_NONE.equals(param.defaultValue())) {
                    request.param(param.value().isEmpty() ? parameter.getParameterName() : param.value(),
                            sample(parameter.getParameterType()));
                }
                RequestBody body = parameter.getParameterAnnotation(RequestBody.class);
                if (body != null && body.required()) {
                    String sample = BODIES.get(parameter.getParameterType());
                    assertThat(sample).as("sample body for %s", parameter.getParameterType()).isNotNull();
                    request.contentType(MediaType.APPLICATION_JSON).content(sample);
                }
                RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
                if (header != null && header.required() && ValueConstants.DEFAULT_NONE.equals(header.defaultValue())) {
                    request.header(header.value().isEmpty() ? header.name() : header.value(),
                            sample(parameter.getParameterType()));
                }
            }
            return request;
        }

        private static String sample(Class<?> type) {
            if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
                return "1";
            }
            if (type.isEnum()) {
                return type.getEnumConstants()[0].toString();
            }
            return UUID.randomUUID().toString();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Users {

        @Bean
        PermissionSource permissions() {
            return ACCOUNTS::get;
        }

        /** Innermost advice on every permission route: records the route and skips the use case. */
        @Bean
        DefaultPointcutAdvisor useCaseStandIn() {
            MethodInterceptor standIn = invocation -> {
                REACHED.add(invocation.getMethod().toGenericString());
                return null;
            };
            DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
                    AnnotationMatchingPointcut.forMethodAnnotation(RequirePermission.class), standIn);
            advisor.setOrder(Ordered.LOWEST_PRECEDENCE);
            return advisor;
        }
    }
}
