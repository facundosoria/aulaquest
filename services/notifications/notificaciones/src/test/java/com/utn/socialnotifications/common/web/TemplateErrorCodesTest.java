package com.utn.socialnotifications.common.web;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationError;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

/**
 * Every template syntax code has its own contract code, so a new validator rule cannot fall back to
 * the generic {@code NOTIFICATIONS_TEMPLATE_INVALID} unnoticed.
 */
class TemplateErrorCodesTest {

    @Test
    void everyTemplateValidationCodeHasAContractCode() throws Exception {
        for (Field field : TemplateValidationError.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class
                    && !field.getName().startsWith("FIELD_")) {
                String code = (String) field.get(null);
                assertDoesNotThrow(() -> NotificationsErrorCode.valueOf("NOTIFICATIONS_TEMPLATE_" + code), code);
            }
        }
    }
}
