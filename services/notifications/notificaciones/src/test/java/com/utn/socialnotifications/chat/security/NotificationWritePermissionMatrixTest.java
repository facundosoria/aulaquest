package com.utn.socialnotifications.chat.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionAdvisor;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import com.utn.socialnotifications.chat.security.ReviewerSecurityResolver;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.controller.RetentionBatchController;
import com.utn.socialnotifications.chat.retention.controller.RetentionExceptionHandler;
import com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse;
import com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.service.RetentionBatchService;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Focused authorization matrix for retention batch decisions. */
@SuppressWarnings("PMD.CommentSize")
class NotificationWritePermissionMatrixTest {

    private static final String RETENTION_PERMISSION = "notifications.retention.write";
    private static final UUID ORGANIZATION_ID = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID BATCH_ID = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID COURSE_ID = UUID.fromString("00000000-0000-4000-8000-000000000004");
    private static final UUID PERMISSION_USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000005");
    private static final UUID LEGACY_USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000006");
    private static final UUID DENIED_USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000007");

    @Test
    void retentionPermissionAllowsPermissionHolder() throws Exception {
        final AuthzProperties properties = properties(AuthzProperties.Mode.ON);
        final RetentionBatchService service = mock(RetentionBatchService.class);
        when(service.organizationOf(BATCH_ID)).thenReturn(java.util.Optional.of(ORGANIZATION_ID));
        final Instant newRetentionUntil = Instant.now().plusSeconds(86400);
        when(service.extendBatch(eq(BATCH_ID), eq(PERMISSION_USER_ID), any(ExtendRetentionBatchRequest.class)))
                .thenReturn(retentionResponse(PERMISSION_USER_ID, newRetentionUntil));
        final MockMvc mvc = retentionMvc(service, properties,
                advisor(properties, PERMISSION_USER_ID, RETENTION_PERMISSION));

        mvc.perform(identity(post("/api/chat/retention/batches/{batchId}/extend", BATCH_ID),
                        PERMISSION_USER_ID, null)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"new_retention_until\":\"" + newRetentionUntil + "\",\"reason\":\"reviewed\"}"))
                .andExpect(status().isOk());

