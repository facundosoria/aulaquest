package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end proof that an open Cursos circuit breaker surfaces as {@code 503} on a purchase, with no request to
 * Cursos (US-8067 T02, slice S3). It runs the real Spring bean, built by the production 3-argument
 * {@code @Autowired} constructor of {@code GatewayCourseCohortClient}. Other tests call that constructor, but none
 * opens the breaker it builds: this is the only one that does, so it pins that the real bean wires an enabled,
 * property-driven breaker around the lookup. The clock and logger arguments are not observable at this level.
 *
 * <p>The context has its own {@code @DynamicPropertySource} (window 2, minimum 2, half-open 2), so it is not shared
 * with any other class and the breaker state cannot leak into the cached contexts of the default 20-call window.</p>
 *
 * <p>The "no order" assertion is a guard, not proof: the enrollment check runs before the offer lookup, so no order
 * could be created anyway. The status and request-count assertions carry the proof.</p>
 */
@SpringBootTest
@DisplayName("US-8067 T02: an open Cursos breaker answers 503 on a purchase, without calling Cursos")
class CourseBreakerAcceptanceTest {

    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";
    private static final String COURSE_ID = "COURSE_8067_BREAKER";
    private static final String STUDENT_ID = TestUsers.id("usr-student-8067");
    private static final String UNAVAILABLE_TYPE = "https://tpi.utn.frc/errors/course-service-unavailable";
    private static final int ATTEMPTS_PER_FAILING_PURCHASE = 2;

    @RegisterExtension
    static final FakeCursosServer CURSOS = new FakeCursosServer();

    @MockitoBean
    private ServiceTokenProvider tokenProvider;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    @DynamicPropertySource
    static void useFakeCursosWithASmallBreaker(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", CURSOS::baseUrl);
        // A cold JVM must not close the retry gate before the second attempt (US-8067 T01).
        registry.add("market.course.retry-deadline-ms", () -> "10000");
        registry.add("market.course.breaker-window-size", () -> "2");
        registry.add("market.course.breaker-minimum-calls", () -> "2");
        registry.add("market.course.breaker-half-open-calls", () -> "2");
        // Open for ten minutes: the breaker must stay open across the three purchases even after a long GC pause or
        // a slow CI runner, and the test must not depend on the default open duration.
        registry.add("market.course.breaker-open-duration-ms", () -> "600000");
    }

    @BeforeEach
    void setUp() {
        when(tokenProvider.token(anyString(), anyCollection(), any(), any())).thenReturn("stub-token");
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Given two failing purchases, when a third arrives, then the same 503 comes back with no request and no order")
    void purchase_breakerOpen_returnsTheSame503WithoutCallingCursos() throws Exception {
        CURSOS.respond(500, "application/json", "{\"detail\":\"upstream failure\"}");
        long ordersBefore = orderRepository.count();

        String firstBody = unavailablePurchase();
        assertThat(CURSOS.requestCount()).as("requests after the first purchase (closed: one retry)")
                .isEqualTo(ATTEMPTS_PER_FAILING_PURCHASE);
        unavailablePurchase();
        assertThat(CURSOS.requestCount()).as("requests after the second purchase (closed: one retry)")
                .isEqualTo(2 * ATTEMPTS_PER_FAILING_PURCHASE);

        String rejectedBody = unavailablePurchase();

        assertThat(CURSOS.requestCount()).as("requests after the third purchase (breaker open: none)")
                .isEqualTo(2 * ATTEMPTS_PER_FAILING_PURCHASE);
        assertThat(withoutVolatileFields(rejectedBody)).as("the rejected purchase answers the same problem as a failing one")
                .isEqualTo(withoutVolatileFields(firstBody));
        assertThat(orderRepository.count()).as("orders").isEqualTo(ordersBefore);
    }

    private String unavailablePurchase() throws Exception {
        return mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":1,\"idempotency_key\":\"8067-" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value(UNAVAILABLE_TYPE))
                .andExpect(jsonPath("$.detail").value(CourseServiceUnavailableException.DEFAULT_MESSAGE))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Parses a problem body and drops the two fields that differ between requests: the instant and the request id. */
    private static ObjectNode withoutVolatileFields(String body) throws Exception {
        ObjectNode problem = (ObjectNode) new ObjectMapper().readTree(body);
        problem.remove("timestamp");
        problem.remove("request_id");
        return problem;
    }
}
