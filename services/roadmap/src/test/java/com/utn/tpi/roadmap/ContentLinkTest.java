package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.SectionSource;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-04, T-04.1 y T-04.2: {@code PATCH /nodes/{id}/content} vincula un nodo de contenido
 * a un material de Courses. El material se busca en el lote de la sección de Courses a la
 * que está anclada la unidad del nodo: tiene que estar ahí y publicado; solo nodos
 * CONTENIDO. Ningún rechazo deja el vínculo guardado.
 */
@SpringBootTest
class ContentLinkTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private ContentReadingRepository contentReadings;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private CoursesMaterialClient materials;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID material = UUID.randomUUID();

    /** Sección de Courses a la que queda anclada la unidad (HU-36). */
    private final UUID courseSection = UUID.randomUUID();

    /** false deja la unidad sin anclar, como antes de sincronizar con Courses. */
    private boolean synced = true;

    private boolean ownRoadmap;

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void linksAPublishedMaterialOfTheUnitSectionAndTheGraphShowsIt() throws Exception {
        String content = newContentNode();
        sectionHas(MaterialPublicationStatus.PUBLISHED);

        link(content, material).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(content))
                .andExpect(jsonPath("$.data.content_id").value(material.toString()));

        assertEquals(material, linkedTo(content));
        verify(materials).materialOf(course, List.of(courseSection));
        mvc.perform(get(API + "/courses/" + course).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + content + "')].content_id")
                        .value(material.toString()));
    }

    @Test
    void rejectsADraftMaterial() throws Exception {
        String content = newContentNode();
        sectionHas(MaterialPublicationStatus.DRAFT);

        link(content, material)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no está publicado")));

        assertNull(linkedTo(content));
    }

    @Test
    void rejectsAMaterialThatIsNoLongerAvailable() throws Exception {
        String content = newContentNode();
        sectionHas(MaterialPublicationStatus.NOT_AVAILABLE);

        link(content, material)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no está publicado")));

        assertNull(linkedTo(content));
    }

    @Test
    void rejectsAMaterialThatIsNotInTheSectionOfTheUnit() throws Exception {
        String content = newContentNode();
        UUID fromAnotherSection = UUID.randomUUID();
        sectionHas(MaterialPublicationStatus.PUBLISHED);

        link(content, fromAnotherSection)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString("sección")));

        assertNull(linkedTo(content));
    }

    @Test
    void rejectsAMaterialWhenTheSectionHasNone() throws Exception {
        String content = newContentNode();
        when(materials.materialOf(any(), any())).thenReturn(List.of());

        link(content, material).andExpect(status().isNotFound());

        assertNull(linkedTo(content));
    }

    @Test
    void linksPublishedCohortMaterialOnOwnRoadmap() throws Exception {
        ownRoadmap = true;
        synced = false;
        String content = newContentNode();
        CourseMaterial cohortMaterial = new CourseMaterial(material, null, "Material cohorte", "LINK",
                MaterialPublicationStatus.PUBLISHED, null, null);
        when(materials.cohortMaterialOf(course)).thenReturn(List.of(cohortMaterial));

        link(content, material).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content_id").value(material.toString()));

        assertEquals(material, linkedTo(content));
        verify(materials).cohortMaterialOf(course);
    }

    @Test
    void rejectsCohortMaterialOnCourseRoadmapWhenUnitHasNoSyncedSection() throws Exception {
        synced = false;
        String content = newContentNode();
        when(materials.cohortMaterialOf(course)).thenReturn(List.of(new CourseMaterial(material, null,
                "Material cohorte", "LINK", MaterialPublicationStatus.PUBLISHED, null, null)));

        link(content, material).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("sincroniz")));

        assertNull(linkedTo(content));
        verify(materials, never()).cohortMaterialOf(any());
    }

    @Test
    void rejectsWhenTheUnitIsNotSyncedWithCoursesWithoutAskingCourses() throws Exception {
        synced = false;
        String content = newContentNode();

        link(content, material)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("sincroniz")));

        assertNull(linkedTo(content));
        verify(materials, never()).materialOf(any(), any());
    }

    @Test
    void doesNotLinkWhenCoursesIsDown() throws Exception {
        String content = newContentNode();
        when(materials.materialOf(any(), any()))
                .thenThrow(new MaterialUnavailableException(new IllegalStateException("down")));

        link(content, material).andExpect(status().isServiceUnavailable());

        assertNull(linkedTo(content));
    }

    @Test
    void rejectsANodeThatIsNotContentWithoutAskingCourses() throws Exception {
        String challenge = create("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");

        link(challenge, material)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no es un contenido")));

        verify(materials, never()).materialOf(any(), any());
    }

    @Test
    void rejectsANodeThatDoesNotExist() throws Exception {
        link(UUID.randomUUID().toString(), material).andExpect(status().isNotFound());
    }

    @Test
    void rejectsWhenTheCourseIsArchived() throws Exception {
        String content = newContentNode();
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        link(content, material).andExpect(status().isConflict());
    }

    @Test
    void aStudentCannotLink() throws Exception {
        String content = newContentNode();

        mvc.perform(linkAs(Roles.STUDENT, content, material)).andExpect(status().isForbidden());

        assertNull(linkedTo(content));
    }

    @Test
    void aStrangerProfessorCannotLink() throws Exception {
        String content = newContentNode();
        lenient().when(ownership.isOwner(professor, course)).thenReturn(false);

        link(content, material).andExpect(status().isForbidden());

        assertNull(linkedTo(content));
    }

    @Test
    void unlinkingWithNullKeepsTheReadingsAndDoesNotAskCourses() throws Exception {
        String content = newContentNode();
        sectionHas(MaterialPublicationStatus.PUBLISHED);
        link(content, material).andExpect(status().isOk());
        UUID student = enroll();
        mvc.perform(patch(API + "/nodes/" + content + "/availability").with(actingAs(Roles.COURSE_PROFESSOR,
                        professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                .andExpect(status().isOk());
        mvc.perform(post(API + "/nodes/" + content + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());

        link(content, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content_id").doesNotExist());

        assertNull(linkedTo(content));
        assertTrue(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(content)).isPresent());
        verify(materials).materialOf(any(), any());
    }

    @Test
    void aNodeThatStopsBeingContentLosesItsMaterial() throws Exception {
        String content = newContentNode();
        sectionHas(MaterialPublicationStatus.PUBLISHED);
        link(content, material).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + content).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"UNIT\"}"))
                .andExpect(status().isOk());

        assertNull(linkedTo(content));
    }

    /** Courses devuelve el material en el lote de la sección de la unidad, con ese estado. */
    private void sectionHas(MaterialPublicationStatus status) {
        when(materials.materialOf(course, List.of(courseSection))).thenReturn(List.of(
                new CourseMaterial(material, courseSection, "Punteros", "FILE", status, null, null)));
    }

    private UUID linkedTo(String nodeId) {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow().getContentId();
    }

    private ResultActions link(String nodeId, UUID contentId) throws Exception {
        return mvc.perform(linkAs(Roles.COURSE_PROFESSOR, nodeId, contentId));
    }

    private MockHttpServletRequestBuilder linkAs(String role, String nodeId, UUID contentId) {
        String value = contentId == null ? "null" : "\"" + contentId + "\"";
        return patch(API + "/nodes/" + nodeId + "/content").with(actingAs(role, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content_id\":" + value + "}");
    }

    private UUID enroll() {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
        return studentId;
    }

    private String newContentNode() throws Exception {
        return create("{\"type\":\"CONTENT\",\"name\":\"Reading-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"available\":false}");
    }

    private String create(String nodeJson) throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
            if (ownRoadmap) {
                SectionEntity unit = sections.findById(UUID.fromString(section)).orElseThrow();
                RoadmapEntity roadmap = unit.getRoadmap();
                roadmap.setSectionSource(SectionSource.OWN);
                roadmaps.save(roadmap);
            }
            if (synced) {
                anchorToCourses(section);
            }
        }
        return create(API + "/sections/" + section + "/nodes", nodeJson);
    }

    /** Deja la unidad anclada a su sección de Courses, como después de sincronizar (HU-36). */
    private void anchorToCourses(String sectionId) {
        SectionEntity unit = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        unit.setCourseSectionId(courseSection);
        sections.save(unit);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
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
