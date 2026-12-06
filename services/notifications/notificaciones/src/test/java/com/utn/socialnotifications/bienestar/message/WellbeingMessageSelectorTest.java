package com.utn.socialnotifications.bienestar.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.engine.WeakestComponent;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageSent;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageSentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageTemplateRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingMessageSelectorTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant SHOWN_AT = Instant.parse("2026-10-17T10:00:00Z");

    private WellbeingMessageTemplateRepository templates;
    private WellbeingMessageSentRepository sent;
    private WellbeingMessageSelector selector;

    @BeforeEach
    void setUp() {
        templates = mock(WellbeingMessageTemplateRepository.class);
        sent = mock(WellbeingMessageSentRepository.class);
        selector = new WellbeingMessageSelector(templates, sent, new ObjectMapper());
    }

    @Test
    void prefersTheWeakestComponentKeyAndFallsBackToGeneral() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.XP"))
                .thenReturn(List.of(template("NEUTRO.XP", 1, "Mejorá tu XP en {curso}", "[]")));
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(template("NEUTRO.GENERAL", 1, "Seguí así en {curso}", "[]")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of());

        Optional<SelectedMessage> selected = selector.select(
                context(WeakestComponent.XP, Map.of("curso", "Matemática")), params());

        assertTrue(selected.isPresent());
        assertEquals("NEUTRO.XP", selected.get().templateKey());
        assertEquals("Mejorá tu XP en Matemática", selected.get().text());
    }

    @Test
    void usesGeneralWhenTheSpecificKeyHasNoVariants() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.XP"))
                .thenReturn(List.of());
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(template("NEUTRO.GENERAL", 1, "Seguí así", "[]")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of());

        Optional<SelectedMessage> selected = selector.select(
                context(WeakestComponent.XP, Map.of("curso", "Matemática")), params());

        assertEquals("NEUTRO.GENERAL", selected.orElseThrow().templateKey());
    }

    @Test
    void discardsVariantsWhoseConditionDoesNotHold() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(
                        template("NEUTRO.GENERAL", 1, "Promoción", "[\"promocion_aplica\"]"),
                        template("NEUTRO.GENERAL", 2, "Sin promoción", "[]")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of());

        Optional<SelectedMessage> selected = selector.select(generalContext(), params());

        assertEquals(2, selected.orElseThrow().variant());
    }

    @Test
    void discardsVariantsWithUnknownOrCorruptedConditions() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(
                        template("NEUTRO.GENERAL", 1, "Desconocido", "[\"no_existe\"]"),
                        template("NEUTRO.GENERAL", 2, "Roto", "not-json")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of());

        assertTrue(selector.select(generalContext(), params()).isEmpty());
    }

    @Test
    void discardsVariantsWithUnresolvedMarkers() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(
                        template("NEUTRO.GENERAL", 1, "Te faltan {n} puntos"),
                        template("NEUTRO.GENERAL", 2, "Seguí así en {curso}")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of());

        Optional<SelectedMessage> selected = selector.select(generalContext(), params());

        assertEquals(2, selected.orElseThrow().variant());
        assertEquals("Seguí así en Matemática", selected.get().text());
    }

    @Test
    void rotatesAwayFromTheLastShownVariants() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(
                        template("NEUTRO.GENERAL", 1, "Variante uno"),
                        template("NEUTRO.GENERAL", 2, "Variante dos")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(STUDENT, COURSE,
                "NEUTRO.GENERAL", org.springframework.data.domain.PageRequest.of(0, 2)))
                .thenReturn(List.of(new WellbeingMessageSent(STUDENT, COURSE, "NEUTRO.GENERAL", 1, SHOWN_AT)));

        Optional<SelectedMessage> selected = selector.select(generalContext(), params());

        assertEquals(2, selected.orElseThrow().variant());
    }

    @Test
    void fallsBackToTheLeastRecentlyShownWhenAllWereShown() {
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.GENERAL"))
                .thenReturn(List.of(
                        template("NEUTRO.GENERAL", 1, "Variante uno"),
                        template("NEUTRO.GENERAL", 2, "Variante dos")));
        when(sent.findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(any(), any(), any(), any()))
                .thenReturn(List.of(
                        new WellbeingMessageSent(STUDENT, COURSE, "NEUTRO.GENERAL", 2, SHOWN_AT),
                        new WellbeingMessageSent(STUDENT, COURSE, "NEUTRO.GENERAL", 1,
                                SHOWN_AT.minusSeconds(3600))));

        Optional<SelectedMessage> selected = selector.select(generalContext(), params());

        assertEquals(1, selected.orElseThrow().variant());
    }

    @Test
    void recordShownStoresTheChosenVariant() {
        SelectedMessage message = new SelectedMessage("NEUTRO.GENERAL", 1, "Seguí así");

        selector.recordShown(generalContext(), message, SHOWN_AT);

        verify(sent).save(any(WellbeingMessageSent.class));
    }

    private static WellbeingMessageTemplate template(final String key, final int variant, final String body) {
        return template(key, variant, body, "[]");
    }

    private static WellbeingMessageTemplate template(final String key, final int variant, final String body,
                                                     final String requires) {
        return new WellbeingMessageTemplate(key, variant, body, requires, true);
    }

    private static MessageContext generalContext() {
        return context(null, Map.of("curso", "Matemática"));
    }

    private static MessageContext context(final WeakestComponent weakest, final Map<String, String> placeholders) {
        return new MessageContext(STUDENT, COURSE, WellbeingState.NEUTRO, weakest, placeholders,
                false, false, true, false, false);
    }

    private static WellbeingParams params() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }
}
