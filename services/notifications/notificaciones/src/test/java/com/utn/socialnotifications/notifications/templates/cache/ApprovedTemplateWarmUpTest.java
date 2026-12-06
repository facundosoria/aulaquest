package com.utn.socialnotifications.notifications.templates.cache;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApprovedTemplateWarmUpTest {

    private final ApprovedTemplateCacheService cache = mock(ApprovedTemplateCacheService.class);
    private final NotificationTemplateRepository repository = mock(NotificationTemplateRepository.class);
    private final ApprovedTemplateWarmUp warmUp = new ApprovedTemplateWarmUp(cache, repository);

    private static NotificationTemplate template(final String eventType) {
        return NotificationTemplate.builder()
                .templateId("TPL_" + eventType)
                .eventType(eventType)
                .titleTemplate("Título")
                .bodyTemplate("Hola {{nombre_usuario}}")
                .requiredVariables(List.of("nombre_usuario"))
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.parse("2026-09-21T10:00:00Z"))
                .build();
    }

    @Test
    void loadsEveryApprovedTemplateIntoTheCache() {
        NotificationTemplate first = template("EVENT_A");
        NotificationTemplate second = template("EVENT_B");
        when(repository.findAllApproved()).thenReturn(List.of(first, second));

        warmUp.warmUp();

        verify(cache).put("EVENT_A", first);
        verify(cache).put("EVENT_B", second);
    }

    @Test
    void doesNothingWhenThereAreNoApprovedTemplates() {
        when(repository.findAllApproved()).thenReturn(List.of());

        warmUp.warmUp();

        verifyNoInteractions(cache);
    }
}
