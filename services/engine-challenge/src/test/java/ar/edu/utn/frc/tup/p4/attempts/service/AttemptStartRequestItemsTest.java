package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** The "start without items" choice on the wire and in the reservation rules (issue #407). */
class AttemptStartRequestItemsTest {
    private static final String BASE = "{\"course_id\":\"11111111-1111-4111-8111-111111111111\","
            + "\"node_id\":\"22222222-2222-4222-8222-222222222222\",\"attempt_type\":\"NORMAL\"";

    private final ObjectMapper mapper = new ObjectMapper();

    private AttemptStartRequest read(String extra) {
        return mapper.readValue(BASE + extra + "}", AttemptStartRequest.class);
    }

    @Test
    @DisplayName("use_items false declines the items")
    void useItemsFalseDeclines() {
        AttemptStartRequest request = read(",\"use_items\":false");

        assertThat(request.useItems()).isFalse();
        assertThat(request.declinesItems()).isTrue();
    }

    @Test
    @DisplayName("Without use_items nothing changes")
    void absentKeepsTheItems() {
        AttemptStartRequest request = read("");

        assertThat(request.useItems()).isNull();
        assertThat(request.declinesItems()).isFalse();
    }

    @Test
    @DisplayName("use_items true keeps the items")
    void useItemsTrueKeeps() {
        assertThat(read(",\"use_items\":true").declinesItems()).isFalse();
    }

    @Test
    @DisplayName("use_items null keeps the items")
    void useItemsNullKeeps() {
        assertThat(read(",\"use_items\":null").declinesItems()).isFalse();
    }

    @Test
    @DisplayName("The camelCase name is not part of the wire contract")
    void camelCaseIsNotRead() {
        AttemptStartRequest request = mapper.readValue(BASE + ",\"useItems\":false}", AttemptStartRequest.class);

        assertThat(request.declinesItems()).isFalse();
    }

    @Test
    @DisplayName("The older constructors keep the default choice")
    void olderConstructorsKeepTheDefault() {
        AttemptStartRequest withoutHint = new AttemptStartRequest(null, null, null);
        AttemptStartRequest withHint = new AttemptStartRequest(null, null, null, Boolean.TRUE);

        assertThat(withoutHint.declinesItems()).isFalse();
        assertThat(withHint.declinesItems()).isFalse();
        assertThat(withHint.isMandatory()).isTrue();
    }

    @Test
    @DisplayName("A declined attempt asks Accounting for no items, whatever the version allows")
    void declinedAttemptDisablesTheItems() {
        AttemptEntity declined = AttemptEntity.builder().itemsDeclined(true).build();

        ItemReservationPolicy policy = NodeItemPolicyRules.itemPolicy(ItemReservationPolicy.unrestricted(), declined, true);

        assertThat(policy.itemsAllowed()).isFalse();
        assertThat(policy.allowedEffects()).isEmpty();
        assertThat(policy.permitsCount(0)).isTrue();
        assertThat(policy.permitsCount(1)).isFalse();
    }

    @Test
    @DisplayName("Declining also wins over a node list that allows items")
    void declinedWinsOverTheNodeList() {
        AttemptEntity declined = AttemptEntity.builder().itemsDeclined(true)
                .nodeAllowedItemTypes("SHIELD,BOOST_XP").build();

        ItemReservationPolicy policy = NodeItemPolicyRules.itemPolicy(
                new ItemReservationPolicy(true, List.of("SHIELD", "BOOST_XP"), 3), declined, true);

        assertThat(policy.itemsAllowed()).isFalse();
    }

    @Test
    @DisplayName("An attempt that did not decline keeps the version rules")
    void notDeclinedKeepsTheVersionRules() {
        AttemptEntity kept = AttemptEntity.builder().itemsDeclined(false).build();
        ItemReservationPolicy version = new ItemReservationPolicy(true, List.of("SHIELD"), 2);

        assertThat(NodeItemPolicyRules.itemPolicy(version, kept, true)).isEqualTo(version);
    }

    @Test
    @DisplayName("A new attempt does not decline by default")
    void newAttemptDoesNotDecline() {
        assertThat(AttemptEntity.builder().build().getItemsDeclined()).isFalse();
        assertThat(new AttemptEntity().getItemsDeclined()).isFalse();
    }
}
