package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.common.time.StudentZone;
import java.time.LocalDate;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-06, T-06.5: los cuatro escenarios BDD de marcar un contenido como leído.
 * <ul>
 *   <li>Escenario 1 (CA1): alta válida desde una sección desbloqueada.</li>
 *   <li>Escenario 2 (CA2): idempotencia real con dos POST concurrentes, nunca solo secuenciales.</li>
 *   <li>Escenario 3 (CA3): se rechaza si falta un prerrequisito, y se acepta al cumplirlo.</li>
 *   <li>Escenario 4: baja posterior de la sección conserva el historial de lectura ya
 *       registrado; volver a marcar el nodo dado de baja ya no encuentra nada.</li>
 * </ul>
 */
@SpringBootTest
class ContentReadingTest {

    private static final String API = "/api/roadmap";

    private static final String PAST = "2000-01-01T00:00:00Z";

    private static final String PAST_END = "2000-01-02T00:00:00Z";

    private static final String FUTURE = "2999-01-01T00:00:00Z";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private ContentReadingRepository contentReadings;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private BadgeAwardRepository badgeAwards;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private DailyActivityRepository dailyActivities;

    @Autowired
    private NodeRepository nodes;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void ca1MarksContentFromAnUnlockedSection() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        enroll(student);

        markAsRead(node).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(node))
                .andExpect(jsonPath("$.data.student_id").value(student.toString()))
                .andExpect(jsonPath("$.data.read_at").exists());

        assertTrue(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void ca2MarkingConcurrentlyTwiceDoesNotDuplicateNorChangeTheResult() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        enroll(student);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier start = new CyclicBarrier(2);
            Callable<String> markAtTheSameTime = () -> {
                start.await();
                return markAsRead(node).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
            };
            Future<String> first = pool.submit(markAtTheSameTime);
            Future<String> second = pool.submit(markAtTheSameTime);

            String firstReadAt = JsonPath.read(first.get(), "$.data.read_at");
            String secondReadAt = JsonPath.read(second.get(), "$.data.read_at");

            assertEquals(firstReadAt, secondReadAt);
            assertEquals(1, contentReadings.countByStudentIdAndNodeId(student, UUID.fromString(node)));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void firstReadingAwardsAnExistingNodeBadgeAndEmitsBothEventsOnce() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        UUID nodeId = UUID.fromString(node);
        UUID badgeId = badgeFor(nodeId);
        enroll(student);

        markAsRead(node).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.awarded_badge_ids[0]").value(badgeId.toString()));
        markAsRead(node).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.awarded_badge_ids").isEmpty());

        assertEquals(1, badgeAwards.findByCourseCohortIdAndStudentId(course, student).stream()
                .filter(award -> award.getBadgeId().equals(badgeId)).count());
        assertEquals(1, outboxEvents.findAll().stream()
                .filter(event -> event.getAggregateId().equals(nodeId))
                .filter(event -> OutboxService.NODE_COMPLETED.equals(event.getEventType())).count());
        assertEquals(1, outboxEvents.findAll().stream()
                .filter(event -> event.getAggregateId().equals(badgeId))
                .filter(event -> OutboxService.BADGE_AWARDED.equals(event.getEventType())).count());
    }

    @Test
    void badgeCreatedAfterTheFirstReadingIsNotAwardedRetroactively() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        UUID nodeId = UUID.fromString(node);
        enroll(student);

        markAsRead(node).andExpect(status().isOk());
        UUID badgeId = badgeFor(nodeId);
        markAsRead(node).andExpect(status().isOk());

        assertFalse(badgeAwards.findByCourseCohortIdAndStudentId(course, student).stream()
                .anyMatch(award -> award.getBadgeId().equals(badgeId)));
    }

    @Test
    void anEarnedBadgeKeepsTheNodeNameWhenTheNodeIsDeleted() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        badgeFor(UUID.fromString(node));
        enroll(student);
        markAsRead(node).andExpect(status().isOk());

        mvc.perform(delete(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());

        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/badges")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earned[0].node_name").value("Reading 1"))
                .andExpect(jsonPath("$.data.earned[0].unit_name").value("Intro"));
    }

    @Test
    void deletingTheNodeRetiresItsBadgeButKeepsWhatWasEarned() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        UUID badgeId = badgeFor(UUID.fromString(node));
        enroll(student);
        markAsRead(node).andExpect(status().isOk());

        mvc.perform(delete(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());

        assertTrue(badges.findById(badgeId).isEmpty());
        assertTrue(badgeAwards.findByCourseCohortIdAndStudentId(course, student).stream()
                .anyMatch(award -> award.getBadgeId().equals(badgeId)));
    }

    /** HU-73: releer un contenido obligatorio otro día también cuenta como actividad. */
    @Test
    void rereadingAMandatoryContentAnotherDayStillCountsAsActivity() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes",
                contentNode().replace("\"sort_order\":1", "\"sort_order\":1,\"mandatory\":true"));
        enroll(student);
        LocalDate today = LocalDate.now(StudentZone.ID);

        markAsRead(node).andExpect(status().isOk());
        assertTrue(dailyActivities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course, today));
        dailyActivities.deleteAll();
        assertFalse(dailyActivities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course, today));

        markAsRead(node).andExpect(status().isOk());

        assertTrue(dailyActivities.existsByStudentIdAndCourseCohortIdAndActivityDay(student, course, today));
    }

    @Test
    void deletingTheUnitRetiresTheBadgesOfItsNodes() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        UUID badgeId = badgeFor(UUID.fromString(node));

        mvc.perform(delete(API + "/sections/" + section).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());

        assertTrue(badges.findById(badgeId).isEmpty());
    }

    @Test
    void ca3RejectsWhenAPrerequisiteIsPending() throws Exception {
        String section = createSection("Intro", 1);
        String challenge = create(API + "/sections/" + section + "/nodes", challengeNode());
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        addPrerequisite(node, challenge);
        enroll(student);

        markAsRead(node).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("prerrequisitos")));

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());

        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student)
                .nodeId(UUID.fromString(challenge))
                .build());
        markAsRead(node).andExpect(status().isOk());
    }

    @Test
    void ca4KeepsTheReadingHistoryAfterTheSectionIsLaterDeactivated() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        enroll(student);
        markAsRead(node).andExpect(status().isOk());

        mvc.perform(delete(API + "/sections/" + section).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());

        assertTrue(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
        markAsRead(node).andExpect(status().isNotFound());
    }

    @Test
    void contentBeforeTheSectionWindowIsForbidden() throws Exception {
        String section = createSectionWithWindow("Intro", 1, FUTURE, null);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        enroll(student);

        markAsRead(node).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("disponible")));

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void contentAfterTheSectionWindowIsForbidden() throws Exception {
        String section = createSectionWithWindow("Intro", 1, PAST, PAST_END);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        enroll(student);

        markAsRead(node).andExpect(status().isForbidden());

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void contentBeforeTheNodeWindowIsForbidden() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode(FUTURE, null));
        enroll(student);

        markAsRead(node).andExpect(status().isForbidden());

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void contentAfterTheNodeWindowIsForbidden() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode(PAST, PAST_END));
        enroll(student);

        markAsRead(node).andExpect(status().isForbidden());

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void contentInsideTheWindowAndVisibleIsRecorded() throws Exception {
        String section = createSectionWithWindow("Intro", 1, PAST, FUTURE);
        String node = create(API + "/sections/" + section + "/nodes", contentNode(PAST, FUTURE));
        enroll(student);

        markAsRead(node).andExpect(status().isOk());

        assertTrue(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @Test
    void contentInAHiddenParentSectionIsNotFound() throws Exception {
        String parent = createSection("Unidad oculta", 1);
        String child = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Zona\",\"sort_order\":1,\"parent_section_id\":\"" + parent + "\"}");
        String node = create(API + "/sections/" + child + "/nodes", contentNode());
        enroll(student);
        SectionEntity hidden = sections.findById(UUID.fromString(parent)).orElseThrow();
        hidden.setVisible(false);
        sections.save(hidden);

        markAsRead(node).andExpect(status().isNotFound());

        assertFalse(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(node)).isPresent());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unavailableContentCannotCreateReadingRewardsOrActivity(boolean mandatory) throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes",
                contentNode().replace("\"sort_order\":1", "\"sort_order\":1,\"mandatory\":" + mandatory));
        UUID nodeId = UUID.fromString(node);
        UUID badgeId = badgeFor(nodeId);
        enroll(student);
        setAvailable(nodeId, false);

        markAsRead(node).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_UNAVAILABLE"));

        assertEquals(0, contentReadings.countByStudentIdAndNodeId(student, nodeId));
        assertTrue(badgeAwards.findByCourseCohortIdAndStudentId(course, student).isEmpty());
        assertTrue(dailyActivities.findByStudentIdAndCourseCohortId(student, course).isEmpty());
        assertFalse(outboxEvents.findAll().stream()
                .anyMatch(event -> nodeId.equals(event.getAggregateId()) || badgeId.equals(event.getAggregateId())));
    }

    @Test
    void disablingReadContentPreservesHistoryAndDoesNotRegisterAnotherActivity() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes",
                contentNode().replace("\"sort_order\":1", "\"sort_order\":1,\"mandatory\":true"));
        UUID nodeId = UUID.fromString(node);
        UUID badgeId = badgeFor(nodeId);
        enroll(student);
        markAsRead(node).andExpect(status().isOk());
        var readAt = contentReadings.findByStudentIdAndNodeId(student, nodeId).orElseThrow().getReadAt();
        // Simula otro día sin borrar la lectura ni los premios existentes.
        dailyActivities.deleteAll(dailyActivities.findByStudentIdAndCourseCohortId(student, course));
        setAvailable(nodeId, false);

        markAsRead(node).andExpect(status().isForbidden());

        assertEquals(readAt, contentReadings.findByStudentIdAndNodeId(student, nodeId)
                .orElseThrow().getReadAt());
        assertTrue(dailyActivities.findByStudentIdAndCourseCohortId(student, course).isEmpty());
        assertEquals(1, badgeAwards.findByCourseCohortIdAndStudentId(course, student).stream()
                .filter(award -> badgeId.equals(award.getBadgeId())).count());
        assertEquals(1, outboxEvents.findAll().stream()
                .filter(event -> nodeId.equals(event.getAggregateId()))
                .filter(event -> OutboxService.NODE_COMPLETED.equals(event.getEventType())).count());
    }

    @Test
    void reenabledContentCanBeReadAndRemainsIdempotent() throws Exception {
        String section = createSection("Intro", 1);
        String node = create(API + "/sections/" + section + "/nodes", contentNode());
        UUID nodeId = UUID.fromString(node);
        enroll(student);
        setAvailable(nodeId, false);
        markAsRead(node).andExpect(status().isForbidden());

        setAvailable(nodeId, true);

        String readAt = JsonPath.read(markAsRead(node).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.data.read_at");
        markAsRead(node).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read_at").value(readAt));
        assertEquals(1, contentReadings.countByStudentIdAndNodeId(student, nodeId));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void onlyMandatoryReadingAwardsMaxStreakWithoutAChallengeResult(boolean mandatory) throws Exception {
        String section = createSection("Streak reading", 1);
        String content = create(API + "/sections/" + section + "/nodes",
                contentNode().replace("\"sort_order\":1", "\"sort_order\":1,\"mandatory\":" + mandatory));
        enroll(student);
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.SYSTEM);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Reading streak " + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.MAX_STREAK);
        badge.setCriterionValue(1);
        badge.setIconCode("generic_star");
        UUID badgeId = badges.saveAndFlush(badge).getId();

        try {
            markAsRead(content).andExpect(status().isOk());
            markAsRead(content).andExpect(status().isOk());

            assertEquals(mandatory ? 1 : 0, badgeAwards.findByCourseCohortIdAndStudentId(course, student).stream()
                    .filter(award -> badgeId.equals(award.getBadgeId())).count());
            assertEquals(mandatory ? 1 : 0, outboxEvents.findAll().stream()
                    .filter(event -> badgeId.equals(event.getAggregateId()))
                    .filter(event -> OutboxService.BADGE_AWARDED.equals(event.getEventType())).count());
        } finally {
            // Las insignias del sistema son globales: no dejar este umbral de prueba activo.
            badge.softDelete();
            badges.saveAndFlush(badge);
        }
    }

    private void setAvailable(UUID nodeId, boolean available) {
        var node = nodes.findById(nodeId).orElseThrow();
        node.setAvailable(available);
        nodes.saveAndFlush(node);
    }

    private String createSection(String name, int sortOrder) throws Exception {
        return createSectionWithWindow(name, sortOrder, null, null);
    }

    private String createSectionWithWindow(String name, int sortOrder, String from, String until) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + window(from, until) + "}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private ResultActions markAsRead(String nodeId) throws Exception {
        return mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, student)));
    }

    private void enroll(UUID studentId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    private UUID badgeFor(UUID nodeId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setCourseCohortId(course);
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setType(BadgeType.PER_NODE);
        badge.setName("Contenido-" + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.SPECIFIC_MANDATORY_NODE);
        badge.setNodeId(nodeId);
        badge.setIconCode("generic_star");
        return badges.saveAndFlush(badge).getId();
    }

    private static String contentNode() {
        return contentNode(null, null);
    }

    private static String contentNode(String from, String until) {
        return "{\"type\":\"CONTENT\",\"name\":\"Reading 1\",\"sort_order\":1,\"lives_policy\":\"STANDARD\","
                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\""
                + window(from, until) + "}";
    }

    private static String window(String from, String until) {
        StringBuilder json = new StringBuilder();
        if (from != null) {
            json.append(",\"available_from\":\"").append(from).append('"');
        }
        if (until != null) {
            json.append(",\"available_until\":\"").append(until).append('"');
        }
        return json.toString();
    }

    private static String challengeNode() {
        return "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":2,\"challenge_id\":\""
                + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\"}";
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(UUID.fromString(nodeId));
        edge.setPrerequisiteNodeId(UUID.fromString(prerequisiteNodeId));
        prerequisites.save(edge);
    }

    /** Headers injected by the Gateway. */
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
