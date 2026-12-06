package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link ItemConfirmedPayloadDto} (US-5193 T05, US-7697 T01 DEC-020 mechanics).
 */
class ItemConfirmedPayloadDtoTest {

    private static final String ORDER_REF = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final Long AGGREGATE_ORDER_ID = 42L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static ItemConfirmedPayloadDto.ItemConfirmedPayloadDtoBuilder shield() {
        return ItemConfirmedPayloadDto.builder()
                .studentId("usr-student-001")
                .courseId("COURSE_PROG4_2026")
                .orderId(ORDER_REF)
                .catalogItemId("ITEM-PLACEHOLDER-1")
                .itemName("Escudo")
                .itemType(ItemType.SHIELD)
                .effect("ABSORB_FAILURE")
                .maxCharges(3)
                .applicableChallengeScope(ChallengeApplicability.PRACTICAL_ONLY)
                .aggregateOrderId(AGGREGATE_ORDER_ID);
    }

    @Test
    @DisplayName("Given valid fields, when record is built, then accessors round-trip each value")
    void roundTripsEveryField() {
        ItemConfirmedPayloadDto payload = shield().build();

        assertThat(payload.studentId()).isEqualTo("usr-student-001");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.orderId()).isEqualTo(ORDER_REF);
        assertThat(payload.catalogItemId()).isEqualTo("ITEM-PLACEHOLDER-1");
        assertThat(payload.itemName()).isEqualTo("Escudo");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.aggregateOrderId()).isEqualTo(AGGREGATE_ORDER_ID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("studentId null or blank throws exception")
    void invalidStudentId_throwsException(String studentId) {
        assertThatThrownBy(() -> shield().studentId(studentId).build())
                .isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("courseId null or blank throws exception")
    void invalidCourseId_throwsException(String courseId) {
        assertThatThrownBy(() -> shield().courseId(courseId).build())
                .isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "c73e1c66-419b-4b21-b0db-6e65b7f1165d0"})
    @DisplayName("orderId null, blank or longer than 36 characters throws exception")
    void invalidOrderId_throwsException(String orderId) {
        assertThatThrownBy(() -> shield().orderId(orderId).build())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("orderId");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("catalogItemId null or blank throws exception")
    void invalidCatalogItemId_throwsException(String catalogItemId) {
        assertThatThrownBy(() -> shield().catalogItemId(catalogItemId).build())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("catalogItemId");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("itemName null or blank throws exception")
    void invalidItemName_throwsException(String itemName) {
        assertThatThrownBy(() -> shield().itemName(itemName).build())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("itemName");
    }

    @Test
    @DisplayName("itemType null throws exception")
    void nullItemType_throwsException() {
        assertThatThrownBy(() -> shield().itemType(null).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("itemType");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    @DisplayName("effect null or blank throws exception")
    void invalidEffect_throwsException(String effect) {
        assertThatThrownBy(() -> shield().effect(effect).build())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("effect");
    }

    @Test
    @DisplayName("Serialization outputs the 12 wire fields in order, explicit nulls included, never aggregateOrderId")
    void serialization_respectsJsonPropertyOrder_withExplicitNulls() throws Exception {
        String json = objectMapper.writeValueAsString(shield().build());

        assertThat(json).isEqualTo(
                "{\"student_id\":\"usr-student-001\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"order_id\":\"" + ORDER_REF + "\",\"catalog_item_id\":\"ITEM-PLACEHOLDER-1\","
                        + "\"item_name\":\"Escudo\",\"item_type\":\"SHIELD\",\"effect\":\"ABSORB_FAILURE\","
                        + "\"max_charges\":3,\"applicable_challenge_scope\":\"PRACTICAL_ONLY\","
                        + "\"usable_in_exams\":false,"
                        + "\"multiplier\":null,\"duration_minutes\":null,\"consumption_rule\":null}");
    }

    @Test
    @DisplayName("US-13382 T04: the icon travels last, as icon_shape and icon_variant, when set")
    void serialization_appendsIcon_whenSet() throws Exception {
        String json = objectMapper.writeValueAsString(shield().iconShape(3).iconVariant("amber").build());

        assertThat(json).endsWith("\"consumption_rule\":null,\"icon_shape\":3,\"icon_variant\":\"amber\"}");
    }

    @Test
    @DisplayName("US-13382 T04: a null icon is absent from the JSON, never an explicit null")
    void serialization_omitsIcon_whenNull() throws Exception {
        String json = objectMapper.writeValueAsString(shield().iconShape(null).iconVariant(null).build());

        assertThat(json).doesNotContain("icon_shape").doesNotContain("icon_variant");
    }

    @Test
    @DisplayName("US-13382 T04: deserialization reads the icon when present")
    void deserialization_readsIcon() throws Exception {
        String json = objectMapper.writeValueAsString(shield().iconShape(2).iconVariant("emerald").build());

        ItemConfirmedPayloadDto payload = objectMapper.readValue(json, ItemConfirmedPayloadDto.class);

        assertThat(payload.iconShape()).isEqualTo(2);
        assertThat(payload.iconVariant()).isEqualTo("emerald");
    }

    @Test
    @DisplayName("Deserialization parses the 12 wire fields into a record instance")
    void deserialization_populatesRecord() throws Exception {
        String json = "{\"student_id\":\"usr-student-001\",\"course_id\":\"COURSE_PROG4_2026\","
                + "\"order_id\":\"" + ORDER_REF + "\",\"catalog_item_id\":\"ITEM-PLACEHOLDER-1\","
                + "\"item_name\":\"Boost XP\",\"item_type\":\"BOOST_XP\",\"effect\":\"BOOST_XP\","
                + "\"max_charges\":2,\"applicable_challenge_scope\":null,\"usable_in_exams\":true,\"multiplier\":1.5,"
                + "\"duration_minutes\":null,\"consumption_rule\":\"CONSUME_ON_PASS_ONLY\"}";

        ItemConfirmedPayloadDto payload = objectMapper.readValue(json, ItemConfirmedPayloadDto.class);

        assertThat(payload.studentId()).isEqualTo("usr-student-001");
        assertThat(payload.orderId()).isEqualTo(ORDER_REF);
        assertThat(payload.itemType()).isEqualTo(ItemType.BOOST_XP);
        assertThat(payload.maxCharges()).isEqualTo(2);
        assertThat(payload.applicableChallengeScope()).isNull();
        assertThat(payload.multiplier()).isEqualByComparingTo(new BigDecimal("1.5"));
        assertThat(payload.durationMinutes()).isNull();
        assertThat(payload.consumptionRule()).isEqualTo(ConsumptionRule.CONSUME_ON_PASS_ONLY);
        assertThat(payload.aggregateOrderId()).isNull();
        assertThat(payload.iconShape()).isNull();
        assertThat(payload.iconVariant()).isNull();
    }

    @Test
    @DisplayName("The outbox aggregate id is the internal order id")
    void aggregateOrderIdIsInternalId() {
        OrderScopedPayload payload = shield().build();

        assertThat(payload.aggregateOrderId()).isEqualTo(AGGREGATE_ORDER_ID);
    }

    @Test
    @DisplayName("effectCodeFor maps all ItemType values accurately")
    void effectCodeFor_mapsItemTypes() {
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(ItemType.SHIELD)).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(ItemType.BOOST_XP)).isEqualTo("BOOST_XP");
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(ItemType.BOOST_COINS)).isEqualTo("BOOST_COINS");
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(ItemType.LIFE)).isEqualTo("EXTRA_LIFE");
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(ItemType.AI_CREDITS)).isNull();
        assertThat(ItemConfirmedPayloadDto.effectCodeFor(null)).isNull();
    }
}
