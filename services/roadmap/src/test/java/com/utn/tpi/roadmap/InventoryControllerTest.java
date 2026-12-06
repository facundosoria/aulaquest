package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryItem;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-35.1: {@code GET /courses/{courseId}/inventory} solo para STUDENT
 * inscripto y siempre sobre el alumno del token (puerto simulado).
 */
@SpringBootTest
class InventoryControllerTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(inventory.fetchEquipSummary(any(), any())).thenAnswer(invocation -> summary(
                invocation.getArgument(0), invocation.getArgument(1)));
    }

    @Test
    void enrolledStudentSeesOwnInventory() throws Exception {
        enroll(student);

        mvc.perform(inventory(course).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.student_id").value(student.toString()))
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.items[0].item_effect").value("LIFE_PROTECTION"))
                .andExpect(jsonPath("$.data.items[0].status").value("EQUIPPED"));
    }

    @Test
    void timeBasedItemIsExposedWithNullChargesAndExpiry() throws Exception {
        enroll(student);

        mvc.perform(inventory(course).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].max_charges").value(2))
                // El front lee la clave con null: hasKey falla si el campo no se emite.
                .andExpect(jsonPath("$.data.items[0]", hasKey("expires_at")))
                .andExpect(jsonPath("$.data.items[0].expires_at").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0]", hasKey("duration_minutes")))
                .andExpect(jsonPath("$.data.items[0].duration_minutes").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].item_type").value("BOOST"))
                .andExpect(jsonPath("$.data.items[1]", hasKey("max_charges")))
                .andExpect(jsonPath("$.data.items[1].max_charges").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1]", hasKey("remaining_uses")))
                .andExpect(jsonPath("$.data.items[1].remaining_uses").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].expires_at").value("2026-11-07T15:00:00Z"))
                .andExpect(jsonPath("$.data.items[1].duration_minutes").value(60));
    }

    @Test
    void notEnrolledStudentIsForbidden() throws Exception {
        mvc.perform(inventory(course).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void professorIsForbidden() throws Exception {
        mvc.perform(inventory(course).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    private void enroll(UUID studentId) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(course);
        entity.setStudentId(studentId);
        entity.setActive(true);
        studentCourses.save(entity);
    }

    private static MockHttpServletRequestBuilder inventory(UUID courseId) {
        return get(API + "/courses/" + courseId + "/inventory");
    }

    private static EquipSummary summary(UUID courseId, UUID studentId) {
        InventoryItem shield = new InventoryItem(UUID.randomUUID(), "SHIELD-001", "SHIELD x2", "SHIELD",
                "LIFE_PROTECTION", "ALL", "EQUIPPED", 2, 2, null, null);
        InventoryItem timedBoost = new InventoryItem(UUID.randomUUID(), "BOOST-TTL-60", "Doble XP 1 h", "BOOST",
                "SCORE_MULTIPLIER", "ALL", "EQUIPPED", null, null, Instant.parse("2026-11-07T15:00:00Z"), 60);
        return new EquipSummary(courseId, studentId, 3, 1, new BigDecimal("850.00"), List.of(shield, timedBoost),
                Instant.now());
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
