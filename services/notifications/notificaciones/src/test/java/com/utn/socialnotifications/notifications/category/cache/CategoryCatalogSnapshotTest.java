package com.utn.socialnotifications.notifications.category.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CategoryCatalogSnapshotTest {

    private final CategoryCatalogSnapshot snapshot = new CategoryCatalogSnapshot(List.of(
            view("CHAT", true, List.of("CHAT_MESSAGE_SENT", "APPEAL_RESOLUTION")),
            view("MARKET", false, List.of("AUCTION_START")),
            view(CategorySpecs.OTHER, true, List.of("LEGACY_TYPE"))));

    @Test
    void resolvesAMappedTypeToItsActiveCategory() {
        assertEquals("CHAT", snapshot.categoryOf("CHAT_MESSAGE_SENT"));
    }

    @Test
    void resolvesATypeOfAnInactiveCategoryToOther() {
        assertEquals(CategorySpecs.OTHER, snapshot.categoryOf("AUCTION_START"));
    }

    @Test
    void resolvesAnUnmappedTypeToOther() {
        assertEquals(CategorySpecs.OTHER, snapshot.categoryOf("SOMETHING_NEW"));
    }

    @Test
    void resolvesANullTypeToOther() {
        assertEquals(CategorySpecs.OTHER, snapshot.categoryOf(null));
    }

    @Test
    void typesOutsideOtherLeaveOutInactiveAndOtherMappings() {
        assertEquals(Set.of("CHAT_MESSAGE_SENT", "APPEAL_RESOLUTION"), snapshot.typesOutsideOther());
    }

    @Test
    void typesResolvedToAnInactiveCategoryAreEmpty() {
        assertTrue(snapshot.typesResolvedTo("MARKET").isEmpty());
        assertEquals(Set.of("CHAT_MESSAGE_SENT", "APPEAL_RESOLUTION"), snapshot.typesResolvedTo("CHAT"));
    }

    @Test
    void emptySnapshotResolvesEverythingToOther() {
        CategoryCatalogSnapshot empty = CategoryCatalogSnapshot.empty();

        assertTrue(empty.isEmpty());
        assertEquals(CategorySpecs.OTHER, empty.categoryOf("CHAT_MESSAGE_SENT"));
    }

    @Test
    void keepsTheCategoryOrderItWasGiven() {
        assertEquals(List.of("CHAT", "MARKET", CategorySpecs.OTHER),
                snapshot.categories().stream().map(CategoryView::code).toList());
    }

    private static CategoryView view(final String code, final boolean active, final List<String> types) {
        return new CategoryView(code, code, 0, active, CategorySpecs.OTHER.equals(code), "system", Instant.EPOCH,
                types);
    }
}
