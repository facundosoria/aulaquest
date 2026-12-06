package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.core.convert.ConversionException;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.invocation.MethodArgumentResolutionException;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit test for {@link KafkaDeadLetterMetrics}: one counter per consumed topic
 * and reason, incremented once, only after the wrapped recoverer returned.
 */
class KafkaDeadLetterMetricsTest {

    private static final String ACCOUNTING = "accounting.events";
    private static final String COURSES = "courses.events";

    private SimpleMeterRegistry registry;
    private KafkaDeadLetterMetrics metrics;
    private final List<String> delegateCalls = new ArrayList<>();

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new KafkaDeadLetterMetrics(registry, new MessagingProperties());
    }

    private double count(String topic, String reason) {
        return registry.get("market.kafka.dead_letters").tag("topic", topic).tag("reason", reason).counter()
                .count();
    }

    private ConsumerRecordRecoverer delegate() {
        return (record, exception) -> delegateCalls.add(record.topic());
    }

    private static ConsumerRecord<String, String> record(String topic) {
        return new ConsumerRecord<>(topic, 0, 5L, "key", "value");
    }

    @Test
    @DisplayName("series: four at 0 for the two consumed topic names, no key, offset or payload in the tags")
    void constructor_shouldPreRegisterFourSeriesAtZero() {
        assertThat(registry.find("market.kafka.dead_letters").counters()).hasSize(4);
        for (String topic : List.of(ACCOUNTING, COURSES)) {
            for (String reason : List.of("MALFORMED", "RETRIES_EXHAUSTED")) {
                assertThat(count(topic, reason)).as(topic + "/" + reason).isZero();
            }
        }
        assertThat(registry.find("market.kafka.dead_letters").counters()).allSatisfy(counter ->
                assertThat(counter.getId().getTags()).extracting(tag -> tag.getKey())
                        .containsExactlyInAnyOrder("topic", "reason"));
    }

    @Test
    @DisplayName("series: topics come from the consumed-topic properties, and a shared value is one series, not two")
    void constructor_shouldRegisterByDistinctTopicValue() {
        MessagingProperties properties = new MessagingProperties();
        properties.getTopics().setAccountingHoldsEvents("custom.accounting");
        properties.getTopics().setCoursesEvents("custom.accounting");
        SimpleMeterRegistry other = new SimpleMeterRegistry();

        new KafkaDeadLetterMetrics(other, properties);

        assertThat(other.find("market.kafka.dead_letters").counters()).hasSize(2);
        assertThat(other.find("market.kafka.dead_letters").tag("topic", "custom.accounting").counters())
                .hasSize(2);
    }

    @Test
    @DisplayName("wrap: counts once per record, only after the delegate returned, and calls it exactly once")
    void wrap_shouldCountAfterTheDelegateReturns() {
        double[] seenInsideTheDelegate = new double[1];
        ConsumerRecordRecoverer delegate = (record, exception) -> {
            seenInsideTheDelegate[0] = count(ACCOUNTING, "RETRIES_EXHAUSTED");
            delegateCalls.add(record.topic());
        };

        metrics.wrap(delegate).accept(record(ACCOUNTING), new IllegalStateException("db"));

        assertThat(seenInsideTheDelegate[0]).as("not counted while the delegate runs").isZero();
        assertThat(delegateCalls).containsExactly(ACCOUNTING);
        assertThat(count(ACCOUNTING, "RETRIES_EXHAUSTED")).isEqualTo(1.0);
        assertThat(count(ACCOUNTING, "MALFORMED")).isZero();
        assertThat(count(COURSES, "RETRIES_EXHAUSTED")).isZero();
    }

    @Test
    @DisplayName("wrap: a delegate that throws (failed DLT publish) is not counted and the error propagates")
    void wrap_shouldNotCount_whenTheDelegateThrows() {
        ConsumerRecordRecoverer failing = (record, exception) -> {
            throw new IllegalStateException("dlt publish failed");
        };

        assertThatThrownBy(() -> metrics.wrap(failing).accept(record(ACCOUNTING), new IllegalStateException("db")))
                .isInstanceOf(IllegalStateException.class).hasMessage("dlt publish failed");

        assertThat(registry.find("market.kafka.dead_letters").counters())
                .allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    @Test
    @DisplayName("reason: MalformedEventException, direct or wrapped by the listener, is MALFORMED")
    void wrap_shouldCountMalformed_forMalformedEventException() {
        ConsumerRecordRecoverer wrapped = metrics.wrap(delegate());

        wrapped.accept(record(ACCOUNTING), new MalformedEventException("bad json"));
        wrapped.accept(record(ACCOUNTING), new ListenerExecutionFailedException("listener",
                new MalformedEventException("bad json")));

        assertThat(count(ACCOUNTING, "MALFORMED")).isEqualTo(2.0);
        assertThat(count(ACCOUNTING, "RETRIES_EXHAUSTED")).isZero();
    }

    @Test
    @DisplayName("reason: every exception DefaultErrorHandler treats as fatal by default is MALFORMED")
    void wrap_shouldCountMalformed_forDefaultFatalExceptions() throws NoSuchMethodException {
        MethodParameter parameter = new MethodParameter(Object.class.getMethod("toString"), -1);
        List<Exception> fatal = List.of(
                new DeserializationException("cannot deserialize", new byte[0], false, null),
                new MessageConversionException("cannot convert"),
                new ConversionException("cannot convert") { },
                new MethodArgumentResolutionException(
                        new org.springframework.messaging.support.GenericMessage<>("x"), parameter, "cannot resolve"),
                new NoSuchMethodException("no handler"),
                new ClassCastException("wrong type"));
        ConsumerRecordRecoverer wrapped = metrics.wrap(delegate());

        for (Exception failure : fatal) {
            wrapped.accept(record(COURSES), new ListenerExecutionFailedException("listener", failure));
        }

        assertThat(count(COURSES, "MALFORMED")).isEqualTo(6.0);
        assertThat(count(COURSES, "RETRIES_EXHAUSTED")).isZero();
    }

    @Test
    @DisplayName("reason: anything else, including a transient database error, is RETRIES_EXHAUSTED on its topic")
    void wrap_shouldCountRetriesExhausted_forEveryOtherException() {
        ConsumerRecordRecoverer wrapped = metrics.wrap(delegate());

        wrapped.accept(record(ACCOUNTING), new ListenerExecutionFailedException("listener",
                new org.springframework.dao.QueryTimeoutException("slow")));
        wrapped.accept(record(COURSES), new IllegalStateException("business"));
        wrapped.accept(record(COURSES), new IllegalStateException("business again"));

        assertThat(count(ACCOUNTING, "RETRIES_EXHAUSTED")).isEqualTo(1.0);
        assertThat(count(COURSES, "RETRIES_EXHAUSTED")).isEqualTo(2.0);
        assertThat(count(ACCOUNTING, "MALFORMED")).isZero();
        assertThat(count(COURSES, "MALFORMED")).isZero();
    }

    @Test
    @DisplayName("reason: a malformed cause deeper than the walk cap of 10 is not seen")
    void wrap_shouldCountRetriesExhausted_whenTheMalformedCauseIsTooDeep() {
        Throwable deep = new MalformedEventException("too deep");
        for (int i = 0; i < 10; i++) {
            deep = new RuntimeException("wrapper " + i, deep);
        }
        Throwable near = new MalformedEventException("near");
        for (int i = 0; i < 9; i++) {
            near = new RuntimeException("wrapper " + i, near);
        }
        ConsumerRecordRecoverer wrapped = metrics.wrap(delegate());

        wrapped.accept(record(ACCOUNTING), (Exception) deep);
        wrapped.accept(record(ACCOUNTING), (Exception) near);

        assertThat(count(ACCOUNTING, "RETRIES_EXHAUSTED")).isEqualTo(1.0);
        assertThat(count(ACCOUNTING, "MALFORMED")).isEqualTo(1.0);
    }
}
