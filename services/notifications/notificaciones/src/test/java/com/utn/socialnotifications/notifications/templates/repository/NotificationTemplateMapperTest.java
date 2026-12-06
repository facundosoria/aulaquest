package com.utn.socialnotifications.notifications.templates.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationTemplateMapperTest {

    private static final Instant MOMENT = Instant.parse("2026-09-21T15:30:00Z");

    private final NotificationTemplateMapper mapper = new NotificationTemplateMapper(new ObjectMapper());

    private static NotificationTemplate sample() {
        return NotificationTemplate.builder()
                .templateId("TPL_DESAFIO_EXPIRA")
                .eventType("DESAFIO_RECORDATORIO_24H")
                .titleTemplate("Tu desafío vence pronto")
                .bodyTemplate("Hola {{nombre_usuario}}, {{titulo_curso}} vence el {{fecha_limite}}")
                .requiredVariables(List.of("nombre_usuario", "fecha_limite"))
                .fallbackValues(Map.of("titulo_curso", "tu curso"))
                .variableTypes(Map.of("fecha_limite", VariableType.DATE))
                .version(2)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-7")
                .updatedAt(MOMENT)
                .build();
    }

    @Test
    void roundTripKeepsEveryField() {
        NotificationTemplate original = sample();
        NotificationTemplate restored = mapper.toDomain(mapper.toEntity(original));
        assertEquals(original, restored);
    }

    @Test
    void entityStoresCollectionsAsJson() {
        NotificationTemplateEntity entity = mapper.toEntity(sample());
        assertEquals("[\"nombre_usuario\",\"fecha_limite\"]", entity.getRequiredVariablesJson());
        assertEquals("{\"titulo_curso\":\"tu curso\"}", entity.getFallbackValuesJson());
        assertEquals("{\"fecha_limite\":\"DATE\"}", entity.getVariableTypesJson());
        assertEquals(TemplateStatus.APROBADA, entity.getStatus());
        assertEquals(2, entity.getVersion());
    }

    @Test
    void rowsWithoutVariableTypesColumnAreReadAsAllStrings() {
        NotificationTemplateEntity legacy = new NotificationTemplateEntity(
                new NotificationTemplateId("TPL_LEGACY", 1),
                new NotificationTemplateEntity.Content("EVT", "Título", "Cuerpo {{x}}"),
                new NotificationTemplateEntity.VariablesJson("[\"x\"]", "{}", null),
                TemplateStatus.BORRADOR,
                new NotificationTemplateEntity.Audit("admin-1", MOMENT));
        NotificationTemplate template = mapper.toDomain(legacy);
        assertEquals(Map.of(), template.getVariableTypes());
        assertEquals(VariableType.STRING, template.typeOf("x"));
    }

    @Test
    void blankJsonColumnsFallBackToEmptyCollections() {
        NotificationTemplateEntity blank = new NotificationTemplateEntity(
                new NotificationTemplateId("TPL_BLANK", 1),
                new NotificationTemplateEntity.Content("EVT", "Título", "Cuerpo"),
                new NotificationTemplateEntity.VariablesJson("", "  ", ""),
                TemplateStatus.BORRADOR,
                new NotificationTemplateEntity.Audit("admin-1", MOMENT));
        NotificationTemplate template = mapper.toDomain(blank);
        assertEquals(List.of(), template.getRequiredVariables());
        assertEquals(Map.of(), template.getFallbackValues());
    }

    @Test
    void corruptJsonColumnFailsLoudly() {
        NotificationTemplateEntity corrupt = new NotificationTemplateEntity(
                new NotificationTemplateId("TPL_BAD", 1),
                new NotificationTemplateEntity.Content("EVT", "Título", "Cuerpo"),
                new NotificationTemplateEntity.VariablesJson("not json", "{}", "{}"),
                TemplateStatus.BORRADOR,
                new NotificationTemplateEntity.Audit("admin-1", MOMENT));
        assertThrows(IllegalStateException.class, () -> mapper.toDomain(corrupt));
    }
}
