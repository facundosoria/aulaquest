package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MarketPermissions: the 22 market.* codes of the identity adoption plan, and no other")
class MarketPermissionsTest {

    /**
     * Section 6 of docs/identity-adoption-plan.md, in its order, then the codes added once the roles of the
     * bids, the staff auction reads, the chests (questions 17, 19 and 20) and the settlement recovery
     * were known.
     */
    private static final List<String> PLAN = List.of(
            "market.store.read", "market.offer.read",
            "market.catalog-management.read", "market.offer.write",
            "market.template.read", "market.order.purchase", "market.order.read", "market.order.cancel",
            "market.order.stream", "market.auction.read", "market.auction.write", "market.goal.read",
            "market.goal-contributors.read", "market.goal.write", "market.goal.contribute", "market.sales.read",
            "market.platform-sales.read",
            "market.auction.bid", "market.auction-management.read", "market.chest.read", "market.chest.write",
            "market.auction-settlement.write");

    @Test
    @DisplayName("ALL is exactly the 22 codes of the plan")
    void allIsThePlan() {
        assertThat(MarketPermissions.ALL).containsExactlyElementsOf(PLAN).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("Every code is segment.entity.action in lowercase, as the starter validates at startup")
    void everyCodeIsWellFormed() {
        Pattern code = Pattern.compile("[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*");
        assertThat(MarketPermissions.ALL).allSatisfy(c -> assertThat(c).matches(code).startsWith("market."));
    }

    @Test
    @DisplayName("Every string constant is in ALL (a constant cannot be declared and forgotten)")
    void everyConstantIsListed() {
        List<String> declared = Arrays.stream(MarketPermissions.class.getFields())
                .filter(f -> Modifier.isStatic(f.getModifiers()) && f.getType() == String.class)
                .map(f -> {
                    try {
                        return (String) f.get(null);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                }).toList();
        assertThat(new HashSet<>(declared)).isEqualTo(new HashSet<>(MarketPermissions.ALL));
        assertThat(declared).hasSize(22);
    }
}
