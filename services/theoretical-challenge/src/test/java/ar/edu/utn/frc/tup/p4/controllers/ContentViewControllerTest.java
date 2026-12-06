package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import ar.edu.utn.frc.tup.p4.services.impl.DraftService;
import tools.jackson.databind.json.JsonMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU15: prueba el servicio real con el filtro del gateway y stubs solo en los puertos.
 * La vista del alumno vive ahora en /attempts (HU65): la cubre AttemptFlowIntegrationTest.
 */
@SpringBootTest(properties = "app.paths.contents=/custom/contents")
class ContentViewControllerTest {

    private static final UUID CONTENT = UUID.fromString("c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d");
    private static final String PATH = "/custom/contents/" + CONTENT;
    @Autowired
    private WebApplicationContext context;
    @MockitoBean
    private ContentReadPort contents;
    @MockitoBean
    private DraftService drafts;
    @MockitoBean
    private ContentRepository contentRepository;
    private MockMvc mvc;

    @Autowired
    private MeterRegistry metrics;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final JsonMapper mapper = JsonMapper.builder().build();
        when(contents.read(CONTENT)).thenReturn(new ReadableContent(CONTENT, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", 100, QuizMode.STANDARD, List.of(
                new ReadableContent.Question(7L, "Pregunta", "TRUE_FALSE", BigDecimal.TEN,
                        mapper.readTree("{\"nested\":[{\"criterio\":true}]}"), mapper.valueToTree(true)))));
        when(contentRepository.findById(CONTENT)).thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, CONTENT, "b76ec63a-7200-57be-8d2b-3e8f7943ab96", Instant.now())));
    }

    @Test
    void studentCannotReadTeacherView() throws Exception {
        // HU112: the 403 now comes from the permission evaluation (legacy role in off mode), reason=permission.
        final double before = metrics.counter("teoricos.access.denied", "reason", "permission").count();
        mvc.perform(asUser("teacher-view", "STUDENT"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        assertThat(metrics.counter("teoricos.access.denied", "reason", "permission").count())
                .isEqualTo(before + 1);
        verifyNoInteractions(contents, drafts);
    }

    @Test
    void anotherTeacherIsDeniedAndCountedAsOwnership() throws Exception {
        when(contents.read(CONTENT)).thenReturn(new ReadableContent(CONTENT, "other", 100, QuizMode.STANDARD, List.of()));
        when(contentRepository.findById(CONTENT)).thenReturn(Optional.of(new ContentEntity(TestOrganizations.PRIMARY, CONTENT, "other", Instant.now())));
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        final double roles = metrics.counter("teoricos.access.denied", "reason", "role").count();
        mvc.perform(asUser("teacher-view", "PROFESSOR")).andExpect(status().isNotFound());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count())
                .isEqualTo(before + 1);
        assertThat(metrics.counter("teoricos.access.denied", "reason", "role").count())
                .isEqualTo(roles);
    }

    @Test
    void ownerTeacherReceivesCriterion() throws Exception {
        mvc.perform(asUser("teacher-view", "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].criterion").value(true))
                .andExpect(jsonPath("$.draft").doesNotExist());
        verifyNoInteractions(drafts);
    }

    @Test
    void missingIdentityReturns401() throws Exception {
        mvc.perform(get(PATH + "/teacher-view")).andExpect(status().isUnauthorized());
        verifyNoInteractions(contents, drafts);
    }

    private static MockHttpServletRequestBuilder asUser(final String view, final String role) {
        return get(PATH + "/" + view).header("X-Principal-Type", "user")
                .header("X-Organization-Id", TestOrganizations.PRIMARY_HEADER).header("X-User-Id", "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header("X-User-Roles", role);
    }
}
