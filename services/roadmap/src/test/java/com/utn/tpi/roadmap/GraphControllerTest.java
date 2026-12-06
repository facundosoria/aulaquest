package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos;
import com.utn.tpi.roadmap.services.StudentNodeExceptionService;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.GraphController;
import com.utn.tpi.roadmap.dtos.GraphDtos.MandatoryResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.PrerequisiteResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPrerequisites;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.NodeEditLogDtos.EditLogEntry;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.NodeCreationIdempotencyService;
import com.utn.tpi.roadmap.services.NodeEditLogService;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-01 (T-01.1, T-01.4): contrato web del editor del grafo.
 * Slice MVC con el filtro real del Gateway: escribir exige ADMIN o
 * PROFESSOR dueño de la cohorte; el resto recibe 403 sin cambios.
 */
@WebMvcTest(GraphController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GraphControllerTest {

    /** Excepciones por alumno, simuladas en el slice del controlador. */
    @MockitoBean
    private StudentNodeExceptionService studentExceptions;

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica del editor, simulada. */
    @MockitoBean
    private GraphService graphService;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Log de edición, simulado. */
    @MockitoBean
    private NodeEditLogService editLog;

    /** Idempotent node creation, simulada. */
    @MockitoBean
    private NodeCreationIdempotencyService nodeCreationIdempotency;

    /** Comisión del alumno, simulada; sin configurar responde vacío (flag apagado). */
    @MockitoBean
    private GroupSelectionService groupSelection;

    /** Matrícula activa, simulada. */
    @MockitoBean
    private EnrollmentResolver enrollmentResolver;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Ruta a roadmap, simulada (T-17.2). */
    @MockitoBean
    private RoadmapResolver roadmaps;

    /** Roadmap principal que resuelve la ruta por curso. */
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseId, UUID.randomUUID());

    /**
     * La ruta por curso resuelve el roadmap principal.
     */
    @BeforeEach
    void primaryRoadmap() {
        when(roadmaps.ofCourse(courseId)).thenReturn(primary);
    }

    /** Profesor dueño de la cohorte. */
    private final UUID professorId = UUID.randomUUID();

    /** Sección editada. */
    private final UUID sectionId = UUID.randomUUID();

    /** Nodo editado. */
    private final UUID nodeId = UUID.randomUUID();

    /**
     * El profesor dueño ve el roadmap de su cohorte.
     */
    @Test
    void ownerSeesRoadmap() throws Exception {
        when(graphService.getRoadmap(primary))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false, List.of()));

        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.course_id").value(courseId.toString()));

        verify(graphService).getRoadmap(primary);
    }

    /**
     * HU-44 (T-44.2): el alumno ve solo las unidades de la comisión elegida,
     * con el contexto del selector.
     */
    @Test
    void studentSeesRoadmapFilteredByTheSelectedGroup() throws Exception {
        UUID studentId = UUID.randomUUID();
        RoadmapRef commissionRoadmap = RoadmapRef.primaryOf(courseId, UUID.randomUUID());
        when(roadmaps.ofCourse(courseId)).thenReturn(commissionRoadmap);
        UUID groupId = UUID.randomUUID();
        UUID otherGroupId = UUID.randomUUID();
        UUID hiddenSectionId = UUID.randomUUID();
        when(graphService.getRoadmap(commissionRoadmap))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false,
                List.of(new SectionResponse(sectionId, "Unidad 2W1", 1, null,
                        new SectionPrerequisites(PrerequisiteMode.AND, List.of()),
                        List.of()),
                        new SectionResponse(hiddenSectionId, "Unidad 2W2", 2, null,
                        new SectionPrerequisites(PrerequisiteMode.AND, List.of()),
                        List.of()))));
        when(groupSelection.selectionFor(commissionRoadmap, studentId, groupId))
                .thenReturn(Optional.of(new GroupSelection(
                        List.of(new CourseGroup(groupId, "2W1"), new CourseGroup(otherGroupId, "2W2")),
                        groupId, Set.of(sectionId))));

        mvc.perform(get(API + "/courses/" + courseId).param("group_id", groupId.toString())
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(1))
                .andExpect(jsonPath("$.data.sections[0].id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data.group_selection.selected_group_id").value(groupId.toString()))
                .andExpect(jsonPath("$.data.group_selection.available_groups[0].id").value(groupId.toString()))
                .andExpect(jsonPath("$.data.group_selection.available_groups[0].name").value("2W1"))
                .andExpect(jsonPath("$.data.group_selection.available_groups[1].name").value("2W2"));

        verify(graphService).getRoadmap(commissionRoadmap);
    }

    /**
     * HU-44 (T-44.2): sin vista por comisión (flag apagado) el payload es el de
     * siempre, sin {@code group_selection}.
     */
    @Test
    void withoutGroupSelectionThePayloadIsUnchanged() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(graphService.getRoadmap(primary))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false, List.of()));

        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.group_selection").doesNotExist());

        verify(groupSelection).selectionFor(primary, studentId, null);
    }

    /**
     * El alumno matriculado lee el roadmap aunque el flag de comisiones esté
     * apagado.
     */
    @Test
    void enrolledStudentSeesRoadmap() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(enrollmentResolver.requireEnrolled(courseId, studentId)).thenReturn(null);
        when(graphService.getRoadmap(primary))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false, List.of()));

        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk());

        verify(enrollmentResolver).requireEnrolled(courseId, studentId);
    }

    /**
     * El alumno sin matrícula no lee el roadmap aunque el flag de comisiones
     * esté apagado.
     */
    @Test
    void unenrolledStudentCannotSeeRoadmap() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(enrollmentResolver.requireEnrolled(courseId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId));

        mvc.perform(get(API + "/courses/" + courseId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(groupSelection);
    }

    /**
     * HU-44 (T-44.2): el staff sin {@code group_id} ve el roadmap completo y
     * no pasa por la selección de comisión del alumno.
     */
    @Test
    void staffWithoutGroupSeesTheWholeRoadmap() throws Exception {
        when(graphService.getRoadmap(primary))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false, List.of()));

        mvc.perform(get(API + "/courses/" + courseId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.group_selection").doesNotExist());

        verifyNoInteractions(groupSelection);
    }

    /**
     * El staff con {@code group_id} ve solo las unidades de esa comisión, sin
     * el selector del alumno (un curso con un solo roadmap y varias comisiones).
     */
    @Test
    void staffWithGroupSeesOnlyTheUnitsOfThatGroup() throws Exception {
        UUID groupId = UUID.randomUUID();
        SectionResponse ofGroup = new SectionResponse(UUID.randomUUID(), "Unidad 2W1", 1, true, null,
                new SectionPrerequisites(PrerequisiteMode.AND, List.of()), List.of());
        SectionResponse ofOther = new SectionResponse(UUID.randomUUID(), "Unidad 2W2", 2, true, null,
                new SectionPrerequisites(PrerequisiteMode.AND, List.of()), List.of());
        when(graphService.getRoadmap(primary))
                .thenReturn(new RoadmapResponse(UUID.randomUUID(), courseId, false, List.of(ofGroup, ofOther)));
        when(groupSelection.sectionIdsForStaff(primary, groupId)).thenReturn(Set.of(ofGroup.id()));

        mvc.perform(get(API + "/courses/" + courseId).param("group_id", groupId.toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(1))
                .andExpect(jsonPath("$.data.sections[0].id").value(ofGroup.id().toString()))
                .andExpect(jsonPath("$.data.group_selection").doesNotExist());

        verify(groupSelection, never()).selectionFor(any(), any(), any());
    }

    /**
     * HU-44 (T-44.2): un {@code group_id} que no es UUID responde 400.
     */
    @Test
    void malformedGroupIdIsBadRequest() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).param("group_id", "no-es-uuid")
                        .with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isBadRequest());
    }

    /**
     * Sin los headers del Gateway no hay identidad: 401.
     */
    @Test
    void anonymousCannotSeeRoadmap() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId)).andExpect(status().isUnauthorized());
    }

    /**
     * El alta de sección devuelve 201 con el cuerpo del servicio.
     */
    @Test
    void ownerCreatesSection() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.createSection(any(UUID.class), any()))
                .thenReturn(new SectionResponse(sectionId, "Unidad 1", 1, null,
                        new SectionPrerequisites(PrerequisiteMode.AND, List.of()),
                        List.of()));

        mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad 1\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data.name").value("Unidad 1"));

        verify(ownership).isOwner(professorId, courseId);
        verify(graphService).createSection(any(UUID.class), any());
    }

    /** El PATCH acepta el contrato snake_case de visibilidad y lo devuelve actualizado. */
    @Test
    void ownerPatchesSectionVisibility() throws Exception {
        when(graphService.cohortOfSection(sectionId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.patchSection(eq(sectionId), any())).thenReturn(new SectionResponse(sectionId,
                "Unidad 1", 1, false, null, new SectionPrerequisites(PrerequisiteMode.AND, List.of()), List.of()));

        mvc.perform(patch(API + "/sections/" + sectionId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"is_visible\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.is_visible").value(false));

        ArgumentCaptor<SectionPatch> request = ArgumentCaptor.forClass(SectionPatch.class);
        verify(graphService).patchSection(eq(sectionId), request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().isVisible()).isFalse();
    }

    /**
     * El alumno no edita: 403 y el servicio no se toca.
     */
    @Test
    void studentCannotCreateSection() throws Exception {
        mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.STUDENT, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad 1\",\"sort_order\":1}"))
                .andExpect(status().isForbidden());

        verify(graphService, never()).createSection(any(UUID.class), any());
    }

    /**
     * El profesor ajeno a la cohorte recibe 403 sin cambios.
     */
    @Test
    void nonOwnerProfessorCannotCreateSection() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad 1\",\"sort_order\":1}"))
                .andExpect(status().isForbidden());

        verify(graphService, never()).createSection(any(UUID.class), any());
    }

    /**
     * El ADMIN salta la verificación de dueño contra Courses.
     */
    @Test
    void adminSkipsOwnershipCheck() throws Exception {
        when(graphService.createSection(any(UUID.class), any()))
                .thenReturn(new SectionResponse(sectionId, "Unidad 1", 1, null,
                        new SectionPrerequisites(PrerequisiteMode.AND, List.of()),
                        List.of()));

        mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.ADMIN, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad 1\",\"sort_order\":1}"))
                .andExpect(status().isCreated());

        verify(ownership, never()).isOwner(any(UUID.class), any(UUID.class));
        verify(graphService).createSection(any(UUID.class), any());
    }

    /**
     * El nombre blank se rechaza con 400 antes de tocar el servicio.
     */
    @Test
    void blankSectionNameIsBadRequest() throws Exception {
        mvc.perform(post(API + "/courses/" + courseId + "/sections")
                        .with(actingAs(Roles.ADMIN, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \",\"sort_order\":1}"))
                .andExpect(status().isBadRequest());

        verify(graphService, never()).createSection(any(UUID.class), any());
    }

    /**
     * El alta de nodo devuelve 201 con las reglas de desbloqueo.
     */
    @Test
    void ownerCreatesNode() throws Exception {
        when(graphService.cohortOfSection(sectionId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.createNode(any(UUID.class), any(), eq(professorId))).thenReturn(nodeResponse());

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nodeBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.type").value("CONTENT"));

        verify(graphService).createNode(any(UUID.class), any(), eq(professorId));
    }

    @Test
    void cloneChallengeRequiresWriteAccessToBothCourses() throws Exception {
        UUID sourceCourseId = UUID.randomUUID();
        UUID sourceNodeId = UUID.randomUUID();
        when(graphService.cohortOfSection(sectionId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isOwner(professorId, sourceCourseId)).thenReturn(true);
        when(graphService.cloneChallengeNode(eq(sectionId), eq(sourceCourseId), eq(sourceNodeId), any(),
                eq(professorId))).thenReturn(nodeResponse());

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes/clone")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source_course_id\":\"" + sourceCourseId + "\","
                                + "\"source_node_id\":\"" + sourceNodeId + "\",\"node\":" + nodeBody() + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()));

        verify(ownership).isOwner(professorId, courseId);
        verify(ownership).isOwner(professorId, sourceCourseId);
        verify(graphService).cloneChallengeNode(eq(sectionId), eq(sourceCourseId), eq(sourceNodeId), any(),
                eq(professorId));
    }

    @Test
    void cloneChallengeRejectsProfessorWithoutWriteAccessToSourceCourse() throws Exception {
        UUID sourceCourseId = UUID.randomUUID();
        UUID sourceNodeId = UUID.randomUUID();
        when(graphService.cohortOfSection(sectionId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isOwner(professorId, sourceCourseId)).thenReturn(false);

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes/clone")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source_course_id\":\"" + sourceCourseId + "\","
                                + "\"source_node_id\":\"" + sourceNodeId + "\",\"node\":" + nodeBody() + "}"))
                .andExpect(status().isForbidden());

        verify(graphService, never()).cloneChallengeNode(any(), any(), any(), any(), any());
    }

    /**
     * La edición de nodo pasa por la cohorte de la sección dueña.
     */
    @Test
    void ownerUpdatesNode() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.updateNode(any(UUID.class), any(), eq(professorId))).thenReturn(nodeResponse());

        mvc.perform(put(API + "/nodes/" + nodeId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nodeBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()));

        verify(graphService).updateNode(any(UUID.class), any(), eq(professorId));
    }

    /**
     * La baja de nodo devuelve 204.
     */
    @Test
    void ownerDeletesNode() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);

        mvc.perform(delete(API + "/nodes/" + nodeId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isNoContent());

        verify(graphService).deleteNode(nodeId);
    }

    /**
     * Un curso archivado no admite bajas: la historia queda congelada.
     */
    @Test
    void archivedCourseRejectsTheDelete() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isArchived(courseId)).thenReturn(true);

        mvc.perform(delete(API + "/nodes/" + nodeId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isConflict());

        verify(graphService, never()).deleteNode(any());
    }

    /**
     * La disponibilidad manual viaja al servicio (T-01.4).
     */
    @Test
    void ownerUpdatesAvailability() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.updateAvailability(any(UUID.class), any(boolean.class), eq(professorId)))
                .thenReturn(nodeResponse());

        mvc.perform(patch(API + "/nodes/" + nodeId + "/availability")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(nodeId.toString()));

        verify(graphService).updateAvailability(nodeId, false, professorId);
    }

    /**
     * La obligatoriedad devuelve el estado efectivo del gate (HU-11).
     */
    @Test
    void ownerUpdatesMandatory() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.updateMandatory(any(UUID.class), any(boolean.class), eq(professorId)))
                .thenReturn(new MandatoryResponse(nodeId, sectionId, true));

        mvc.perform(patch(API + "/nodes/" + nodeId + "/mandatory")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mandatory\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mandatory").value(true));

        verify(graphService).updateMandatory(nodeId, true, professorId);
    }

    /**
     * El modo de prerrequisitos acepta OR junto con la lista (HU-13).
     */
    @Test
    void ownerUpdatesPrerequisiteModeThroughRules() throws Exception {
        UUID prerequisiteId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.updateRules(any(UUID.class), any(), eq(professorId)))
                .thenReturn(new RulesResponse(nodeId, PrerequisiteMode.OR, List.of(prerequisiteId)));

        mvc.perform(patch(API + "/nodes/" + nodeId + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_node_ids\":[\"" + prerequisiteId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"));

        verify(graphService).updateRules(eq(nodeId), any(), eq(professorId));
    }

    /**
     * Las reglas reemplazan las aristas y devuelven la efectiva (HU-13).
     */
    @Test
    void ownerUpdatesRules() throws Exception {
        UUID prerequisiteId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.updateRules(any(UUID.class), any(), eq(professorId)))
                .thenReturn(new RulesResponse(nodeId, PrerequisiteMode.AND, List.of(prerequisiteId)));

        mvc.perform(patch(API + "/nodes/" + nodeId + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisiteId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("AND"));

        verify(graphService).updateRules(any(UUID.class), any(), eq(professorId));
    }

    /**
     * El dueño lee el log de edición del nodo (HU-41, CA6, T-41.4).
     */
    @Test
    void ownerReadsEditLog() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(editLog.entries(nodeId)).thenReturn(List.of(
                new EditLogEntry(nodeId, professorId, Instant.now(), List.of("name"), 1)));

        mvc.perform(get(API + "/nodes/" + nodeId + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].edited_by").value(professorId.toString()))
                .andExpect(jsonPath("$.data[0].changed_fields[0]").value("name"))
                .andExpect(jsonPath("$.data[0].affected_students").value(1));

        verify(editLog).entries(nodeId);
    }

    /**
     * El profesor ajeno no lee el log: 403 sin cambios.
     */
    @Test
    void strangerCannotReadEditLog() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/nodes/" + nodeId + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());
    }

    /**
     * El alta de arista devuelve 201 (T-01.3).
     */
    @Test
    void ownerAddsPrerequisite() throws Exception {
        UUID prerequisiteId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(graphService.addPrerequisite(any(UUID.class), any(UUID.class)))
                .thenReturn(new PrerequisiteResponse(UUID.randomUUID(), nodeId, prerequisiteId));

        mvc.perform(post(API + "/nodes/" + nodeId + "/prerequisites")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + prerequisiteId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.node_id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.prerequisite_node_id").value(prerequisiteId.toString()));

        verify(graphService).addPrerequisite(nodeId, prerequisiteId);
    }

    /**
     * Respuesta de nodo de contenido para los tests de escritura.
     * @return el DTO simulado
     */
    private NodeResponse nodeResponse() {
        NodeRequest data = new NodeRequest(NodeType.CONTENT,"Lectura 1",1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null);
        return new NodeResponse(nodeId, PrerequisiteMode.AND, List.of(), true, null, data);
    }

    /**
     * Cuerpo de alta de nodo de contenido.
     * @return el JSON del request
     */
    private static String nodeBody() {
        return "{\"type\":\"CONTENT\",\"name\":\"Lectura 1\",\"sort_order\":1,"
                + "\"challenge_id\":null,\"mandatory\":true,\"lives_policy\":\"STANDARD\"}";
    }

    /**
     * Headers que inyecta el Gateway.
     * @param role rol en X-User-Roles
     * @param userId X-User-Id
     * @return el procesador que agrega los headers
     */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }

    /** El profesor dueño crea la excepción del alumno: 200 con el registro y auditoría del profesor. */
    @Test
    void ownerPutsStudentException() throws Exception {
        UUID studentId = UUID.randomUUID();
        Instant until = Instant.parse("2026-11-20T23:59:59Z");
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(studentExceptions.upsert(eq(courseId), eq(nodeId), eq(studentId), any(), eq(professorId)))
                .thenReturn(new StudentNodeExceptionDtos.Response(studentId, until, 2, "reabre",
                        professorId, until, professorId, until));

        mvc.perform(put(API + "/nodes/" + nodeId + "/student-exceptions/" + studentId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available_until\":\"2026-11-20T23:59:59Z\",\"allowed_retries\":2,"
                                + "\"note\":\"reabre\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.available_until").value("2026-11-20T23:59:59Z"))
                .andExpect(jsonPath("$.data.allowed_retries").value(2));

        verify(studentExceptions).upsert(eq(courseId), eq(nodeId), eq(studentId), any(), eq(professorId));
    }

    /** El profesor ajeno a la cohorte no toca la excepción: 403 y el servicio no se llama. */
    @Test
    void nonOwnerProfessorCannotPutStudentException() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(put(API + "/nodes/" + nodeId + "/student-exceptions/" + studentId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_retries\":2}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(studentExceptions);
    }

    /** El alumno no gestiona excepciones: 403. */
    @Test
    void studentCannotPutStudentException() throws Exception {
        mvc.perform(put(API + "/nodes/" + nodeId + "/student-exceptions/" + UUID.randomUUID())
                        .with(actingAs(Roles.STUDENT, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_retries\":2}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(studentExceptions);
    }

    /** Reintentos negativos: 400 por validación, sin llegar al servicio. */
    @Test
    void negativeRetriesIsBadRequest() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);

        mvc.perform(put(API + "/nodes/" + nodeId + "/student-exceptions/" + studentId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_retries\":-1}"))
                .andExpect(status().isBadRequest());

        verify(studentExceptions, never()).upsert(any(), any(), any(), any(), any());
    }

    /** La baja de la excepción responde 204 y registra quién la quitó. */
    @Test
    void ownerDeletesStudentException() throws Exception {
        UUID studentId = UUID.randomUUID();
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);

        mvc.perform(delete(API + "/nodes/" + nodeId + "/student-exceptions/" + studentId)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isNoContent());

        verify(studentExceptions).revoke(nodeId, studentId, professorId);
    }

    /** El listado de excepciones del nodo responde al dueño. */
    @Test
    void ownerListsStudentExceptions() throws Exception {
        when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(studentExceptions.listOf(nodeId)).thenReturn(List.of());

        mvc.perform(get(API + "/nodes/" + nodeId + "/student-exceptions")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());

        verify(studentExceptions).listOf(nodeId);
    }
}
