package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.SectionSyncController;
import com.utn.tpi.roadmap.dtos.SyncJobDtos.SyncJobView;
import com.utn.tpi.roadmap.models.SyncJobStatus;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.RoadmapSyncJobService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-36: contrato web de la sincronización de unidades. El POST encola el
 * trabajo (202) y el GET devuelve su estado. Escribe solo el ADMIN, el GESTOR
 * o el PROFESSOR dueño de la cohorte.
 */
@WebMvcTest(SectionSyncController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class SectionSyncControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Cola de sincronizaciones, simulada. */
    @MockitoBean
    private RoadmapSyncJobService syncJobs;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Profesor dueño de la cohorte. */
    private final UUID professorId = UUID.randomUUID();

    /** Job de ejemplo. */
    private final SyncJobView job = new SyncJobView(UUID.randomUUID(), courseId, SyncJobStatus.QUEUED,
            Instant.parse("2026-11-10T01:00:00Z"), null, null, 0, null, null,
            new SyncJobView.Summary(0, 0, 0, 0, 0));

    /**
     * El dueño encola y recibe 202 con el job.
     */
    @Test
    void ownerEnqueuesAndGetsJob() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(syncJobs.enqueue(eq(courseId), eq(professorId), any(), any())).thenReturn(job);

        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andExpect(jsonPath("$.data.id").value(job.id().toString()));

        verify(syncJobs).enqueue(eq(courseId), eq(professorId), any(), any());
    }

    /**
     * El idempotency key y el trace id se propagan al encolar.
     */
    @Test
    void propagatesIdempotencyKeyAndTraceId() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(syncJobs.enqueue(courseId, professorId, "key-1", "trace-1")).thenReturn(job);

        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .header("Idempotency-Key", "key-1")
                        .header("X-Correlation-Id", "trace-1")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isAccepted());

        verify(syncJobs).enqueue(courseId, professorId, "key-1", "trace-1");
    }

    /**
     * El profesor ajeno recibe 403 y no se encola nada.
     */
    @Test
    void strangerIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verify(syncJobs, never()).enqueue(any(), any(), any(), any());
    }

    /**
     * El GESTOR encola aunque no sea dueño del curso.
     */
    @Test
    void gestorEnqueuesWithoutOwningTheCourse() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);
        when(syncJobs.enqueue(eq(courseId), eq(professorId), any(), any())).thenReturn(job);

        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.GESTOR, professorId)))
                .andExpect(status().isAccepted());

        verify(syncJobs).enqueue(eq(courseId), eq(professorId), any(), any());
    }

    /**
     * El profesor ajeno recibe course.not-owner; el alumno, 403.
     */
    @Test
    void strangerProfessorGetsNotOwnerAndStudentIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("No eres dueño")));
        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isForbidden());

        verify(syncJobs, never()).enqueue(any(), any(), any(), any());
    }

    /**
     * El estado del job se consulta con GET.
     */
    @Test
    void statusReturnsTheJob() throws Exception {
        SyncJobView done = new SyncJobView(job.id(), courseId, SyncJobStatus.DONE, job.requestedAt(),
                job.requestedAt(), job.requestedAt(), 1, null, null, new SyncJobView.Summary(4, 0, 0, 0, 62));
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(syncJobs.status(courseId, job.id())).thenReturn(done);

        mvc.perform(get(API + "/courses/" + courseId + "/sections/sync/" + job.id())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.summary.created").value(4))
                .andExpect(jsonPath("$.data.summary.remote").value(62));
    }

    /**
     * Sin identidad del Gateway: 401.
     */
    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(post(API + "/courses/" + courseId + "/sections/sync"))
                .andExpect(status().isUnauthorized());

        verify(syncJobs, never()).enqueue(any(), any(), any(), any());
    }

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
