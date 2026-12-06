package com.utn.socialnotifications.notifications.templates.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateCacheService;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateCreateRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateDetailResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateResponse;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateUpdateRequest;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import com.utn.socialnotifications.notifications.templates.validation.TemplateSyntaxValidator;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

class NotificationTemplateAdminServiceTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String ADMIN = "admin-1";
    private static final Instant MOMENT = Instant.parse("2026-09-21T15:30:00Z");
    private static final String USER_VARIABLE = "nombre_usuario";

    private final NotificationTemplateRepository repository = mock(NotificationTemplateRepository.class);
    private final ApprovedTemplateCacheService cache = mock(ApprovedTemplateCacheService.class);
    private final NotificationTemplateAdminService service =
            new NotificationTemplateAdminService(repository, new TemplateSyntaxValidator(), cache);

    private static NotificationTemplate template(final String templateId, final int version,
                                                 final TemplateStatus status) {
        return NotificationTemplate.builder()
                .templateId(templateId)
                .eventType(EVENT)
                .titleTemplate("Tu desafío vence pronto")
                .bodyTemplate("Hola {{" + USER_VARIABLE + "}}")
                .requiredVariables(List.of(USER_VARIABLE))
                .fallbackValues(Map.of())
                .version(version)
                .status(status)
                .updatedByAdminId(ADMIN)
                .updatedAt(MOMENT)
                .build();
    }

    private static NotificationTemplateCreateRequest createRequest(final String templateId) {
        return new NotificationTemplateCreateRequest(templateId, EVENT, "Tu desafío vence pronto",
                "Hola {{" + USER_VARIABLE + "}}", List.of(USER_VARIABLE), Map.of(), Map.of());
    }

    private static NotificationTemplateUpdateRequest updateRequest() {
        return new NotificationTemplateUpdateRequest(EVENT, "Nuevo título", "Nuevo {{" + USER_VARIABLE + "}}",
                List.of(USER_VARIABLE), Map.of(), Map.of());
    }

    private void stubSaveEcho() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    // ---- create ----

    @Test
    void createPersistsANewDraftVersionOne() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of());
        stubSaveEcho();

        NotificationTemplateResponse response = service.create(createRequest("TPL_A"), ADMIN);

        assertEquals(TemplateStatus.BORRADOR, response.status());
        assertEquals(1, response.version());
        assertEquals("TPL_A", response.templateId());
        verify(repository).save(any());
    }

    @Test
    void createRejectsADuplicateTemplateId() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.BORRADOR)));

        ApiException exception = assertThrows(ApiException.class, () -> service.create(createRequest("TPL_A"), ADMIN));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
    }

    @Test
    void createRejectsATemplateWithBrokenPlaceholders() {
        when(repository.listVersions("TPL_B")).thenReturn(List.of());
        NotificationTemplateCreateRequest request = new NotificationTemplateCreateRequest("TPL_B", EVENT,
                "Título", "Hola {{nombre", List.of(), Map.of(), Map.of());

        assertThrows(TemplateValidationException.class, () -> service.create(request, ADMIN));
    }

    @Test
    void createRejectsADomainRuleViolation() {
        when(repository.listVersions("TPL_C")).thenReturn(List.of());
        NotificationTemplateCreateRequest request = new NotificationTemplateCreateRequest("TPL_C", EVENT,
                "Título", "Hola {{nombre}}", List.of("nombre Invalido"),
                Map.of(), Map.of());

        ApiException exception = assertThrows(ApiException.class, () -> service.create(request, ADMIN));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    void createKeepsDeclaredVariableTypes() {
        when(repository.listVersions("TPL_D")).thenReturn(List.of());
        stubSaveEcho();
        NotificationTemplateCreateRequest request = new NotificationTemplateCreateRequest("TPL_D", EVENT,
                "Título", "Hola {{" + USER_VARIABLE + "}}", List.of(USER_VARIABLE), Map.of(),
                Map.of(USER_VARIABLE, VariableType.NUMBER));

        NotificationTemplateResponse response = service.create(request, ADMIN);

        assertEquals(VariableType.NUMBER, response.variableTypes().get(USER_VARIABLE));
    }

    // ---- update ----

    @Test
    void updateOfAnApprovedTemplateCreatesANewDraftVersion() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.APROBADA)));
        stubSaveEcho();

        NotificationTemplateResponse response = service.update("TPL_A", updateRequest(), ADMIN);

        assertEquals(2, response.version());
        assertEquals(TemplateStatus.BORRADOR, response.status());
    }

    @Test
    void updateOfADraftKeepsTheSameVersion() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 2, TemplateStatus.BORRADOR)));
        stubSaveEcho();

        NotificationTemplateResponse response = service.update("TPL_A", updateRequest(), ADMIN);

        assertEquals(2, response.version());
        assertEquals(TemplateStatus.BORRADOR, response.status());
    }

    @Test
    void updateOfADeprecatedTemplateIsRejected() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.DEPRECADA)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("TPL_A", updateRequest(), ADMIN));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
    }

    @Test
    void updateOfAnUnknownTemplateReturnsNotFound() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("TPL_A", updateRequest(), ADMIN));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }

    @Test
    void updateRejectsAChangedEventType() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.BORRADOR)));
        NotificationTemplateUpdateRequest request = new NotificationTemplateUpdateRequest("OTRO_EVENTO",
                "Nuevo título", "Nuevo {{" + USER_VARIABLE + "}}", List.of(USER_VARIABLE), Map.of(), Map.of());

        ApiException exception = assertThrows(ApiException.class, () -> service.update("TPL_A", request, ADMIN));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
    }

    // ---- approve ----

    @Test
    void approveDeprecatesTheCurrentVersionAndApprovesTheDraft() {
        NotificationTemplate approved = template("TPL_A", 1, TemplateStatus.APROBADA);
        NotificationTemplate draft = template("TPL_A", 2, TemplateStatus.BORRADOR);
        when(repository.listVersions("TPL_A")).thenReturn(List.of(approved, draft));
        when(repository.findApprovedByEventType(EVENT)).thenReturn(Optional.of(approved));
        stubSaveEcho();

        NotificationTemplateResponse response = service.approve("TPL_A", "admin-2");

        assertEquals(TemplateStatus.APROBADA, response.status());
        assertEquals(2, response.version());
        verify(repository).save(argThat(candidate -> candidate.getVersion() == 1
                && candidate.getStatus() == TemplateStatus.DEPRECADA));
        verify(repository).save(argThat(candidate -> candidate.getVersion() == 2
                && candidate.getStatus() == TemplateStatus.APROBADA));
        verify(cache).evict(EVENT);
    }

    @Test
    void approveWithoutADraftIsRejected() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.APROBADA)));

        ApiException exception = assertThrows(ApiException.class, () -> service.approve("TPL_A", ADMIN));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
    }

    @Test
    void approveOfAnUnknownTemplateReturnsNotFound() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of());

        ApiException exception = assertThrows(ApiException.class, () -> service.approve("TPL_A", ADMIN));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }

    // ---- deprecate ----

    @Test
    void deprecateTurnsTheApprovedVersionIntoDeprecated() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.APROBADA)));
        stubSaveEcho();

        NotificationTemplateResponse response = service.deprecate("TPL_A", ADMIN);

        assertEquals(TemplateStatus.DEPRECADA, response.status());
        verify(cache).evict(EVENT);
    }

    @Test
    void deprecateWithoutAnApprovedVersionIsRejected() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(template("TPL_A", 1, TemplateStatus.BORRADOR)));

        ApiException exception = assertThrows(ApiException.class, () -> service.deprecate("TPL_A", ADMIN));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
    }

    @Test
    void deprecateOfAnUnknownTemplateReturnsNotFound() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of());

        ApiException exception = assertThrows(ApiException.class, () -> service.deprecate("TPL_A", ADMIN));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }

    // ---- list / get ----

    @Test
    void listReturnsEveryLatestVersionWithoutFilters() {
        when(repository.findLatestVersions()).thenReturn(List.of(
                template("TPL_A", 1, TemplateStatus.BORRADOR),
                template("TPL_B", 1, TemplateStatus.APROBADA)));

        assertEquals(2, service.list(null, null, PageRequest.of(0, 20)).getTotalElements());
    }

    @Test
    void listFiltersByEventTypeAndStatus() {
        when(repository.findLatestVersions()).thenReturn(List.of(
                template("TPL_A", 1, TemplateStatus.BORRADOR),
                template("TPL_B", 1, TemplateStatus.APROBADA)));

        assertEquals(1, service.list(EVENT, TemplateStatus.APROBADA, PageRequest.of(0, 20)).getTotalElements());
        assertEquals(0, service.list("OTRO_EVENTO", null, PageRequest.of(0, 20)).getTotalElements());
    }

    @Test
    void getReturnsTheWholeVersionHistory() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of(
                template("TPL_A", 1, TemplateStatus.APROBADA),
                template("TPL_A", 2, TemplateStatus.BORRADOR)));

        NotificationTemplateDetailResponse detail = service.get("TPL_A");

        assertEquals("TPL_A", detail.templateId());
        assertEquals(2, detail.versions().size());
    }

    @Test
    void getOfAnUnknownTemplateReturnsNotFound() {
        when(repository.listVersions("TPL_A")).thenReturn(List.of());

        ApiException exception = assertThrows(ApiException.class, () -> service.get("TPL_A"));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }
}
