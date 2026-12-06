package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.CourseRankingSettingsController;
import com.utn.tpi.roadmap.controllers.RankingController;
import com.utn.tpi.roadmap.dtos.GraphDtos.GroupOption;
import com.utn.tpi.roadmap.dtos.RankingDtos.PageInfo;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowStats;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffCutoffs;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.dtos.RankingSettings.Rules;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.services.CourseRankingSettingsService;
import com.utn.tpi.roadmap.services.RankingPageRequest;
import com.utn.tpi.roadmap.services.RankingService;
import com.utn.tpi.roadmap.services.StudentRankingDisclosure;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.OwnershipTokenUnavailableException;
import com.utn.tpi.roadmap.clients.courses.OwnershipUnavailableException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-24 (T-24.1): contrato web del ranking. Un solo endpoint, dos vistas:
 * el alumno recibe la vista configurada; el profesor dueño y ADMIN, la de staff.
 */
@WebMvcTest({RankingController.class, CourseRankingSettingsController.class})
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class, StudentRankingDisclosure.class})
@EnableWebSecurity
class RankingControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Armado del ranking, simulado. */
    @MockitoBean
    private RankingService rankingService;


    /** Guardado de la configuración, simulado. */
    @MockitoBean
    private CourseRankingSettingsService rankingSettings;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Ruta a roadmap por id, simulada: estas pruebas usan la ruta por curso. */
    @MockitoBean
    private RoadmapResolver roadmapResolver;

    /** Ámbito del XP, simulado: estas pruebas usan la ruta por curso. */
    @MockitoBean
    private XpScopeService xpScopes;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Alumno del header. */
    private final UUID studentId = UUID.randomUUID();

    /** Profesor del header. */
    private final UUID professorId = UUID.randomUUID();

    /** Gestor de la plataforma del header. */
    private final UUID gestorId = UUID.randomUUID();

    @Test
    void foreignOrganizationCannotReadWriteOrPreviewRankingSettings() throws Exception {
        UUID foreignOrganization = UUID.randomUUID();
        RequestPostProcessor foreignProfessor = actingAs(Roles.COURSE_PROFESSOR, professorId, foreignOrganization);
        String settingsUrl = url() + "/settings";
        String settings = "{\"visibility\":\"FULL\",\"order\":\"XP\"}";
        when(ownership.isInOrganization(courseId, foreignOrganization)).thenReturn(false);

        mvc.perform(get(settingsUrl).with(foreignProfessor)).andExpect(status().isNotFound());
        mvc.perform(put(settingsUrl).with(foreignProfessor)
                .contentType(MediaType.APPLICATION_JSON).content(settings)).andExpect(status().isNotFound());
        mvc.perform(post(settingsUrl + "/preview/" + studentId).with(foreignProfessor)
                .contentType(MediaType.APPLICATION_JSON).content(settings)).andExpect(status().isNotFound());

        verify(ownership, never()).isOwner(any(), any());
        verifyNoInteractions(rankingService, rankingSettings);
    }

    @Test
    void archivedCourseInCoursesRejectsSaveBeforeAccessingRoadmaps() throws Exception {
        when(ownership.isInOrganization(eq(courseId), any())).thenReturn(true);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isArchived(courseId)).thenReturn(true);

        mvc.perform(put(url() + "/settings").with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"visibility\":\"FULL\",\"order\":\"XP\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_ARCHIVED"));

        verifyNoInteractions(rankingSettings);
    }

    /** El alumno recibe las filas permitidas y un nombre de respaldo si falta un perfil. */
    @Test
    void studentGetsTheConfiguredView() throws Exception {
        UUID neighbor = UUID.randomUUID();
        RankingRow own = row(studentId, null, 2, 900, 50, RankingZone.NONE);
        RankingRow other = row(neighbor, "Estudiante #01", 1, 1000, 100, RankingZone.NONE);
        UUID groupId = UUID.randomUUID();
        when(rankingService.configuredStudentView(XpScope.ofCourse(courseId), studentId, null, null)).thenReturn(new StudentRankingView(
                own, List.of(other, own), List.of(), null, List.of(other, own), 2,
                RankingDataStatus.DEGRADED, Instant.parse("2026-10-15T12:00:00Z"),
                List.of(new GroupOption(groupId, "2W1")), RankingOrder.XP, null, null, null,
                RankingVisibility.COMPACT, new Rules(1, 50, 20)));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.visibility").value("COMPACT"))
                .andExpect(jsonPath("$.data.rules.max_lost_lives").value(1))
                .andExpect(jsonPath("$.data.rules.promotion_pct").value(50))
                .andExpect(jsonPath("$.data.rules.risk_pct").value(20))
                .andExpect(jsonPath("$.data.me.student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.me.pseudonym").doesNotExist())
                .andExpect(jsonPath("$.data.list[0].pseudonym").value("Estudiante #01"))
                .andExpect(jsonPath("$.data.list[0].student_id").doesNotExist())
                .andExpect(jsonPath("$.data.list[0].zone").value("none"))
                .andExpect(jsonPath("$.data.me.position").value(2))
                .andExpect(jsonPath("$.data.me.percentile").value(50))
                .andExpect(jsonPath("$.data.me.standing").doesNotExist())
                .andExpect(jsonPath("$.data.me.stats.level").value(4))
                .andExpect(jsonPath("$.data.me.stats.badges").value(3))
                .andExpect(jsonPath("$.data.me.stats.completed_exercises").value(9))
                .andExpect(jsonPath("$.data.me.stats.mandatory_passed_pct").value(100))
                .andExpect(jsonPath("$.data.me.stats.mandatory_passed").value(10))
                .andExpect(jsonPath("$.data.me.stats.mandatory_total").value(10))
                .andExpect(jsonPath("$.data.me.stats.tiebreak").value("badges"))
                .andExpect(jsonPath("$.data.me.stats", hasKey("lost_lives")))
                .andExpect(jsonPath("$.data.me.stats.lost_lives").value(nullValue()))
                .andExpect(jsonPath("$.data.cutoffs").doesNotExist())
                .andExpect(jsonPath("$.data.total_enrolled").value(2))
                .andExpect(jsonPath("$.data.data_status").value("DEGRADED"))
                .andExpect(jsonPath("$.data.generated_at").isNotEmpty())
                .andExpect(jsonPath("$.data.available_groups[0].id").value(groupId.toString()))
                .andExpect(jsonPath("$.data.available_groups[0].name").value("2W1"));

        verify(rankingService, never()).staffViewIn(any(), any());
        verify(ownership, never()).isOwner(any(), any());
    }

    @Test
    void hiddenStudentFieldsKeepTheHttpRankingShape() throws Exception {
        UUID neighbor = UUID.randomUUID();
        RankingRow own = row(studentId, null, 2, 900, 50, RankingZone.NONE);
        RankingRow other = row(neighbor, "Estudiante #01", 1, 1000, 100, RankingZone.NONE);
        when(rankingService.configuredStudentView(XpScope.ofCourse(courseId), studentId, null, null))
                .thenReturn(new StudentRankingView(own, List.of(other, own), List.of(), null,
                        List.of(other, own), 2, RankingDataStatus.FRESH, Instant.now(), List.of(),
                        RankingOrder.XP, null, null, null, RankingVisibility.COMPACT, null));
        when(rankingService.hiddenFieldsOf(courseId, RankingVisibility.COMPACT))
                .thenReturn(Set.of(RankingField.NAME));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.list[0].position").value(1))
                .andExpect(jsonPath("$.data.list[0].profile").doesNotExist())
                .andExpect(jsonPath("$.data.me.student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.hidden_fields[0]").value("NAME"))
                .andExpect(jsonPath("$.data.containerNode").doesNotExist());
    }

    /** Un alumno sin matrícula activa recibe el 403 del servicio. */
    @Test
    void studentNotEnrolledIsForbidden() throws Exception {
        when(rankingService.configuredStudentView(XpScope.ofCourse(courseId), studentId, null, null))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());
    }

    /** El profesor dueño recibe la vista identificada con los puestos de corte. */
    @Test
    void ownerProfessorGetsTheIdentifiedView() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null)).thenReturn(staffView());

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STAFF"))
                .andExpect(jsonPath("$.data.rows[0].student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.rows[0].zone").value("p90"))
                .andExpect(jsonPath("$.data.cutoffs.p90").value(1))
                .andExpect(jsonPath("$.data.cutoffs.p10").value(12))
                .andExpect(jsonPath("$.data.total_enrolled").value(12))
                .andExpect(jsonPath("$.data.data_status").value("FRESH"))
                .andExpect(jsonPath("$.data.generated_at").isNotEmpty());

        verify(rankingService, never()).configuredStudentView(any(), any(), any(), any());
    }

    /** Un profesor ajeno a la cohorte recibe 403 y no se arma nada. */
    @Test
    void foreignProfessorIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(rankingService);
    }

    /** ADMIN ve la vista identificada sin consultar a Courses. */
    @Test
    void adminSkipsOwnership() throws Exception {
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null)).thenReturn(staffView());

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STAFF"));

        verify(ownership, never()).isOwner(any(), any());
    }

    /** GESTOR ve la vista identificada sin consultar a Courses (como ADMIN). */
    @Test
    void gestorGetsStaffViewWithoutOwnershipCheck() throws Exception {
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null)).thenReturn(staffView());

        mvc.perform(get(url()).with(actingAs(Roles.GESTOR, gestorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STAFF"));

        verify(ownership, never()).isOwner(any(), any());
    }

    /** GESTOR con group_id filtra igual que ADMIN y comisiones disponibles. */
    @Test
    void gestorViewForwardsGroupIdAndReceivesAvailableGroups() throws Exception {
        UUID groupId = UUID.randomUUID();
        UUID availableGroupId = UUID.randomUUID();
        RankingRow first = row(studentId, null, 1, 1200, 100, RankingZone.P90);
        StaffRankingView viewWithGroups = new StaffRankingView(
                List.of(first), new StaffCutoffs(1, 12), 12,
                RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"),
                List.of(new GroupOption(availableGroupId, "2W1")), RankingOrder.XP, null, null, null, null);

        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), groupId)).thenReturn(viewWithGroups);

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.GESTOR, gestorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STAFF"))
                .andExpect(jsonPath("$.data.available_groups[0].id").value(availableGroupId.toString()))
                .andExpect(jsonPath("$.data.available_groups[0].name").value("2W1"));

        verify(rankingService).staffViewIn(XpScope.ofCourse(courseId), groupId);
        verify(ownership, never()).isOwner(any(), any());
    }

    /** Falla al obtener el token técnico para validar dueño responde 503 con código propio. */
    @Test
    void ownershipTokenUnavailableYields503WithDedicatedCode() throws Exception {
        when(ownership.isOwner(professorId, courseId))
                .thenThrow(new OwnershipTokenUnavailableException(new IllegalStateException("token fail")));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.courses.ownership-token-unavailable"))
                .andExpect(jsonPath("$.detail")
                        .value("No se pudo validar el dueño del curso: no se pudo obtener el token técnico de Users."));
    }

    /** Caída de Courses al validar dueño responde 503 con código de Courses. */
    @Test
    void coursesOwnershipUnavailableYields503() throws Exception {
        when(ownership.isOwner(professorId, courseId))
                .thenThrow(new OwnershipUnavailableException(new IllegalStateException("courses down")));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.courses.ownership-unavailable"))
                .andExpect(jsonPath("$.detail")
                        .value("No se pudo validar el dueño del curso: Courses no responde."));
    }

    /** Falla al armar el ranking sin respaldo en caché responde 503 con código propio. */
    @Test
    void rankingUnavailableYields503ProblemDetails() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ranking.unavailable"));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.ranking.unavailable"))
                .andExpect(jsonPath("$.detail").value("El ranking no está disponible en este momento."));
    }

    /** El rechazo 403 not-owner emite log INFO con IDs sin PII (el de matrícula lo cubre RankingFallbackCacheTest). */
    @Test
    void rejectionsLogInfoWithoutPii() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(RankingController.class);
        Level originalLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(ownership.isOwner(professorId, courseId)).thenReturn(false);
            mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                    .andExpect(status().isForbidden());

            assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.INFO
                    && event.getFormattedMessage().contains(courseId.toString())
                    && event.getFormattedMessage().contains(professorId.toString()));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
        }
    }

    /** El perfil de Users viaja en snake_case; sin perfil, la fila lleva el seudónimo. */
    @Test
    void staffRowsCarryTheProfileOrThePseudonym() throws Exception {
        UUID other = UUID.randomUUID();
        RankingRow known = new RankingRow(studentId, null, 1200, new Standing(1, 100, RankingZone.NONE),
                new RowStats(4, 20, 3, null, 9, 100, 10, 10, null, null, null, null),
                new RowProfile("Camila", "Sosa", "404909", "https://cdn/ana.png"));
        RankingRow unknown = row(other, "Estudiante #02", 2, 900, 50, RankingZone.NONE);
        UUID availableGroupId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null)).thenReturn(new StaffRankingView(
                List.of(known, unknown), null, 2, RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"),
                List.of(new GroupOption(availableGroupId, "2W1")), RankingOrder.XP, null, null, null, null));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[0].profile.first_names").value("Camila"))
                .andExpect(jsonPath("$.data.rows[0].profile.last_names").value("Sosa"))
                .andExpect(jsonPath("$.data.rows[0].profile.file_number").value("404909"))
                .andExpect(jsonPath("$.data.rows[0].profile.avatar_url").value("https://cdn/ana.png"))
                .andExpect(jsonPath("$.data.rows[0].pseudonym").doesNotExist())
                .andExpect(jsonPath("$.data.rows[1].student_id").value(other.toString()))
                .andExpect(jsonPath("$.data.rows[1].pseudonym").value("Estudiante #02"))
                .andExpect(jsonPath("$.data.rows[1].profile").doesNotExist())
                .andExpect(jsonPath("$.data.available_groups[0].id").value(availableGroupId.toString()))
                .andExpect(jsonPath("$.data.available_groups[0].name").value("2W1"));
    }

    /** Sin identidad del Gateway no hay acceso. */
    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get(url())).andExpect(status().is4xxClientError());

        verifyNoInteractions(rankingService);
    }

    /** El parámetro group_id llega a la vista del alumno. */
    @Test
    void studentViewForwardsGroupId() throws Exception {
        UUID groupId = UUID.randomUUID();
        RankingRow own = row(studentId, null, 1, 900, 100, RankingZone.NONE);
        when(rankingService.configuredStudentView(XpScope.ofCourse(courseId), studentId, groupId, null)).thenReturn(new StudentRankingView(
                own, List.of(own), List.of(own), null, List.of(own), 1,
                RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(),
                RankingOrder.XP, null, null, null, null, null));

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk());

        verify(rankingService).configuredStudentView(XpScope.ofCourse(courseId), studentId, groupId, null);
    }

    /** El parámetro group_id llega a la vista del staff. */
    @Test
    void staffViewForwardsGroupId() throws Exception {
        UUID groupId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), groupId)).thenReturn(staffView());

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());

        verify(rankingService).staffViewIn(XpScope.ofCourse(courseId), groupId);
    }

    /** Alumno que pide una comisión que no es suya recibe 403 Problem Details. */
    @Test
    void groupNotMemberYields403ProblemDetails() throws Exception {
        UUID groupId = UUID.randomUUID();
        when(rankingService.configuredStudentView(XpScope.ofCourse(courseId), studentId, groupId, null))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "group.not-member", courseId));

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.group.not-member"));
    }

    /** Staff que pide una comisión inexistente en la cohorte recibe 404 Problem Details. */
    @Test
    void groupNotFoundYields404ProblemDetails() throws Exception {
        UUID groupId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), groupId))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "group.not-found", groupId));

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.group.not-found"));
    }

    /** Courses no disponible al filtrar por comisión responde 503 Problem Details. */
    @Test
    void groupsUnavailableYields503ProblemDetails() throws Exception {
        UUID groupId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), groupId))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("courses down")));

        mvc.perform(get(url()).param("group_id", groupId.toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertTrue(MediaType.APPLICATION_PROBLEM_JSON
                        .isCompatibleWith(MediaType.parseMediaType(result.getResponse().getContentType()))))
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException()).getDetailMessageCode())
                        .isEqualTo("error.courses.groups-unavailable"));
    }

    /** Sin ningún parámetro de página el controller llama a la vista de siempre y la respuesta no trae metadatos. */
    @Test
    void withoutPagingParamsTheResponseIsTheLegacyOne() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(XpScope.ofCourse(courseId), null)).thenReturn(staffView());

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[0].cut").doesNotExist())
                .andExpect(jsonPath("$.data.rows[0].gap_before").doesNotExist())
                .andExpect(jsonPath("$.data.page").doesNotExist())
                .andExpect(jsonPath("$.data.size").doesNotExist())
                .andExpect(jsonPath("$.data.total_elements").doesNotExist())
                .andExpect(jsonPath("$.data.total_pages").doesNotExist());

        verify(rankingService, never()).staffViewIn(any(), any(), any(RankingPageRequest.class));
    }

    /** Página, tamaño, orden, búsqueda y zona llegan validados al servicio, y la ventana se serializa en snake_case. */
    @Test
    void staffPagingParamsReachTheServiceAndTheWindowIsSerialized() throws Exception {
        RankingRow second = row(studentId, null, 6, 700, 58, RankingZone.NONE)
                .withMarks(RankingZone.P90, true);
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(eq(XpScope.ofCourse(courseId)), isNull(), any(RankingPageRequest.class)))
                .thenReturn(new StaffRankingView(List.of(second), new StaffCutoffs(2, 11), 12,
                        RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(),
                        RankingOrder.XP, null, null, new PageInfo(2, 5, 12, 3), null));

        mvc.perform(get(url()).param("page", "2").param("size", "5").param("sort", "xp,desc")
                        .param("q", "sosa").param("zone", "P90")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[0].position").value(6))
                .andExpect(jsonPath("$.data.rows[0].cut").value("p90"))
                .andExpect(jsonPath("$.data.rows[0].gap_before").value(true))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(5))
                .andExpect(jsonPath("$.data.total_elements").value(12))
                .andExpect(jsonPath("$.data.total_pages").value(3))
                .andExpect(jsonPath("$.data.total_enrolled").value(12))
                .andExpect(jsonPath("$.data.cutoffs.p10").value(11));

        ArgumentCaptor<RankingPageRequest> captor = ArgumentCaptor.forClass(RankingPageRequest.class);
        verify(rankingService).staffViewIn(eq(XpScope.ofCourse(courseId)), isNull(), captor.capture());
        assertThat(captor.getValue()).isEqualTo(new RankingPageRequest(2, 5,
                new RankingPageRequest.Sort(RankingPageRequest.SortField.XP, false), "sosa", RankingZone.P90));
        verify(rankingService, never()).staffViewIn(XpScope.ofCourse(courseId), null);
    }

    /** Un solo parámetro alcanza para paginar, con los valores por defecto. */
    @Test
    void aloneQueryPaginatesWithDefaults() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(eq(XpScope.ofCourse(courseId)), isNull(), any(RankingPageRequest.class)))
                .thenReturn(staffView());

        mvc.perform(get(url()).param("q", "ana").with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());

        ArgumentCaptor<RankingPageRequest> captor = ArgumentCaptor.forClass(RankingPageRequest.class);
        verify(rankingService).staffViewIn(eq(XpScope.ofCourse(courseId)), isNull(), captor.capture());
        assertThat(captor.getValue()).isEqualTo(new RankingPageRequest(0, RankingPageRequest.DEFAULT_SIZE,
                RankingPageRequest.Sort.OFFICIAL, "ana", null));
    }

    /** El group_id sigue llegando junto con la ventana. */
    @Test
    void groupIdTravelsWithTheWindow() throws Exception {
        UUID groupId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(rankingService.staffViewIn(eq(XpScope.ofCourse(courseId)), eq(groupId), any(RankingPageRequest.class)))
                .thenReturn(staffView());

        mvc.perform(get(url()).param("group_id", groupId.toString()).param("size", "10")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());
    }

    /** Un tamaño fuera de rango, un campo de orden desconocido o una zona inválida son 400 y no llegan al servicio. */
    @Test
    void invalidPagingParamsAreRejectedWith400() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        for (String[] bad : new String[][] {{"size", "0"}, {"size", "101"}, {"page", "-1"}, {"sort", "nombre"},
                {"sort", "xp,sideways"}, {"zone", "top"}}) {
            mvc.perform(get(url()).param(bad[0], bad[1]).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                    .andExpect(status().isBadRequest())
                    .andExpect(result -> assertThat(((ApiException) result.getResolvedException())
                            .getDetailMessageCode()).isEqualTo("error.ranking.query-invalid"));
        }

        verifyNoInteractions(rankingService);
    }

    /** Para el alumno sort, q y zone no aplican pero se validan igual: un sort inválido es 400 también para él. */
    @Test
    void studentWithAnInvalidSortIsRejectedToo() throws Exception {
        mvc.perform(get(url()).param("sort", "basura").with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(((ApiException) result.getResolvedException())
                        .getDetailMessageCode()).isEqualTo("error.ranking.query-invalid"));

        verifyNoInteractions(rankingService);
    }

    /** El alumno recibe la ventana de su lista; sort, q y zone se ignoran para él. */
    @Test
    void studentGetsTheWindowOfTheListOnly() throws Exception {
        RankingRow own = row(studentId, null, 2, 900, 50, RankingZone.NONE);
        RankingRow other = row(null, "Estudiante #01", 1, 1000, 100, RankingZone.NONE);
        when(rankingService.configuredStudentView(eq(XpScope.ofCourse(courseId)), eq(studentId), isNull(),
                any(RankingPageRequest.class))).thenReturn(new StudentRankingView(
                own, List.of(other), List.of(other), null, List.of(other), 2,
                RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(), RankingOrder.XP, null,
                null, new PageInfo(0, 1, 2, 2), null, null));

        mvc.perform(get(url()).param("size", "1").param("q", "estudiante")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list", hasSize(1)))
                .andExpect(jsonPath("$.data.me.student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.total_elements").value(2))
                .andExpect(jsonPath("$.data.total_pages").value(2));
    }

    private String url() {
        return API + "/courses/" + courseId + "/ranking";
    }

    private StaffRankingView staffView() {
        RankingRow first = row(studentId, null, 1, 1200, 100, RankingZone.P90);
        return new StaffRankingView(List.of(first), new StaffCutoffs(1, 12), 12,
                RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(),
                RankingOrder.XP, null, null, null, null);
    }

    /**
     * Fila con datos de desempate fijos: nivel 4, 3 insignias, 9 ejercicios,
     * 100 % de obligatorios, empate resuelto por insignias y vidas sin dato.
     */
    private static RankingRow row(UUID id, String pseudonym, int position, long xp, int percentile,
                                  RankingZone zone) {
        return new RankingRow(id, pseudonym, xp, new Standing(position, percentile, zone),
                new RowStats(4, 20, 3, null, 9, 100, 10, 10, RankingTiebreakCriterion.BADGES, null, null, null));
    }

    /**
     * Headers que pondría el Gateway para un usuario.
     * @param role rol del usuario
     * @param userId identificador del usuario
     * @return post-procesador del request
     */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return actingAs(role, userId, TestOrganization.ID);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId, UUID organizationId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", organizationId.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
