package com.utn.socialnotifications.notifications.useraccount;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Each external-account category maps to the code the preference layer knows. */
class NotificationCategoryPalCodeTest {

    @Test
    void everyCategoryHasItsPalCode() {
        assertThat(NotificationCategory.CHAT.palCode()).isEqualTo("MENSAJES");
        assertThat(NotificationCategory.GRADES.palCode()).isEqualTo("NOTAS");
        assertThat(NotificationCategory.ALERTS.palCode()).isEqualTo("SISTEMA");
        assertThat(NotificationCategory.MARKET.palCode()).isEqualTo("SUBASTAS");
        assertThat(NotificationCategory.SYSTEM.palCode()).isEqualTo("SISTEMA");
        assertThat(NotificationCategory.COMMUNITY.palCode()).isEqualTo("COMUNIDAD");
        assertThat(NotificationCategory.CHALLENGES.palCode()).isNotBlank();
    }
}
