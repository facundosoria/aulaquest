package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderingPayloadValidatorTest {

    private final OrderingPayloadValidator validator = new OrderingPayloadValidator();

    private static ArrayNode arrayOf(final String... values) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final String value : values) {
            array.add(value);
        }
        return array;
    }

    private static JsonNode payloadItems(final String... values) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("items", arrayOf(values));
        return node;
    }

    private static JsonNode order(final String... values) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("order", arrayOf(values));
        return node;
    }

    @Test
    @DisplayName("supportedType is ORDERING")
    void supportedType_isOrdering() {
        assertEquals(ItemType.ORDERING, validator.supportedType());
    }

    @Test
    @DisplayName("Escenario 2 - an order using exactly the payload elements is valid")
    void validate_acceptsAnOrderUsingExactlyThePayloadElements() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y", "z"), order("z", "x", "y"));

        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Escenario 4 - an order that omits a payload element is rejected pointing at criterion.order")
    void validate_rejectsAnOrderThatOmitsAnElement() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y", "z"), order("x", "y"));

        assertEquals(List.of(new PayloadViolation("criterion.order", "item.criterion.ordering.missing_element")), violations);
    }

    @Test
    @DisplayName("An order with a repeated element is rejected")
    void validate_rejectsAnOrderWithARepeatedElement() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y", "z"), order("x", "x", "y"));

        assertTrue(violations.contains(new PayloadViolation("criterion.order", "item.criterion.ordering.duplicate_element")));
    }

    @Test
    @DisplayName("An order referencing an element outside the payload is rejected")
    void validate_rejectsAnOrderReferencingAnUnknownElement() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y"), order("x", "not-there"));

        assertTrue(violations.contains(new PayloadViolation("criterion.order", "item.criterion.ordering.unknown_element")));
    }

    @Test
    @DisplayName("Fewer than two items in the payload is rejected pointing at payload.items")
    void validate_rejectsFewerThanTwoItems() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x"), order("x"));

        assertTrue(violations.contains(new PayloadViolation("payload.items", "item.payload.ordering.items_min_size")));
    }

    @Test
    @DisplayName("Duplicate items in the payload are rejected pointing at payload.items")
    void validate_rejectsDuplicateItems() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "x", "y"), order("x", "y"));

        assertTrue(violations.contains(new PayloadViolation("payload.items", "item.payload.ordering.items_duplicated")));
    }

    @Test
    @DisplayName("Items that are objects instead of text are rejected pointing at payload.items")
    void validate_rejectsNonTextItems() {
        final ObjectNode payload = JsonNodeFactory.instance.objectNode();
        final ArrayNode itemsArray = JsonNodeFactory.instance.arrayNode();
        itemsArray.add(JsonNodeFactory.instance.objectNode().put("id", "x"));
        itemsArray.add(JsonNodeFactory.instance.objectNode().put("id", "y"));
        payload.set("items", itemsArray);

        List<PayloadViolation> violations = validator.validate(payload, order("x", "y"));

        assertTrue(violations.contains(new PayloadViolation("payload.items", "item.payload.ordering.items_must_be_text")));
    }

    @Test
    @DisplayName("HU107-CA1 · Escenario 4 - un criterion sin order se rechaza con order_required y no sigue")
    void validate_rejectsACriterionWithoutOrder() {
        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y"), JsonNodeFactory.instance.objectNode());

        assertEquals(List.of(new PayloadViolation("criterion.order", "item.criterion.ordering.order_required")), violations);
    }

    @Test
    @DisplayName("HU107-CA1 · un order que no es array se rechaza con order_required")
    void validate_rejectsAnOrderThatIsNotAnArray() {
        final ObjectNode criterion = JsonNodeFactory.instance.objectNode().put("order", "x,y");

        List<PayloadViolation> violations = validator.validate(payloadItems("x", "y"), criterion);

        assertEquals(List.of(new PayloadViolation("criterion.order", "item.criterion.ordering.order_required")), violations);
    }
}

