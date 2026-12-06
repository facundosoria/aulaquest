package ar.edu.utn.frc.tup.p4.community.attachments.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.AttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.RegisterAttachmentRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.services.AttachmentUploadService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Pruebas unitarias para {@link CommentAttachmentController}.
 */
class CommentAttachmentControllerTest {

    private AttachmentUploadService uploadService;
    private MockMvc mockMvc;

    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @BeforeEach
    void setUp() {
        uploadService = mock(AttachmentUploadService.class);
        final CommentAttachmentController controller = new CommentAttachmentController(uploadService);

        final HandlerMethodArgumentResolver principalResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(final MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(final MethodParameter parameter,
                                          final ModelAndViewContainer mavContainer,
                                          final NativeWebRequest webRequest,
                                          final WebDataBinderFactory binderFactory) {
                return PRINCIPAL;
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(principalResolver)
                .build();
    }

    @Test
    @DisplayName("POST /comments/{commentId}/attachments/upload-url retorna 200 con la URL y headers firmados")
    void uploadUrlReturnsOk() throws Exception {
        final UUID uploadId = UUID.randomUUID();
        final Instant expiresAt = Instant.now().plusSeconds(60);
        final UploadUrlResponse response = new UploadUrlResponse(
                uploadId, "http://garage:3900/upload", "image/png", expiresAt);

        when(uploadService.createCommentUploadUrl(eq(COMMENT_ID), any(UploadUrlRequest.class), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/comments/{commentId}/attachments/upload-url", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"error.png\",\"content_type\":\"image/png\",\"size\":1024}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").value(uploadId.toString()))
                .andExpect(jsonPath("$.upload_url").value("http://garage:3900/upload"))
                .andExpect(jsonPath("$.content_type").value("image/png"));

        verify(uploadService).createCommentUploadUrl(eq(COMMENT_ID), any(UploadUrlRequest.class), any());
    }

    @Test
    @DisplayName("POST /comments/{commentId}/attachments confirma y registra el adjunto con 201")
    void registerReturnsCreated() throws Exception {
        final UUID uploadId = UUID.randomUUID();
        final UUID attachmentId = UUID.randomUUID();
        final AttachmentResponse response = new AttachmentResponse(
                attachmentId, POST_ID, null, COMMENT_ID, "error.png", 1024L, "image/png", Instant.now(), null);

        when(uploadService.registerComment(eq(COMMENT_ID), any(RegisterAttachmentRequest.class), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/comments/{commentId}/attachments", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"upload_id\":\"" + uploadId + "\",\"filename\":\"error.png\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(attachmentId.toString()))
                .andExpect(jsonPath("$.post_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.comment_id").value(COMMENT_ID.toString()))
                .andExpect(jsonPath("$.filename").value("error.png"));

        verify(uploadService).registerComment(eq(COMMENT_ID), any(RegisterAttachmentRequest.class), any());
    }
}
