package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end proof that a Cursos outage surfaces as {@code 503} on a purchase (US-5202 T01, slice S4): the real
 * application, the Gateway URL pointed at a fake Cursos that answers
 * {@code 5xx}, and the token provider replaced by a stub. The enrollment check runs before any offer lookup, so no
 * offer needs to exist and no order may be created.
 */
@SpringBootTest
@DisplayName("US-5202 T01: a Cursos outage surfaces as 503 on a purchase and creates no order")
class PurchaseCoursesUnavailableAcceptanceTest {

    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";
    private static final String COURSE_ID = "COURSE_5202_UNAVAILABLE";
    private static final String STUDENT_ID = TestUsers.id("usr-student-5202");
    private static final String UNAVAILABLE_TYPE = "https://tpi.utn.frc/errors/course-service-unavailable";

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
    static void useFakeCursos(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", CURSOS::baseUrl);
        // A cold JVM must not close the retry gate before the second attempt (US-8067 T01).
        registry.add("market.course.retry-deadline-ms", () -> "10000");
    }

    @BeforeEach
    void setUp() {
        when(tokenProvider.token(anyString(), anyCollection(), any(), any())).thenReturn("stub-token");
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "Cursos answers {0}")
    @ValueSource(ints = {500, 503})
    @DisplayName("Given Cursos down, when a student buys, then 503 course-service-unavailable and no order is created")
    void purchase_cursosFails_returns503AndCreatesNoOrder(int cursosStatus) throws Exception {
        CURSOS.respond(cursosStatus, "application/json", "{\"detail\":\"upstream failure\"}");
        long ordersBefore = orderRepository.count();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":1,\"idempotency_key\":\"5202-" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(UNAVAILABLE_TYPE))
                .andExpect(jsonPath("$.detail").value(CourseServiceUnavailableException.DEFAULT_MESSAGE));

        assertThat(CURSOS.requestCount()).as("requests that reached the fake Cursos (one retry)").isEqualTo(2);
        assertThat(orderRepository.count()).as("orders").isEqualTo(ordersBefore);
    }
}
