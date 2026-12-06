package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FakeTutorMessageClientTest {

    @Test
    void opensAndThenReusesAConversation() {
        FakeTutorMessageClient client = new FakeTutorMessageClient();
        TutorMessage first = client.sendMessage(command(null));
        TutorMessage second = client.sendMessage(command(first.conversationId()));

        assertThat(first.message()).isEqualTo(FakeTutorMessageClient.FAKE_RESPONSE);
        assertThat(first.state()).isEqualTo(TutorState.COMPLETED);
        assertThat(first.conversationId()).isNotBlank();
        assertThat(second.conversationId()).isEqualTo(first.conversationId());
    }

    @Test
    void opensAConversationWithTheSimulatedWelcomeAndThenAcceptsQuestionsOnIt() {
        FakeTutorMessageClient client = new FakeTutorMessageClient();
        TutorConversation conversation = client.createConversation(new TutorConversationCommand(
                "attempt", "challenge", "cohort", "learner", "Title", "es"), UUID.randomUUID());

        assertThat(conversation.id()).isNotBlank();
        assertThat(conversation.welcomeMessage()).isEqualTo(FakeTutorMessageClient.FAKE_WELCOME);
        assertThat(client.sendMessage(command(conversation.id())).conversationId()).isEqualTo(conversation.id());
    }

    @Test
    void rejectsInteractionsAfterTheConfiguredSessionLimit() {
        FakeTutorMessageClient client = new FakeTutorMessageClient(1);
        TutorMessageCommand firstSession = command("session-1");

        assertThat(client.sendMessage(firstSession)).isNotNull();

        assertThatThrownBy(() -> client.sendMessage(firstSession))
                .isInstanceOf(TutorUsageLimitReachedException.class)
                .hasMessage("The AI tutor usage limit has been reached");
        assertThat(client.sendMessage(command("session-2"))).isNotNull();
    }

    @Test
    void rejectsANegativeConfiguredLimit() {
        assertThatThrownBy(() -> new FakeTutorMessageClient(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Tutor fake interaction limit cannot be negative");
    }

    private TutorMessageCommand command(String conversationId) {
        return new TutorMessageCommand(
                "b1e2c3d4-0001-4a00-8000-000000000001",
                "b1e2c3d4-0002-4a00-8000-000000000002",
                "b1e2c3d4-0003-4a00-8000-000000000003",
                "b1e2c3d4-0004-4a00-8000-000000000004",
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.MEDIUM,
                "Question", conversationId, null);
    }
}
