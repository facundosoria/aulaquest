package com.utn.tpi.roadmap.events;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.CorrelationContext;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.listener.RecordInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Validates Kafka organization metadata and binds it while a record is handled. */
@SuppressWarnings("PMD.CloseResource")
public final class OrganizationEventRecordInterceptor implements RecordInterceptor<String, String> {

    /** Kafka header carrying the event organization. */
    private static final String ORGANIZATION_HEADER = "organization_id";

    /** Dated policy for events from producers that have not adopted the envelope field. */
    private final OrganizationEventPolicy organizationPolicy;

    /** Context scope active while the listener processes the current record. */
    private final ThreadLocal<OrganizationContext.Scope> scope = new ThreadLocal<>();

    /** Correlation scope active while the listener handles the current record. */
    private final ThreadLocal<CorrelationContext.Scope> correlationScope = new ThreadLocal<>();

    /**
     * Creates the interceptor.
     * @param policy policy for resolving organization on legacy events
     */
    public OrganizationEventRecordInterceptor(OrganizationEventPolicy policy) {
        this.organizationPolicy = policy;
    }

    @Override
    public ConsumerRecord<String, String> intercept(ConsumerRecord<String, String> record,
                                                     Consumer<String, String> consumer) {
        closeScope();
        String headerValue = organizationHeader(record);
        EventParser.ParsedEnvelope envelope = EventParser.parse(record.value(), headerValue);
        UUID organizationId = organizationPolicy.organizationFor(envelope);
        correlationScope.set(CorrelationContext.open(header(record, CorrelationContext.TRACEPARENT),
                header(record, CorrelationContext.REQUEST_ID)));
        if (organizationId != null) {
            scope.set(OrganizationContext.open(organizationId));
        }
        return record;
    }

    @Override
    public void afterRecord(ConsumerRecord<String, String> record, Consumer<String, String> consumer) {
        closeScope();
    }

    @Override
    public void clearThreadState(Consumer<?, ?> consumer) {
        closeScope();
    }

    private static String organizationHeader(ConsumerRecord<String, String> record) {
        return header(record, ORGANIZATION_HEADER);
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private void closeScope() {
        OrganizationContext.Scope current = scope.get();
        if (current != null) {
            current.close();
            scope.remove();
        }
        CorrelationContext.Scope currentCorrelation = correlationScope.get();
        if (currentCorrelation != null) {
            currentCorrelation.close();
            correlationScope.remove();
        }
    }
}
