package ar.edu.utn.frc.tup.p4.community.attachments.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.dtos.DownloadUrlResponseDto;
import ar.edu.utn.frc.tup.p4.community.attachments.services.AttachmentService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class AttachmentControllerTest {

    private AttachmentService attachmentService;
    private MockMvc mockMvc;

    private static final UUID ATTACHMENT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @BeforeEach
    void setUp() {
        attachmentService = mock(AttachmentService.class);
        AttachmentController controller = new AttachmentController(attachmentService);

        // Argument resolver para simular @AuthenticationPrincipal GatewayPrincipal
        HandlerMethodArgumentResolver principalResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter,
                                          ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest,
                                          WebDataBinderFactory binderFactory) {
                return PRINCIPAL;
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(principalResolver)
                .setControllerAdvice(BeanUtils.instantiateClass(GlobalExceptionHandler.class))
                .build();
    }

    @Test
    @DisplayName("GET download-url responde 200 OK con la URL firmada")
    void getDownloadUrlReturns200() throws Exception {
        Instant expiresAt = Instant.now().plusSeconds(3600);
        String url = "http://localhost:3900/community-attachments/file.pdf?sig=123";
        when(attachmentService.getDownloadUrl(eq(ATTACHMENT_ID), any()))
                .thenReturn(new DownloadUrlResponseDto(url, expiresAt));

        mockMvc.perform(get("/api/community/attachments/{attachmentId}/download-url", ATTACHMENT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(url))
                .andExpect(jsonPath("$.expires_at").isNotEmpty());
    }

    @Test
    @DisplayName("GET download-url responde 404 ProblemDetail cuando no existe o no es visible")
    void getDownloadUrlReturns404() throws Exception {
        when(attachmentService.getDownloadUrl(eq(ATTACHMENT_ID), any()))
                .thenThrow(CommunityException.notFound("Adjunto no encontrado o no visible"));

        mockMvc.perform(get("/api/community/attachments/{attachmentId}/download-url", ATTACHMENT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"))
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("GET download-url con UUID malformado responde 400 Bad Request ProblemDetail")
    void getDownloadUrlWithMalformedUuidReturns400() throws Exception {
        mockMvc.perform(get("/api/community/attachments/{attachmentId}/download-url", "invalido")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("DELETE responde 204 No Content cuando el autor elimina su adjunto")
    void deleteAttachmentReturns204() throws Exception {
        mockMvc.perform(delete("/api/community/attachments/{attachmentId}", ATTACHMENT_ID))
                .andExpect(status().isNoContent());

        verify(attachmentService).deleteAttachment(eq(ATTACHMENT_ID), any());
    }

    @Test
    @DisplayName("DELETE responde 403 Forbidden ProblemDetail cuando no es el autor")
    void deleteAttachmentReturns403() throws Exception {
        doThrow(CommunityException.accessDenied("No tienes permisos para borrar este adjunto"))
                .when(attachmentService).deleteAttachment(eq(ATTACHMENT_ID), any());

        mockMvc.perform(delete("/api/community/attachments/{attachmentId}", ATTACHMENT_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("DELETE responde 409 Conflict ProblemDetail en comunidad solo lectura")
    void deleteAttachmentReturns409() throws Exception {
        doThrow(CommunityException.communityReadOnly("No se puede borrar en comunidad de solo lectura"))
                .when(attachmentService).deleteAttachment(eq(ATTACHMENT_ID), any());

        mockMvc.perform(delete("/api/community/attachments/{attachmentId}", ATTACHMENT_ID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("GET download-url responde 503 ProblemDetail cuando falla el almacenamiento S3")
    void getDownloadUrlWithStorageErrorReturns503() throws Exception {
        when(attachmentService.getDownloadUrl(eq(ATTACHMENT_ID), any()))
                .thenThrow(CommunityException.serviceUnavailable(
                        "El almacenamiento de adjuntos no esta disponible", null));

        mockMvc.perform(get("/api/community/attachments/{attachmentId}/download-url", ATTACHMENT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                .andExpect(jsonPath("$.title").value("Service unavailable"));
    }
}
