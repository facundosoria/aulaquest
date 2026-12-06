package com.utn.socialnotifications.chat.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.dto.ConversationPage;
import com.utn.socialnotifications.chat.eligibility.EligibilityService;
import com.utn.socialnotifications.chat.service.ConversationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConversationControllerPaginationTest {

    private ConversationService conversationService;
    private EligibilityService eligibilityService;
    private ConversationController controller;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        conversationService = mock(ConversationService.class);
        eligibilityService = mock(EligibilityService.class);
        controller = new ConversationController(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("list uses page 0 and default size 20")
    void defaultPaginationParameters() {
        ConversationPage expected = new ConversationPage(List.of(), 0, 20, 0, 0);
        when(conversationService.list(eq(userId), eq(0), eq(20))).thenReturn(expected);

        ConversationPage actual = controller.list(userId, 0, 20);

        assertEquals(expected, actual);
        verify(conversationService).list(userId, 0, 20);
    }

    @Test
    @DisplayName("list respects custom page and size")
    void customPaginationParameters() {
        ConversationPage expected = new ConversationPage(List.of(), 3, 50, 200, 4);
        when(conversationService.list(eq(userId), eq(3), eq(50))).thenReturn(expected);

        ConversationPage actual = controller.list(userId, 3, 50);

        assertEquals(expected, actual);
        verify(conversationService).list(userId, 3, 50);
    }

    @Test
    @DisplayName("list normalizes negative page to 0")
    void negativePageNormalizedToZero() {
        ConversationPage expected = new ConversationPage(List.of(), 0, 20, 0, 0);
        when(conversationService.list(eq(userId), eq(0), eq(20))).thenReturn(expected);

        ConversationPage actual = controller.list(userId, -5, 20);

        assertEquals(expected, actual);
        verify(conversationService).list(userId, 0, 20);
    }

    @Test
    @DisplayName("list caps size at maximum 100")
    void sizeCappedAtMaximum() {
        ConversationPage expected = new ConversationPage(List.of(), 0, 100, 0, 0);
        when(conversationService.list(eq(userId), eq(0), eq(100))).thenReturn(expected);

        ConversationPage actual = controller.list(userId, 0, 300);

        assertEquals(expected, actual);
        verify(conversationService).list(userId, 0, 100);
    }

    @Test
    @DisplayName("list normalizes size zero to minimum 1")
    void zeroSizeNormalizedToOne() {
        ConversationPage expected = new ConversationPage(List.of(), 0, 1, 0, 0);
        when(conversationService.list(eq(userId), eq(0), eq(1))).thenReturn(expected);

        ConversationPage actualZero = controller.list(userId, 0, 0);
        assertEquals(expected, actualZero);
        verify(conversationService).list(userId, 0, 1);
    }

    @Test
    @DisplayName("list normalizes negative size to minimum 1")
    void negativeSizeNormalizedToOne() {
        ConversationPage expected = new ConversationPage(List.of(), 0, 1, 0, 0);
        when(conversationService.list(eq(userId), eq(0), eq(1))).thenReturn(expected);

        ConversationPage actualNeg = controller.list(userId, 0, -10);
        assertEquals(expected, actualNeg);
        verify(conversationService).list(userId, 0, 1);
    }
}
