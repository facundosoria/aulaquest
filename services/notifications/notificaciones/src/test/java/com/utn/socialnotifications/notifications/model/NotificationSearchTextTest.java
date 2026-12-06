package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationSearchTextTest {

    @Test
    void removesAccentsCaseAndExtraSpaces() {
        assertEquals("preaviso de conservacion nandu", NotificationSearchText.normalize("  Preaviso de\n Conservación  Ñandú "));
    }

    @Test
    void keepsDatesAndPunctuation() {
        assertEquals("vence el 15/10/2026.", NotificationSearchText.normalize("Vence el 15/10/2026."));
    }

    @Test
    void joinsTitleAndBody() {
        assertEquals("exportacion lista tu archivo csv", NotificationSearchText.of("Exportación lista", "Tu archivo CSV"));
    }

    @Test
    void capsTheStoredLength() {
        assertEquals(NotificationSearchText.MAX_LENGTH, NotificationSearchText.of("t", "b".repeat(2000)).length());
    }

    @Test
    void everyNewNotificationGetsItsSearchText() {
        UserNotification notification = UserNotification.forEventScoped(UUID.randomUUID(), new NotificationOwner(UUID.randomUUID(), Organizations.ORG_A),
                "Subasta iniciada", "Termina el 20/10", null, Instant.now(), "AUCTION_START");

        assertEquals("subasta iniciada termina el 20/10", notification.getSearchText());
    }
}