        verify(service).extendBatch(eq(BATCH_ID), eq(PERMISSION_USER_ID), any(ExtendRetentionBatchRequest.class));
    }

    @Test
    void retentionPermissionAllowsAnonymization() throws Exception {
        final AuthzProperties properties = properties(AuthzProperties.Mode.ON);
        final RetentionBatchService service = mock(RetentionBatchService.class);
        when(service.organizationOf(BATCH_ID)).thenReturn(java.util.Optional.of(ORGANIZATION_ID));
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(BATCH_ID.toString(), "reviewed");
        when(service.requestAnonymization(
                eq(BATCH_ID), eq(PERMISSION_USER_ID), any(AnonymizeRetentionBatchRequest.class)))
                .thenReturn(new AnonymizationTrackingResponse(UUID.randomUUID(), BATCH_ID, COURSE_ID,
                        RetentionClass.ACADEMIC, RetentionStatus.ANONIMIZACION_EN_CURSO, PERMISSION_USER_ID,
                        Instant.now(), "reviewed", "queued"));
        final MockMvc mvc = retentionMvc(service, properties,
                advisor(properties, PERMISSION_USER_ID, RETENTION_PERMISSION));

        mvc.perform(identity(post("/api/chat/retention/batches/{batchId}/anonymize", BATCH_ID),
                        PERMISSION_USER_ID, null)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmation\":\"" + request.confirmation() + "\",\"reason\":\"reviewed\"}"))
                .andExpect(status().isAccepted());

        verify(service).requestAnonymization(
                eq(BATCH_ID), eq(PERMISSION_USER_ID), any(AnonymizeRetentionBatchRequest.class));
    }

    @Test
    void retentionKeepsAdminLegacyAccessWhenAuthorizationIsOff() throws Exception {
        final AuthzProperties properties = properties(AuthzProperties.Mode.OFF);
        final RetentionBatchService service = mock(RetentionBatchService.class);
        when(service.organizationOf(BATCH_ID)).thenReturn(java.util.Optional.of(ORGANIZATION_ID));
        final Instant newRetentionUntil = Instant.now().plusSeconds(86400);
        when(service.extendBatch(eq(BATCH_ID), eq(LEGACY_USER_ID), any(ExtendRetentionBatchRequest.class)))
                .thenReturn(retentionResponse(LEGACY_USER_ID, newRetentionUntil));
        final MockMvc mvc = retentionMvc(service, properties, advisor(properties, null, RETENTION_PERMISSION));

        mvc.perform(identity(post("/api/chat/retention/batches/{batchId}/extend", BATCH_ID),
                        LEGACY_USER_ID, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"new_retention_until\":\"" + newRetentionUntil + "\",\"reason\":\"reviewed\"}"))
                .andExpect(status().isOk());

        verify(service).extendBatch(eq(BATCH_ID), eq(LEGACY_USER_ID), any(ExtendRetentionBatchRequest.class));
    }

    @Test
    void retentionDeniesRoleWithoutPermissionWhenAuthorizationIsOn() throws Exception {
        final AuthzProperties properties = properties(AuthzProperties.Mode.ON);
        final RetentionBatchService service = mock(RetentionBatchService.class);
        final MockMvc mvc = retentionMvc(service, properties, advisor(properties, null, RETENTION_PERMISSION));

        mvc.perform(identity(post("/api/chat/retention/batches/{batchId}/extend", BATCH_ID),
                        DENIED_USER_ID, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"new_retention_until\":\"2030-01-01T00:00:00Z\",\"reason\":\"reviewed\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    private static MockMvc retentionMvc(
            final RetentionBatchService service,
            final AuthzProperties properties,
            final PermissionAdvisor advisor) {
        final RetentionBatchController target = new RetentionBatchController(
                service, new ReviewerSecurityResolver(), mock(OrganizationResourceGuard.class), properties);
        return WireMockMvc.standalone(secured(target, advisor))
                .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                        new ConversationExceptionHandler(), new RetentionExceptionHandler())
                .build();
    }

    private static <T> T secured(final T target, final PermissionAdvisor advisor) {
        final ProxyFactory factory = new ProxyFactory(target);
        factory.addAdvisor(advisor);
        @SuppressWarnings("unchecked")
        final T proxy = (T) factory.getProxy();
        return proxy;
    }

    private static PermissionAdvisor advisor(
            final AuthzProperties properties,
            final UUID permissionUserId,
            final String permission) {
        return AuthzTestSecurity.permissionAdvisor(properties.getMode(), userId ->
                new PermissionSnapshot(userId, ORGANIZATION_ID, 1L,
                        userId.equals(permissionUserId) ? Set.of(permission) : Set.of()));
    }

    private static AuthzProperties properties(final AuthzProperties.Mode mode) {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(mode);
        return properties;
    }

    private static MockHttpServletRequestBuilder identity(
            final MockHttpServletRequestBuilder request,
            final UUID userId,
            final String roles) {
        request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_PRINCIPAL_TYPE)
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        if (roles != null) {
            request.header(IdentityHeaders.USER_ROLES, roles);
        }
        return request;
    }

    private static RetentionBatchResponse retentionResponse(final UUID userId, final Instant newRetentionUntil) {
        return new RetentionBatchResponse(BATCH_ID, COURSE_ID, "STUDENT_TEACHER", RetentionClass.ACADEMIC,
                newRetentionUntil, RetentionStatus.VIGENTE, null, 1L, "0 días", 0L, userId, Instant.now(),
                RetentionDecisionAction.EXTENDED, "reviewed", newRetentionUntil);
    }
}
