package com.utn.socialnotifications.notifications.terms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ActiveUserIdsPageParserTest {

    private static final UUID A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ORG = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Test
    @DisplayName("Plain UUID strings are read and the page is not last while pages remain")
    void readsPlainIds() {
        final var page = ActiveUserIdsPageParser.parse(
                "{\"content\":[\"" + A + "\",\"" + B + "\"],\"page\":0,\"total_pages\":3}", 0);
        assertEquals(List.of(A, B), page.userIds());
        assertFalse(page.last());
    }

    @Test
    @DisplayName("The page is last when its number reaches total_pages")
    void lastWhenTotalPagesReached() {
        final var page = ActiveUserIdsPageParser.parse(
                "{\"content\":[\"" + A + "\"],\"page\":2,\"total_pages\":3}", 0);
        assertTrue(page.last());
    }

    @Test
    @DisplayName("An empty content array is always the last page")
    void emptyContentIsLast() {
        final var page = ActiveUserIdsPageParser.parse("{\"content\":[],\"page\":0,\"total_pages\":9}", 0);
        assertTrue(page.userIds().isEmpty());
        assertTrue(page.last());
    }

    @Test
    @DisplayName("Without total_pages a non-empty page is not last")
    void withoutTotalPagesNotLast() {
        final var page = ActiveUserIdsPageParser.parse("{\"content\":[\"" + A + "\"]}", 4);
        assertFalse(page.last());
    }

    @Test
    @DisplayName("Objects accept id or user_id, and expose organization_id")
    void objectsAndOrganizations() {
        final String body = "{\"content\":[{\"id\":\"" + A + "\",\"organization_id\":\"" + ORG + "\"},"
                + "{\"user_id\":\"" + B + "\"}],\"page\":0,\"total_pages\":1}";
        final var page = ActiveUserIdsPageParser.parse(body, 0);
        assertEquals(List.of(A, B), page.userIds());
        assertEquals(ORG, page.organizations().get(A));
        assertFalse(page.organizations().containsKey(B));
    }

    @Test
    @DisplayName("Organizations can also come from a separate items array")
    void organizationsFromItems() {
        final String body = "{\"content\":[\"" + A + "\"],\"items\":[{\"id\":\"" + A
                + "\",\"organization_id\":\"" + ORG + "\"}]}";
        assertEquals(ORG, ActiveUserIdsPageParser.parse(body, 0).organizations().get(A));
    }

    @Test
    @DisplayName("Ids and organization ids that are not UUIDs are skipped instead of failing the page")
    void skipsInvalidUuids() {
        final String body = "{\"content\":[\"not-a-uuid\",{\"id\":\"" + A
                + "\",\"organization_id\":\"nope\"},42]}";
        final var page = ActiveUserIdsPageParser.parse(body, 0);
        assertEquals(List.of(A), page.userIds());
        assertTrue(page.organizations().isEmpty());
    }

    @Test
    @DisplayName("A body that is not JSON raises ActiveUserDirectoryException")
    void invalidJsonFails() {
        assertThrows(ActiveUserDirectoryException.class, () -> ActiveUserIdsPageParser.parse("<html>", 0));
    }
}
