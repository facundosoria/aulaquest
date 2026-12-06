package com.utn.socialnotifications.chat.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * The retention job has to outlive the {@code kafka} profile: its whole reason to exist is the rows
 * that pile up while the relay is off, so it must be wired in the default profile and must not
 * depend on the relay being there.
 */
@SuppressWarnings("PMD.CommentSize")
class ChatOutboxRetentionJobContextTest {

    /** Registered into every context so the beans under test can be built. */
    private final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);

    @Test
    void withoutTheKafkaProfileTheRetentionJobExistsAndTheRelayDoesNot() {
        runner().run(context -> {
            assertThat(context).hasSingleBean(ChatOutboxRetentionJob.class);
            assertThat(context).doesNotHaveBean(ChatOutboxRelay.class);
        });
    }

    @Test
    void withTheKafkaProfileTheRelayIsWiredSoTheAbsenceAssertionIsNotVacuous() {
        runner().withPropertyValues("spring.profiles.active=kafka")
                .run(context -> assertThat(context).hasSingleBean(ChatOutboxRelay.class));
    }

    @SuppressWarnings("unchecked")
    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(ChatOutboxRetentionJob.class, ChatOutboxRelay.class)
                .withBean(ChatOutboxEventRepository.class, () -> repository)
                .withBean(ChatOutboxClaimer.class, () -> new ChatOutboxClaimer(repository, 10, 30_000L))
                .withBean(MeterRegistry.class, () -> new SimpleMeterRegistry())
                .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));
    }
}
