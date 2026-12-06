package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Conversation opening of the demo tutor. */
class DemoTutorMessageClientTest {

    @Test
    void opensAConversationWithAWelcomeAndNoExternalCall() {
        TutorConversation conversation = new DemoTutorMessageClient().createConversation(
                new TutorConversationCommand("attempt", "challenge", "cohort", "learner", "Title", "es"), UUID.randomUUID());

        assertThat(UUID.fromString(conversation.id())).isNotNull();
        assertThat(conversation.welcomeMessage()).isNotBlank();
    }
}
