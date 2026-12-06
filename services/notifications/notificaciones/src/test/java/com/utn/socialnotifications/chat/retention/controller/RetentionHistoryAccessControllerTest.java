package com.utn.socialnotifications.chat.retention.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.channel.ChannelMessagePage;
import com.utn.socialnotifications.chat.channel.ChannelMessageResponse;
import com.utn.socialnotifications.chat.channel.CourseChannelController;
import com.utn.socialnotifications.chat.channel.CourseChannelService;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.service.RetentionAccessService;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Controller-level tests for restricted history reading and retention status inspection (HU 5/2 - T06).
 */
@DisplayName("HU 5/2 / T06 — History access and retention status controller suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionHistoryAccessControllerTest {

    private CourseChannelService courseChannelService;
    private RetentionAccessService retentionAccessService;
    private MockMvc mockMvc;

    private UUID channelId;
    private UUID courseId;
    private UUID adminUserId;
    private UUID profUserId;
    private UUID outsiderUserId;
    private UUID studentUserId;

    @BeforeEach
    void setUp() {
        courseChannelService = mock(CourseChannelService.class);
        retentionAccessService = mock(RetentionAccessService.class);
        OrganizationResourceGuard organizationGuard = mock(OrganizationResourceGuard.class);

        final CourseChannelController courseChannelController =
                new CourseChannelController(courseChannelService, organizationGuard);
        final ChannelRetentionController retentionController =
                new ChannelRetentionController(retentionAccessService, organizationGuard);

        mockMvc = MockMvcBuilders.standaloneSetup(courseChannelController, retentionController)
                .setControllerAdvice(new ConversationExceptionHandler())
                .build();

        channelId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        profUserId = UUID.randomUUID();
        outsiderUserId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();
    }

    @Test
    @DisplayName("ADMIN reads retained history successfully (200 OK)")
    void adminReadsRetainedHistorySuccessfully() throws Exception {
        final List<ChannelMessageResponse> items = List.of(
                new ChannelMessageResponse(UUID.randomUUID(), profUserId, AuthorRole.PROFESSOR, "Contenido protegido", Instant.now())
        );
        when(courseChannelService.history(eq(channelId), eq(adminUserId), eq("ADMIN"), any(), anyInt()))
                .thenReturn(new ChannelMessagePage(items, null));

        mockMvc.perform(get("/api/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", adminUserId)
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].content").value("Contenido protegido"));
    }

    @Test
    @DisplayName("Course professor reads retained history successfully (200 OK)")
    void courseProfessorReadsRetainedHistorySuccessfully() throws Exception {
        final List<ChannelMessageResponse> items = List.of(
                new ChannelMessageResponse(UUID.randomUUID(), profUserId, AuthorRole.PROFESSOR, "Consulta de examen", Instant.now())
        );
        when(courseChannelService.history(eq(channelId), eq(profUserId), eq("PROFESSOR"), any(), anyInt()))
                .thenReturn(new ChannelMessagePage(items, null));

        mockMvc.perform(get("/api/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", profUserId)
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].content").value("Consulta de examen"));
    }

    @Test
    @DisplayName("Student receives 403 Forbidden when requesting retained channel history (BR-02)")
    void studentReceivesForbiddenForRetainedHistory() throws Exception {
        when(courseChannelService.history(eq(channelId), eq(studentUserId), eq("STUDENT"), any(), anyInt()))
                .thenThrow(new ChannelAccessDeniedException());

        mockMvc.perform(get("/api/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", studentUserId)
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("Outsider professor receives 403 Forbidden when requesting retained channel history (BR-01)")
    void outsiderProfessorReceivesForbiddenForRetainedHistory() throws Exception {
        when(courseChannelService.history(eq(channelId), eq(outsiderUserId), eq("PROFESSOR"), any(), anyInt()))
                .thenThrow(new ChannelAccessDeniedException());

        mockMvc.perform(get("/api/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", outsiderUserId)
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("GET retention status returns dates and state for ADMIN (200 OK)")
    void getRetentionStatusReturnsDetailsForAdmin() throws Exception {
        final ChannelRetentionResponse response = new ChannelRetentionResponse(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                RetentionStatus.VIGENTE, Instant.parse("2026-10-15T12:00:00Z"),
                Instant.parse("2026-10-15T12:00:00Z"),
                Instant.parse("2031-10-15T12:00:00Z"), "P5Y", false, null, null, null
        );
        when(retentionAccessService.getRetentionStatus(channelId, adminUserId, "ADMIN"))
                .thenReturn(response);

        mockMvc.perform(get("/api/chat/retention/channels/{channelId}", channelId)
                        .header("X-User-Id", adminUserId)
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.retention_status").value("VIGENTE"))
                .andExpect(jsonPath("$.retention_period").value("P5Y"));
    }

    @Test
    @DisplayName("GET retention status returns dates and state for course professor (200 OK)")
    void getRetentionStatusReturnsDetailsForCourseProfessor() throws Exception {
        final ChannelRetentionResponse response = new ChannelRetentionResponse(
                channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                RetentionStatus.VIGENTE, Instant.parse("2026-10-15T12:00:00Z"),
                Instant.parse("2026-10-15T12:00:00Z"),
                Instant.parse("2031-10-15T12:00:00Z"), "P5Y", false, null, null, null
        );
        when(retentionAccessService.getRetentionStatus(channelId, profUserId, "PROFESSOR"))
                .thenReturn(response);

        mockMvc.perform(get("/api/chat/retention/channels/{channelId}", channelId)
                        .header("X-User-Id", profUserId)
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.retention_status").value("VIGENTE"));
    }

    @Test
    @DisplayName("GET retention status returns 403 Forbidden for student")
    void getRetentionStatusReturnsForbiddenForStudent() throws Exception {
        when(retentionAccessService.getRetentionStatus(channelId, studentUserId, "STUDENT"))
                .thenThrow(new ChannelAccessDeniedException());

        mockMvc.perform(get("/api/chat/retention/channels/{channelId}", channelId)
                        .header("X-User-Id", studentUserId)
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("GET retention status returns 403 Forbidden for outsider professor")
    void getRetentionStatusReturnsForbiddenForOutsiderProfessor() throws Exception {
        when(retentionAccessService.getRetentionStatus(channelId, outsiderUserId, "PROFESSOR"))
                .thenThrow(new ChannelAccessDeniedException());

        mockMvc.perform(get("/api/chat/retention/channels/{channelId}", channelId)
                        .header("X-User-Id", outsiderUserId)
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"));
    }
}
