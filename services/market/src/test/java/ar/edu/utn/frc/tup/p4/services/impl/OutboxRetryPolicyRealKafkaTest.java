package ar.edu.utn.frc.tup.p4.services.impl;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.clients.producer.internals.BufferPool;
import org.apache.kafka.clients.producer.internals.RecordAccumulator;
import org.apache.kafka.common.Cluster;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.compress.Compression;
import org.apache.kafka.common.metrics.Metrics;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.common.utils.LogContext;
import org.apache.kafka.common.utils.Time;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Proves {@link OutboxRetryPolicy#isProducerClosed(Throwable)} against the
 * exceptions the real kafka-clients classes raise, so a message that drifts
 * on a kafka-clients upgrade fails here instead of silently turning a
 * rollout into failed attempts. Unit tests that hard-code the strings cannot
 * detect that. {@code MockProducer} is not used: it raises different messages.
 *
 * <p>No broker is needed. The producers point at an unused local port and
 * never connect; every wait is bounded.</p>
 */
class OutboxRetryPolicyRealKafkaTest {

    private static final String TOPIC = "accounting.events";

    private static final Duration BOUND = Duration.ofSeconds(10);

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    private static KafkaProducer<String, String> newProducer(int maxBlockMs) {
        return new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1",
                ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlockMs,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 1_000,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 2_000,
                ProducerConfig.LINGER_MS_CONFIG, 0),
                new StringSerializer(), new StringSerializer());
    }

    private static Throwable failureOf(KafkaProducer<String, String> producer) {
        try {
            Future<RecordMetadata> future = producer.send(new ProducerRecord<>(TOPIC, "key", "value"));
            future.get(BOUND.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            return e;
        } catch (Exception e) {
            return e;
        }
        throw new AssertionError("send unexpectedly succeeded");
    }

    @Test
    @DisplayName("send after close(): the real IllegalStateException is a closed producer")
    void isProducerClosed_shouldBeTrue_forSendAfterClose() {
        KafkaProducer<String, String> producer = newProducer(2_000);
        producer.close(Duration.ZERO);

        Throwable failure = failureOf(producer);

        assertThat(failure).isInstanceOf(IllegalStateException.class)
                .hasMessage("Cannot perform operation after producer has been closed");
        assertThat(OutboxRetryPolicy.isProducerClosed(failure)).isTrue();
    }

    @Test
    @DisplayName("close() while send() waits for metadata: the real KafkaException is a closed producer")
    void isProducerClosed_shouldBeTrue_forCloseWhileSendIsInProgress() {
        KafkaProducer<String, String> producer = newProducer((int) BOUND.toMillis());
        AtomicReference<Thread> sender = new AtomicReference<>();
        CompletableFuture<Throwable> outcome = new CompletableFuture<>();
        executor.execute(() -> {
            sender.set(Thread.currentThread());
            outcome.complete(failureOf(producer));
        });
        await().atMost(BOUND).until(() -> sender.get() != null && isWaitingOnMetadata(sender.get()));

        producer.close(Duration.ZERO);

        Throwable failure = outcome.orTimeout(BOUND.toMillis(), TimeUnit.MILLISECONDS).join();
        assertThat(failure).isExactlyInstanceOf(KafkaException.class)
                .hasMessage("Producer closed while send in progress");
        assertThat(OutboxRetryPolicy.isProducerClosed(failure)).isTrue();
    }

    private static boolean isWaitingOnMetadata(Thread thread) {
        return Arrays.stream(thread.getStackTrace()).anyMatch(frame -> "waitOnMetadata".equals(frame.getMethodName()));
    }

    /**
     * Kafka does not expose this message through the public producer without
     * a broker (a batch only exists once the topic metadata is known), so the
     * test drives the {@link RecordAccumulator} that raises it, the class the
     * producer uses. It is an internal API: if an upgrade breaks this
     * compilation, re-check the three messages by hand.
     */
    @Test
    @DisplayName("forced close with a pending batch: the real KafkaException is a closed producer")
    void isProducerClosed_shouldBeTrue_forAForcedCloseWithAPendingBatch() throws Exception {
        int batchSize = 16_384;
        Metrics metrics = new Metrics();
        RecordAccumulator accumulator = new RecordAccumulator(new LogContext(), batchSize,
                Compression.NONE, 0, 100L, 1_000L, 120_000, metrics, "producer-metrics", Time.SYSTEM, null,
                new BufferPool(1_048_576L, batchSize, metrics, Time.SYSTEM, "producer-metrics"));
        AtomicReference<Exception> completion = new AtomicReference<>();
        RecordAccumulator.AppendCallbacks callbacks = new RecordAccumulator.AppendCallbacks() {
            @Override
            public void setPartition(int partition) {
                // the partition is explicit
            }

            @Override
            public void onCompletion(RecordMetadata metadata, Exception exception) {
                completion.set(exception);
            }
        };
        accumulator.append(TOPIC, 0, System.currentTimeMillis(), new byte[] {1}, new byte[] {2}, null,
                callbacks, 0L, System.currentTimeMillis(), Cluster.empty());

        accumulator.abortIncompleteBatches();

        assertThat(completion.get()).isExactlyInstanceOf(KafkaException.class)
                .hasMessage("Producer is closed forcefully.");
        assertThat(OutboxRetryPolicy.isProducerClosed(completion.get())).isTrue();
    }
}
