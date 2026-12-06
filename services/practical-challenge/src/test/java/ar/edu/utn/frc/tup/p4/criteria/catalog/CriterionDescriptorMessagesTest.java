package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class CriterionDescriptorMessagesTest {

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    @Test
    void everyCatalogCriterionAndEveryDimensionHasNonBlankNameDescriptionAndGuidanceInEsEnPt() {
        Set<String> catalogIds = catalog.descriptors().stream()
                .map(CriterionDescriptor::id)
                .collect(Collectors.toSet());
        assertThat(catalogIds).containsExactlyInAnyOrderElementsOf(CriterionDescriptorMessages.CRITERION_IDS);

        for (String language : List.of("es", "en", "pt")) {
            for (String criterionId : CriterionDescriptorMessages.CRITERION_IDS) {
                var localized = CriterionDescriptorMessages.findDeterministic(criterionId, language);
                assertThat(localized).as("criterion %s in %s", criterionId, language).isPresent();
                assertThat(localized.get().label()).isNotBlank();
                assertThat(localized.get().description()).isNotBlank();
                assertThat(localized.get().scoringGuidance()).isNotBlank();
            }
            for (String dimensionId : CriterionDescriptorMessages.DIMENSION_IDS) {
                var localized = CriterionDescriptorMessages.findDeterministic(dimensionId, language);
                assertThat(localized).as("dimension %s in %s", dimensionId, language).isPresent();
                assertThat(localized.get().label()).isNotBlank();
                assertThat(localized.get().description()).isNotBlank();
                assertThat(localized.get().scoringGuidance()).isNotBlank();
            }
        }
    }

    @Test
    void thePendingFeedbackExistsInEsEnPtAndFallsBackToSpanish() {
        for (String language : List.of("es", "en", "pt")) {
            assertThat(CriterionDescriptorMessages.pendingFeedback(language)).as(language).isNotBlank();
        }
        assertThat(CriterionDescriptorMessages.pendingFeedback("en")).startsWith("The AI is still grading");
        assertThat(CriterionDescriptorMessages.pendingFeedback("pt-BR")).startsWith("A IA ainda");
        assertThat(CriterionDescriptorMessages.pendingFeedback(null)).startsWith("La IA todav");
        assertThat(CriterionDescriptorMessages.pendingFeedback("fr")).isEqualTo(CriterionDescriptorMessages.pendingFeedback("es"));
    }

    @Test
    void spanishCatalogDescriptorsRetainExactSpanishTexts() {
        var shortFunctions = catalog.find("short_functions").orElseThrow().descriptor();
        assertThat(shortFunctions.name()).isEqualTo("Funciones cortas y simples");
        assertThat(shortFunctions.description()).startsWith("Cada función (método o constructor) tiene que ser corta");

        var projectStructure = catalog.find("project_structure").orElseThrow().descriptor();
        assertThat(projectStructure.name()).isEqualTo("Estructura del proyecto");
        assertThat(projectStructure.description()).startsWith("Revisa que el proyecto entregado tenga los archivos");
    }

    @Test
    void normalizesAcceptLanguageTagsAndFallsBackToSpanish() {
        assertThat(CriterionDescriptorMessages.name("short_functions", "en-US")).isEqualTo("Short and simple functions");
        assertThat(CriterionDescriptorMessages.name("short_functions", "pt-BR")).isEqualTo("Funções curtas e simples");
        assertThat(CriterionDescriptorMessages.name("short_functions", "es-AR")).isEqualTo("Funciones cortas y simples");
        assertThat(CriterionDescriptorMessages.name("short_functions", "fr-FR")).isEqualTo("Funciones cortas y simples");
    }

    @Test
    void anItemIsLocalizedThroughItsRefIdThenItsItemIdAndFinallyItsSpanishLabel() {
        assertThat(CriterionDescriptorMessages.findDeterministic("short_functions", "x", "y", "pt"))
                .hasValueSatisfying(value -> assertThat(value.label())
                        .isEqualTo(CriterionDescriptorMessages.name("short_functions", "pt")));
        assertThat(CriterionDescriptorMessages.findDeterministic(null, "clear_naming", "y", "en"))
                .hasValueSatisfying(value -> assertThat(value.label())
                        .isEqualTo(CriterionDescriptorMessages.name("clear_naming", "en")));
        assertThat(CriterionDescriptorMessages.findDeterministic("custom_ref", "custom_item",
                CriterionDescriptorMessages.name("no_dead_code", "es"), "en"))
                .hasValueSatisfying(value -> assertThat(value.scoringGuidance())
                        .isEqualTo(CriterionDescriptorMessages.scoringGuidance("no_dead_code", "en")));
        assertThat(CriterionDescriptorMessages.findDeterministic("custom_ref", "custom_item", "Custom", "en"))
                .isEmpty();
        assertThat(CriterionDescriptorMessages.findDeterministic(null, null, null, null)).isEmpty();
    }
}
