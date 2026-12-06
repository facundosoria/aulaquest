package com.utn.socialnotifications.chat.conversation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Only students and professors use the chat; admins and gestores do not. */
class ParticipantRoleChatTest {

    @Test
    void studentsAndProfessorsUseTheChat() {
        assertTrue(ParticipantRole.STUDENT.usesChat());
        assertTrue(ParticipantRole.PROFESSOR.usesChat());
        assertFalse(ParticipantRole.outOfChat(ParticipantRole.STUDENT));
    }

    @Test
    void adminsAndGestoresAreOutOfTheChat() {
        assertFalse(ParticipantRole.ADMIN.usesChat());
        assertFalse(ParticipantRole.GESTOR.usesChat());
        assertTrue(ParticipantRole.outOfChat(ParticipantRole.ADMIN));
        assertTrue(ParticipantRole.outOfChat(ParticipantRole.GESTOR));
    }

    @Test
    void aMembershipWithoutARoleKeepsItsNotices() {
        assertFalse(ParticipantRole.outOfChat(null));
    }
}
