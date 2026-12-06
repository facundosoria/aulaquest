package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Proves the pagination properties record is registered by {@code @ConfigurationPropertiesScan}
 * and injected into {@link UserNotificationService}. A missing registration fails this test with
 * {@code NoSuchBeanDefinitionException} while the context starts.
 */
@SpringBootTest
class NotificationPaginationPropertiesBindingTest {

    private static final int EXPECTED_DEFAULT_PAGE_SIZE = 20;

    private static final int EXPECTED_MAX_PAGE_SIZE = 50;

    @Autowired
    private NotificationPaginationProperties pagination;

    @Autowired
    private UserNotificationService userNotificationService;

    @Test
    void paginationPropertiesAreBoundAndInjectedIntoTheBellService() {
        assertNotNull(userNotificationService);
        assertEquals(EXPECTED_DEFAULT_PAGE_SIZE, pagination.defaultPageSize());
        assertEquals(EXPECTED_MAX_PAGE_SIZE, pagination.maxPageSize());
    }
}
