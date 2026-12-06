package com.utn.socialnotifications.notifications.templates.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NotificationTemplateTest {

    private static final String TEMPLATE_ID = "TPL_DESAFIO_EXPIRA";
    private static final String EVENT_TYPE = "DESAFIO_RECORDATORIO_24H";
    private static final String TITLE = "Tu desafío vence pronto";
    private static final String BODY =
            "Hola {{nombre_usuario}}, tu desafío {{titulo_curso}} vence en 24hs";
    private static final String USER = "nombre_usuario";
    private static final String COURSE = "titulo_curso";
    private static final String ADMIN = "admin-1";
    private static final Instant MOMENT = Instant.parse("2026-09-19T10:00:00Z");

    private NotificationTemplate approvedTemplate() {
        return NotificationTemplate.builder()
                .templateId(TEMPLATE_ID)
                .eventType(EVENT_TYPE)
                .titleTemplate(TITLE)
                .bodyTemplate(BODY)
                .requiredVariables(List.of(USER, COURSE))
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId(ADMIN)
                .updatedAt(MOMENT)
                .build();
    }

    @Test
    void shouldBuildTheAcceptanceExampleTemplate() {
        NotificationTemplate template = approvedTemplate();
        assertEquals(TEMPLATE_ID, template.getTemplateId());
        assertEquals(EVENT_TYPE, template.getEventType());
        assertEquals(TITLE, template.getTitleTemplate());
        assertEquals(BODY, template.getBodyTemplate());
        assertEquals(List.of(USER, COURSE), template.getRequiredVariables());
        assertEquals(Map.of(), template.getFallbackValues());
        assertEquals(Map.of(), template.getVariableTypes());
        assertEquals(1, template.getVersion());
        assertEquals(TemplateStatus.APROBADA, template.getStatus());
        assertTrue(template.isUsable());
    }

    @Test
    void shouldRejectBlankTemplateId() {
        assertThrows(IllegalArgumentException.class,
                () -> approvedTemplate().toBuilder().templateId("   ").build());
    }

    @Test
    void shouldRejectTemplateIdWithInvalidCharacters() {
        assertThrows(IllegalArgumentException.class,
                () -> approvedTemplate().toBuilder().templateId("tpl id 1").build());
    }

    @Test
    void shouldRejectTitleLongerThan120Characters() {
        assertThrows(IllegalArgumentException.class,
                () -> approvedTemplate().toBuilder().titleTemplate("a".repeat(121)).build());
    }

    @Test
    void shouldAcceptTitleOf120Characters() {
        NotificationTemplate template =
                approvedTemplate().toBuilder().titleTemplate("a".repeat(120)).build();
        assertEquals(120, template.getTitleTemplate().length());
    }

    @Test
    void shouldRejectBodyLongerThan500Characters() {
        assertThrows(IllegalArgumentException.class,
                () -> approvedTemplate().toBuilder().bodyTemplate("b".repeat(501)).build());
    }

    @Test
    void shouldAcceptBodyOf500Characters() {
        NotificationTemplate template =
                approvedTemplate().toBuilder().bodyTemplate("b".repeat(500)).build();
        assertEquals(500, template.getBodyTemplate().length());
    }

    @Test
    void shouldAllowVariableBothRequiredAndWithFallback() {
        NotificationTemplate template = approvedTemplate().toBuilder()
                .fallbackValues(Map.of(USER, "Usuario"))
                .build();
        assertTrue(template.getRequiredVariables().contains(USER));
        assertEquals("Usuario", template.getFallbackValues().get(USER));
    }

    @Test
    void shouldAllowFallbackForVariableNotRequired() {
        NotificationTemplate template = approvedTemplate().toBuilder()
                .requiredVariables(List.of(USER))
                .fallbackValues(Map.of(COURSE, "Curso"))
                .build();
        assertEquals(Map.of(COURSE, "Curso"), template.getFallbackValues());
    }

    @Test
    void declaredVariablesJoinsRequiredAndFallbackKeys() {
        NotificationTemplate template = approvedTemplate().toBuilder()
                .requiredVariables(List.of(USER))
                .fallbackValues(Map.of(COURSE, "Curso"))
                .build();
        assertEquals(Set.of(USER, COURSE), template.declaredVariables());
    }

    @Test
    void onlyApprovedTemplatesAreUsable() {
        assertTrue(approvedTemplate().isUsable());
        NotificationTemplate draft =
                approvedTemplate().toBuilder().status(TemplateStatus.BORRADOR).build();
        assertFalse(draft.isUsable());
        assertTrue(draft.isDraft());
        NotificationTemplate deprecated =
                approvedTemplate().toBuilder().status(TemplateStatus.DEPRECADA).build();
        assertFalse(deprecated.isUsable());
        assertTrue(deprecated.isDeprecated());
    }

    @Test
    void editingApprovedTemplateCreatesNewDraftVersion() {
        NotificationTemplate approved = approvedTemplate();
        NotificationTemplate draft = approved.createVersion(
                "Nuevo título", "Nuevo cuerpo {{ok}}", List.of("ok"), Map.of(), ADMIN, MOMENT);
        assertEquals(2, draft.getVersion());
        assertEquals(TemplateStatus.BORRADOR, draft.getStatus());
        assertFalse(draft.isUsable());
        assertNotEquals(approved, draft);
        assertEquals(1, approved.getVersion());
        assertEquals(TemplateStatus.APROBADA, approved.getStatus());
        assertTrue(approved.isUsable());
        assertEquals(TITLE, approved.getTitleTemplate());
    }

    @Test
    void editingDraftKeepsSameVersion() {
        NotificationTemplate draft =
                approvedTemplate().toBuilder().status(TemplateStatus.BORRADOR).build();
        NotificationTemplate edited = draft.createVersion(
                "Nuevo título", "Nuevo cuerpo", List.of("ok"), Map.of(), ADMIN, MOMENT);
        assertEquals(draft.getVersion(), edited.getVersion());
        assertEquals(TemplateStatus.BORRADOR, edited.getStatus());
    }

    @Test
    void deprecatedTemplateCannotBeEdited() {
        NotificationTemplate deprecated =
                approvedTemplate().toBuilder().status(TemplateStatus.DEPRECADA).build();
        assertThrows(IllegalStateException.class, () -> deprecated.createVersion(
                "a", "b", List.of("c"), Map.of(), ADMIN, MOMENT));
    }

    @Test
    void shouldRejectVariableNotInSnakeCase() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .requiredVariables(List.of("NombreUsuario")).build());
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .fallbackValues(Map.of("NombreUsuario", "x")).build());
    }

    @Test
    void shouldRejectDuplicateVariablesInSameTemplate() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .requiredVariables(List.of(USER, USER)).build());
    }

    @Test
    void shouldRejectBlankVariableName() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .requiredVariables(List.of(" ")).build());
    }

    @Test
    void shouldRejectVersionBelowInitial() {
        assertThrows(IllegalArgumentException.class,
                () -> approvedTemplate().toBuilder().version(0).build());
    }

    @Test
    void shouldRejectBlankAdminOnEdit() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .updatedByAdminId("  ").build());
    }

    @Test
    void shouldAllowApprovingDraft() {
        NotificationTemplate draft =
                approvedTemplate().toBuilder().status(TemplateStatus.BORRADOR).build();
        NotificationTemplate approved = draft.approve(ADMIN, MOMENT);
        assertEquals(TemplateStatus.APROBADA, approved.getStatus());
        assertTrue(approved.isUsable());
        assertNotEquals(draft, approved);
    }

    @Test
    void shouldNotAllowApprovingAnAlreadyApprovedTemplate() {
        assertThrows(IllegalStateException.class, () -> approvedTemplate().approve(ADMIN, MOMENT));
    }

    @Test
    void shouldAllowDeprecatingApprovedTemplate() {
        NotificationTemplate deprecated = approvedTemplate().deprecate(ADMIN, MOMENT);
        assertEquals(TemplateStatus.DEPRECADA, deprecated.getStatus());
        assertFalse(deprecated.isUsable());
    }

    @Test
    void shouldRejectInvalidStatusTransitions() {
        NotificationTemplate draft =
                approvedTemplate().toBuilder().status(TemplateStatus.BORRADOR).build();
        assertThrows(IllegalStateException.class, () -> draft.deprecate(ADMIN, MOMENT));
        NotificationTemplate deprecated = approvedTemplate().deprecate(ADMIN, MOMENT);
        assertThrows(IllegalStateException.class, () -> deprecated.approve(ADMIN, MOMENT));
    }

    // ---- variable types (G02-T06 contract) ----

    @Test
    void variablesWithoutDeclaredTypeAreStrings() {
        NotificationTemplate template = approvedTemplate();
        assertEquals(VariableType.STRING, template.typeOf(USER));
        assertEquals(VariableType.STRING, template.typeOf("no_declarada"));
    }

    @Test
    void shouldKeepDeclaredVariableTypes() {
        NotificationTemplate template = approvedTemplate().toBuilder()
                .requiredVariables(List.of(USER, "fecha_limite"))
                .fallbackValues(Map.of("intentos", "0"))
                .variableTypes(Map.of("fecha_limite", VariableType.DATE, "intentos", VariableType.NUMBER))
                .build();
        assertEquals(VariableType.DATE, template.typeOf("fecha_limite"));
        assertEquals(VariableType.NUMBER, template.typeOf("intentos"));
        assertEquals(VariableType.STRING, template.typeOf(USER));
    }

    @Test
    void shouldRejectTypeForUndeclaredVariable() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .variableTypes(Map.of("otra_variable", VariableType.NUMBER)).build());
    }

    @Test
    void shouldRejectNullVariableType() {
        Map<String, VariableType> withNull = new java.util.HashMap<>();
        withNull.put(USER, null);
        assertThrows(NullPointerException.class, () -> approvedTemplate().toBuilder()
                .variableTypes(withNull).build());
    }

    @Test
    void createVersionKeepsTypesOfVariablesStillDeclared() {
        NotificationTemplate typed = approvedTemplate().toBuilder()
                .variableTypes(Map.of(USER, VariableType.STRING, COURSE, VariableType.NUMBER))
                .build();
        NotificationTemplate next = typed.createVersion(
                "Título", "Cuerpo {{titulo_curso}}", List.of(COURSE), Map.of(), ADMIN, MOMENT);
        assertEquals(Map.of(COURSE, VariableType.NUMBER), next.getVariableTypes());
    }

    @Test
    void createVersionWithNullDeclarationsDropsAllTypes() {
        NotificationTemplate typed = approvedTemplate().toBuilder()
                .variableTypes(Map.of(USER, VariableType.NUMBER))
                .build();
        NotificationTemplate next = typed.createVersion("Título", "Cuerpo", null, null, ADMIN, MOMENT);
        assertEquals(Map.of(), next.getVariableTypes());
        assertEquals(List.of(), next.getRequiredVariables());
        assertEquals(Map.of(), next.getFallbackValues());
    }

    @Test
    void shouldRejectNullFallbackValue() {
        Map<String, String> withNull = new java.util.HashMap<>();
        withNull.put("extra", null);
        assertThrows(NullPointerException.class, () -> approvedTemplate().toBuilder()
                .fallbackValues(withNull).build());
    }

    @Test
    void shouldRejectBlankTypedVariableName() {
        assertThrows(IllegalArgumentException.class, () -> approvedTemplate().toBuilder()
                .variableTypes(Map.of(" ", VariableType.NUMBER)).build());
    }

    @Test
    void createVersionWithExplicitTypesReplacesThem() {
        NotificationTemplate next = approvedTemplate().createVersion(
                "Título", "Cuerpo {{fecha}}", List.of("fecha"), Map.of(),
                Map.of("fecha", VariableType.DATE), ADMIN, MOMENT);
        assertEquals(VariableType.DATE, next.typeOf("fecha"));
        assertEquals(2, next.getVersion());
    }
}
