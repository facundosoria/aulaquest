package com.utn.socialnotifications.bienestar.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageTemplateRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingFeedbackComposerTest {

    private static final int GOOD_MIN = 80;

    private static final String ADVANCE_PRAISE =
            "¡Excelente ritmo de avance! Estás completando los desafíos obligatorios al día y "
                    + "respetando la ruta de aprendizaje.";

    private static final String ADVANCE_WITH_OPTIONALS =
            "Tenés desafíos obligatorios pendientes y opcionales acumulados. Te sugerimos pausar "
                    + "los opcionales y concentrarte en completar los obligatorios de la sección actual.";

    private static final String ADVANCE_WITHOUT_OPTIONALS =
            "Tenés desafíos obligatorios pendientes. Te sugerimos concentrarte en completar "
                    + "los obligatorios de la sección actual.";

    private static final String XP_IMPROVE =
            "Tu experiencia reciente está por debajo del ritmo del curso. "
                    + "Intentá sumar más puntos resolviendo desafíos.";

    private static final String LIVES_PRAISE =
            "¡Impecable consistencia! Demostrás mucha disciplina ingresando regularmente "
                    + "y conservando tus vidas a salvo.";

    private static final String LIVES_IMPROVE =
            "Tus vidas están al límite. Recordá usar el desafío de recuperación para volver al ruedo.";

    private static final String CONSTANCY_IMPROVE =
            "Registramos baja actividad en las últimas semanas. "
                    + "Ingresá de forma regular para mantener activa tu racha.";

    private static final String AI_IMPROVE =
            "Tus últimas interacciones con el tutor de IA no fueron del todo óptimas. "
                    + "Recordá contar qué intentaste antes de pedir ayuda.";

    private WellbeingFeedbackComposer composer;

    @BeforeEach
    void setUp() {
        WellbeingMessageTemplateRepository templates = mock(WellbeingMessageTemplateRepository.class);
        when(templates.findByTemplateKeyAndActiveTrueOrderByVariantAsc(anyString()))
                .thenAnswer(invocation -> bank(invocation.getArgument(0)));
        composer = new WellbeingFeedbackComposer(templates, new ObjectMapper());
    }

    @Test
    void splitsEachRawNoteAtTheThresholdAndKeepsTheFixedOrder() throws Exception {
        List<WellbeingComponentView> components = List.of(
                component("IA", 50.0, Map.of()),
                component("VIDAS_CONSTANCIA", 90.0, Map.of("nota_vidas", 95.0, "nota_constancia", 85.0)),
                component("XP", 45.0, Map.of()),
                component("AVANCE", 85.0, Map.of()));

        WellbeingFeedback feedback = composer.compose(components, false, GOOD_MIN);

        assertEquals(List.of("avance", "vidas_constancia"), metrics(feedback.loQueEstaBien()));
        assertEquals(ADVANCE_PRAISE, feedback.loQueEstaBien().get(0).texto());
        assertNull(feedback.loQueEstaBien().get(0).accion());
        assertEquals(LIVES_PRAISE, feedback.loQueEstaBien().get(1).texto());
        assertEquals(List.of("xp", "ia"), metrics(feedback.aMejorar()));
        assertEquals(XP_IMPROVE, feedback.aMejorar().get(0).texto());
        assertEquals("ir_a_desafios", feedback.aMejorar().get(0).accion().tipo());
        assertEquals("Ver Desafíos Disponibles", feedback.aMejorar().get(0).accion().etiqueta());
        assertEquals(AI_IMPROVE, feedback.aMejorar().get(1).texto());
        assertEquals("ir_al_tutor", feedback.aMejorar().get(1).accion().tipo());
        assertEquals("Abrir Tutor de IA", feedback.aMejorar().get(1).accion().etiqueta());

        ObjectMapper json = new ObjectMapper();
        json.setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        String body = json.writeValueAsString(feedback);
        assertTrue(body.contains("\"lo_que_esta_bien\""));
        assertTrue(body.contains("\"a_mejorar\""));
        assertTrue(body.contains("\"ir_a_desafios\""));
    }

    @Test
    void eightyIsPraiseAndAMissingNoteIsLeftOut() {
        List<WellbeingComponentView> components = List.of(
                component("AVANCE", 80.0, Map.of()),
                component("XP", 79.9, Map.of()),
                new WellbeingComponentView("IA", new BigDecimal("0.200"), null, null, true, Map.of()));

        WellbeingFeedback feedback = composer.compose(components, false, GOOD_MIN);

        assertEquals(List.of("avance"), metrics(feedback.loQueEstaBien()));
        assertEquals(List.of("xp"), metrics(feedback.aMejorar()));
    }

    @Test
    void aCustomThresholdReplacesTheDefaultCut() {
        WellbeingFeedback feedback = composer.compose(
                List.of(component("AVANCE", 80.0, Map.of())), false, 85);

        assertTrue(feedback.loQueEstaBien().isEmpty());
        assertEquals(List.of("avance"), metrics(feedback.aMejorar()));
    }

    @Test
    void advanceMentionsOptionalsOnlyWhenTheyAreAvailable() {
        WellbeingComponentView advance = component("AVANCE", 40.0, Map.of());

        WellbeingFeedback withOptionals = composer.compose(List.of(advance), true, GOOD_MIN);
        WellbeingFeedback withoutOptionals = composer.compose(List.of(advance), false, GOOD_MIN);

        assertEquals(ADVANCE_WITH_OPTIONALS, withOptionals.aMejorar().get(0).texto());
        assertEquals(ADVANCE_WITHOUT_OPTIONALS, withoutOptionals.aMejorar().get(0).texto());
        assertEquals("ir_a_desafios", withoutOptionals.aMejorar().get(0).accion().tipo());
    }

    @Test
    void aLowLivesAndConstancyNoteUsesTheWeakerHalf() {
        WellbeingComponentView lives = component("VIDAS_CONSTANCIA", 55.0,
                Map.of("nota_vidas", 40.0, "nota_constancia", 70.0));
        WellbeingComponentView constancy = component("VIDAS_CONSTANCIA", 55.0,
                Map.of("nota_vidas", 80.0, "nota_constancia", 30.0));
        WellbeingComponentView tied = component("VIDAS_CONSTANCIA", 50.0,
                Map.of("nota_vidas", 50.0, "nota_constancia", 50.0));

        WellbeingComponentView onlyConstancy = component("VIDAS_CONSTANCIA", 40.0,
                Map.of("nota_constancia", 40.0));

        assertEquals(LIVES_IMPROVE, composer.compose(List.of(lives), false, GOOD_MIN).aMejorar().get(0).texto());
        assertEquals(CONSTANCY_IMPROVE,
                composer.compose(List.of(constancy), false, GOOD_MIN).aMejorar().get(0).texto());
        assertEquals(LIVES_IMPROVE, composer.compose(List.of(tied), false, GOOD_MIN).aMejorar().get(0).texto());
        assertEquals(CONSTANCY_IMPROVE,
                composer.compose(List.of(onlyConstancy), false, GOOD_MIN).aMejorar().get(0).texto());
    }

    @Test
    void aGoodCombinedNotePraisesEvenWhenOneHalfIsLow() {
        WellbeingComponentView mixed = component("VIDAS_CONSTANCIA", 85.0,
                Map.of("nota_vidas", 90.0, "nota_constancia", 60.0));

        WellbeingFeedback feedback = composer.compose(List.of(mixed), false, GOOD_MIN);

        assertEquals(List.of("vidas_constancia"), metrics(feedback.loQueEstaBien()));
        assertEquals(LIVES_PRAISE, feedback.loQueEstaBien().get(0).texto());
        assertTrue(feedback.aMejorar().isEmpty());
    }

    private static List<String> metrics(final List<WellbeingFeedbackItem> items) {
        return items.stream().map(WellbeingFeedbackItem::metrica).toList();
    }

    private static WellbeingComponentView component(final String key, final double note,
                                                    final Map<String, Object> detail) {
        return new WellbeingComponentView(key, new BigDecimal("0.300"), note,
                new BigDecimal("10.0"), false, detail);
    }

    private static List<WellbeingMessageTemplate> bank(final String key) {
        return switch (key) {
            case "BIEN.AVANCE" -> List.of(praise("BIEN.AVANCE", ADVANCE_PRAISE));
            case "MAL.AVANCE" -> List.of(
                    suggestion("MAL.AVANCE", 1, ADVANCE_WITH_OPTIONALS, "[\"hay_opcionales\"]",
                            "ir_a_desafios", "Ver Desafíos Disponibles"),
                    suggestion("MAL.AVANCE", 2, ADVANCE_WITHOUT_OPTIONALS, "[]",
                            "ir_a_desafios", "Ver Desafíos Disponibles"));
            case "BIEN.XP" -> List.of(praise("BIEN.XP", "¡Muy bien en XP!"));
            case "MAL.XP" -> List.of(suggestion("MAL.XP", 1, XP_IMPROVE, "[]",
                    "ir_a_desafios", "Ver Desafíos Disponibles"));
            case "BIEN.VIDAS_CONSTANCIA" -> List.of(praise("BIEN.VIDAS_CONSTANCIA", LIVES_PRAISE));
            case "MAL.VIDAS" -> List.of(suggestion("MAL.VIDAS", 1, LIVES_IMPROVE, "[]",
                    "ir_a_desafios", "Ver Desafíos Disponibles"));
            case "MAL.CONSTANCIA" -> List.of(suggestion("MAL.CONSTANCIA", 1, CONSTANCY_IMPROVE, "[]",
                    "ir_a_desafios", "Ver Desafíos Disponibles"));
            case "BIEN.IA" -> List.of(praise("BIEN.IA", "¡Excelente manejo del tutor de IA!"));
            case "MAL.IA" -> List.of(suggestion("MAL.IA", 1, AI_IMPROVE, "[]",
                    "ir_al_tutor", "Abrir Tutor de IA"));
            default -> List.of();
        };
    }

    private static WellbeingMessageTemplate praise(final String key, final String body) {
        return new WellbeingMessageTemplate(key, 1, body, "[]", true, null, null);
    }

    private static WellbeingMessageTemplate suggestion(final String key, final int variant, final String body,
                                                       final String requires, final String action,
                                                       final String label) {
        return new WellbeingMessageTemplate(key, variant, body, requires, true, action, label);
    }
}
