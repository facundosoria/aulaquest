package ar.edu.utn.frc.tup.p4.community.attachments.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * Pruebas unitarias para {@link PostAttachmentController}.
 */
class PostAttachmentControllerTest {

    private AttachmentUploadService uploadService;
    private MockMvc mockMvc;

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @BeforeEach
    void setUp() {
        uploadService = mock(AttachmentUploadService.class);
        final PostAttachmentController controller = new PostAttachmentController(uploadService);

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
    @DisplayName("POST /posts/{postId}/attachments/upload-url retorna 200 con la URL y headers firmados")
    void uploadUrlReturnsOk() throws Exception {
        final UUID uploadId = UUID.randomUUID();
        final Instant expiresAt = Instant.now().plusSeconds(60);
        final UploadUrlResponse response = new UploadUrlResponse(
                uploadId, "http://garage:3900/upload", "text/x-java", expiresAt);

        when(uploadService.createUploadUrl(eq(POST_ID), any(UploadUrlRequest.class), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/posts/{postId}/attachments/upload-url", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"Main.java\",\"content_type\":\"text/x-java\",\"size\":2048}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").value(uploadId.toString()))
                .andExpect(jsonPath("$.upload_url").value("http://garage:3900/upload"))
                .andExpect(jsonPath("$.content_type").value("text/x-java"))
                .andExpect(jsonPath("$.required_headers['Content-Type']").value("text/x-java"));

        verify(uploadService).createUploadUrl(eq(POST_ID), any(UploadUrlRequest.class), any());
    }

    @Test
    @DisplayName("POST /posts/{postId}/attachments/upload-url con parametros invalidos retorna 400")
    void uploadUrlRejectsInvalidBody() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/attachments/upload-url", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"\",\"content_type\":\"invalid\",\"size\":-5}"))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest(name = "filename: {0}")
    @ValueSource(strings = {"folder/file.png", "folder\\\\file.png"})
    @DisplayName("POST /posts/{postId}/attachments/upload-url rechaza un filename con separador de ruta y no firma la URL")
    void uploadUrlRejectsFilenameWithPathSeparator(final String jsonFilename) throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/attachments/upload-url", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"filename\":\"" + jsonFilename + "\",\"content_type\":\"image/png\",\"size\":1024}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(uploadService);
    }

    @Test
    @DisplayName("POST /posts/{postId}/attachments retorna 201 con los metadatos del adjunto")
    void registerReturnsCreated() throws Exception {
        final UUID attachmentId = UUID.randomUUID();
        final UUID uploadId = UUID.randomUUID();
        final AttachmentResponse response = new AttachmentResponse(
                attachmentId, POST_ID, "tp1.pdf", 4096L, "application/pdf", Instant.now());

        when(uploadService.register(eq(POST_ID), any(RegisterAttachmentRequest.class), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/posts/{postId}/attachments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"upload_id\":\"" + uploadId + "\",\"filename\":\"tp1.pdf\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(attachmentId.toString()))
                .andExpect(jsonPath("$.filename").value("tp1.pdf"))
                .andExpect(jsonPath("$.file_size").value(4096))
                .andExpect(jsonPath("$.content_type").value("application/pdf"));

        verify(uploadService).register(eq(POST_ID), any(RegisterAttachmentRequest.class), any());
    }

    @Test
    @DisplayName("POST /posts/{postId}/attachments con body vacio retorna 400")
    void registerRejectsEmptyBody() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/attachments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }
}
