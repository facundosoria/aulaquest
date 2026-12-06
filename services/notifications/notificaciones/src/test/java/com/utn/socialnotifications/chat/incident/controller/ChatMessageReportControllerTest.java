package com.utn.socialnotifications.chat.incident.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.message.MessageNotFoundException;
import com.utn.socialnotifications.chat.incident.dto.ReportMessageRequest;
import com.utn.socialnotifications.chat.incident.exception.CannotReportOwnMessageException;
import com.utn.socialnotifications.chat.incident.exception.NotChannelMemberException;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import com.utn.socialnotifications.chat.incident.service.ReportMessageUseCase;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Controller tests for {@link ChatMessageReportController} and {@link ChatMessageReportExceptionHandler} (HU 5/3 - T03).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 5/3 / T03 — ChatMessageReportController MockMvc Test Suite")
class ChatMessageReportControllerTest {

    private static final String REPORT_URL = "/api/notifications/chat/messages/{messageId}/report";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private ReportMessageUseCase reportMessageUseCase;

    private MockMvc mockMvc;

    private final UUID messageId = UUID.randomUUID();
    private final UUID reporterId = UUID.randomUUID();
    private final UUID incidentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ChatMessageReportController controller = new ChatMessageReportController(reportMessageUseCase);
        ChatMessageReportExceptionHandler handler = new ChatMessageReportExceptionHandler();
        mockMvc = WireMockMvc.standalone(controller)
                .setControllerAdvice(handler)
                .build();
    }

    @Test
    @DisplayName("Returns 201 Created and summary response with X-User-Id header (preserving BR-03 anonymity)")
    void reportMessageWithUserIdHeaderReturns201() throws Exception {
        ChatIncident incident = ChatIncident.builder()
                .withId(incidentId)
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.HARASSMENT)
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOpenedAt(Instant.now())
                .build();

        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenReturn(incident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HARASSMENT, "Acoso persistente");

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.incidentId").value(incidentId.toString()))
                .andExpect(jsonPath("$.messageId").value(messageId.toString()))
                .andExpect(jsonPath("$.status").value("ABIERTO"))
                .andExpect(jsonPath("$.reason").value("HARASSMENT"))
                .andExpect(jsonPath("$.reportedAt").isNotEmpty())
                // BR-03 Anonymity verification: reporter identity is NEVER exposed in the API response
                .andExpect(jsonPath("$.reporterId").doesNotExist())
                .andExpect(jsonPath("$.reporter").doesNotExist())
                // RF-CHT-12 Strict Opacity: student response never leaks LLM diagnostic data
                .andExpect(jsonPath("$.llmEvaluation").doesNotExist())
                .andExpect(jsonPath("$.severity").doesNotExist())
                .andExpect(jsonPath("$.category").doesNotExist());
    }

    @Test
    @DisplayName("Returns 201 Created when report comment is omitted (null)")
    void reportMessageWithoutCommentReturns201() throws Exception {
        ChatIncident incident = ChatIncident.builder()
                .withId(incidentId)
                .withOriginMessageId(messageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.VIOLENCE)
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOpenedAt(Instant.now())
                .build();

        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenReturn(incident);

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.VIOLENCE, null);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.incidentId").value(incidentId.toString()))
                .andExpect(jsonPath("$.reporterId").doesNotExist());
    }

    @Test
    @DisplayName("Returns 400 Bad Request when reporting own message (BR-01)")
    void reportingOwnMessageReturns400() throws Exception {
        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenThrow(new CannotReportOwnMessageException("Users cannot report their own messages"));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, null);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("Returns 403 Forbidden when caller is not an active channel member (BR-01)")
    void nonChannelMemberReturns403() throws Exception {
        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenThrow(new NotChannelMemberException("User is not an active member of this channel"));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.HATE_SPEECH, null);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("Returns 404 Not Found when target message does not exist")
    void messageNotFoundReturns404() throws Exception {
        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenThrow(MessageNotFoundException.of(messageId));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.OTHER, "Inexistente");

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_MESSAGE_NOT_FOUND"));
    }

    @Test
    @DisplayName("Returns 429 Too Many Requests with Retry-After header when rate limit is exceeded")
    void rateLimitExceededReturns429WithRetryAfter() throws Exception {
        when(reportMessageUseCase.report(eq(messageId), eq(reporterId), any(ReportMessageRequest.class)))
                .thenThrow(new RateLimitedException(45));

        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, null);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_RATE_LIMITED"))
                .andExpect(jsonPath("$.params.retryAfter").value(45));
    }

    @Test
    @DisplayName("Returns 401 Unauthorized when identity header is missing")
    void missingIdentityHeaderReturns401() throws Exception {
        ReportMessageRequest request = new ReportMessageRequest(ReportReason.SPAM, null);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("Returns 400 Bad Request when request body has null reason")
    void nullReasonReturns400() throws Exception {
        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\": \"algo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("Returns 400 Bad Request when comment exceeds maximum allowed characters (500)")
    void commentTooLongReturns400() throws Exception {
        String longComment = "a".repeat(501);
        ReportMessageRequest request = new ReportMessageRequest(ReportReason.OTHER, longComment);

        mockMvc.perform(post(REPORT_URL, messageId)
                        .header("X-User-Id", reporterId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
