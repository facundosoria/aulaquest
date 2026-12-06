package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.configs.ItemLimits;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.validation.impl.MultipleChoicePayloadValidator;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * No usa {@code Validation.buildDefaultValidatorFactory()} porque este
 * validador se instancia por inyeccion de constructor (recibe
 * {@code List<PayloadValidator>}) y no tiene constructor vacio: el proveedor
 * por defecto de Bean Validation no sabe construirlo. En produccion lo
 * instancia Spring; ese camino ya lo ejercita
 * {@code ItemControllerTest} de punta a punta con MockMvc.
 *
 * <p>Arma el validador con el constructor de test (subconjunto, sin el
 * fail-fast de completitud): este test solo ejercita opcion multiple, y la
 * completitud de los ocho tipos ya la prueba {@code ItemControllerTest} con
 * el contexto real de Spring.</p>
 */
class ItemPayloadConsistentValidatorTest {

    private final ItemPayloadConsistentValidator validator =
            new ItemPayloadConsistentValidator(List.of(new MultipleChoicePayloadValidator()), false, new ItemLimits(10000, 262144));

    private static ObjectNode multipleChoicePayload(final String... options) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String option : options) {
            array.add(option);
        }
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("options", array);
        return node;
    }

    private static ObjectNode correctIndex(final int index) {
        return JsonNodeFactory.instance.objectNode().put("correct_index", index);
    }

    @Test
    @DisplayName("API-01: el limite configurable suma payload y criterion serializados")
    void rejectsTheCombinedSerializedSize() {
        final ItemRequestDto request = ItemRequestDto.builder().statement("Consigna").type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b")).criterion(correctIndex(0)).build();
        final int total = request.getPayload().toString().length() + request.getCriterion().toString().length();
        final ItemPayloadConsistentValidator exact = new ItemPayloadConsistentValidator(
                List.of(new MultipleChoicePayloadValidator()), false, new ItemLimits(100, total));
        assertTrue(exact.isValid(request, mock(ConstraintValidatorContext.class)));
        final ItemPayloadConsistentValidator tooSmall = new ItemPayloadConsistentValidator(
                List.of(new MultipleChoicePayloadValidator()), false, new ItemLimits(100, total - 1));
        final ConstraintValidatorContext context = mock(ConstraintValidatorContext.class, RETURNS_DEEP_STUBS);
        assertFalse(tooSmall.isValid(request, context));
        verify(context).buildConstraintViolationWithTemplate("item.payload_and_criterion.too_large");
    }

    @Test
    @DisplayName("API-01 (revision PR #187): el enunciado se mide en code points, como @CodePointLength")
    void measuresTheStatementInCodePoints() {
        // Cinco emojis: diez unidades UTF-16 pero cinco caracteres.
        final String statement = "\uD83D\uDE00".repeat(5);
        final ItemRequestDto request = ItemRequestDto.builder().statement(statement).type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b")).criterion(correctIndex(0)).build();
        final ItemPayloadConsistentValidator fiveChars = new ItemPayloadConsistentValidator(
                List.of(new MultipleChoicePayloadValidator()), false, new ItemLimits(5, 262144));
        assertTrue(fiveChars.isValid(request, mock(ConstraintValidatorContext.class)));
        final ItemPayloadConsistentValidator fourChars = new ItemPayloadConsistentValidator(
                List.of(new MultipleChoicePayloadValidator()), false, new ItemLimits(4, 262144));
        final ConstraintValidatorContext context = mock(ConstraintValidatorContext.class, RETURNS_DEEP_STUBS);
        assertFalse(fourChars.isValid(request, context));
        verify(context).buildConstraintViolationWithTemplate("item.statement.too_long");
    }

    @Test
    @DisplayName("Fails to build if some ItemType has no registered PayloadValidator")
    void constructor_throwsIfAnItemTypeHasNoValidator() {
        assertThrows(IllegalStateException.class,
                () -> new ItemPayloadConsistentValidator(List.of(new MultipleChoicePayloadValidator()), new ItemLimits(10000, 262144)));
    }

    @Test
    @DisplayName("A consistent multiple choice request is valid")
    void isValid_acceptsAConsistentRequest() {
        ItemRequestDto request = ItemRequestDto.builder()
                .statement("2 + 2?")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("3", "4"))
                .criterion(correctIndex(1))
                .build();

        assertTrue(validator.isValid(request, mock(ConstraintValidatorContext.class)));
    }

    @Test
    @DisplayName("Escenario 3 - a single option reports the exact field and the i18n key")
    void isValid_reportsTheExactFieldAndKey_forASingleOption() {
        ItemRequestDto request = ItemRequestDto.builder()
                .statement("Only one option?")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a"))
                .criterion(correctIndex(0))
                .build();

        ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);
        ConstraintValidatorContext.ConstraintViolationBuilder builder =
                mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);
        ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext node =
                mock(ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext.class);
        when(context.buildConstraintViolationWithTemplate(anyString())).thenReturn(builder);
        when(builder.addPropertyNode(anyString())).thenReturn(node);
        when(node.addPropertyNode(anyString())).thenReturn(node);

        boolean result = validator.isValid(request, context);

        assertFalse(result);
        verify(context).disableDefaultConstraintViolation();
        verify(context).buildConstraintViolationWithTemplate("item.payload.multiple_choice.options_min_size");
        verify(builder).addPropertyNode("payload");
        verify(node).addPropertyNode("options");
        verify(node).addConstraintViolation();
    }

    @Test
    @DisplayName("A request missing type, payload or criterion is left for @NotNull to reject")
    void isValid_skipsWhenTypePayloadOrCriterionIsMissing() {
        ItemRequestDto request = ItemRequestDto.builder().statement("...").build();

        assertTrue(validator.isValid(request, mock(ConstraintValidatorContext.class)));
    }
}

