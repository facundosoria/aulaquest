package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.mockito.Mockito.verify;

/**
 * Unit test for {@link OutboxCatalogEventPublisher} (US-1052 T02). Delegates
 * to {@link OutboxWriter} as an {@code OFFER} row with the offer id and the
 * message key the caller chose.
 */
@ExtendWith(MockitoExtension.class)
class OutboxCatalogEventPublisherTest {

    private static final String TOPIC = "market.events";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private OutboxWriter outboxWriter;

    private OutboxCatalogEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OutboxCatalogEventPublisher(outboxWriter);
    }

    @Test
    @DisplayName("publish: delegates to OutboxWriter as an OFFER row with the given offer id and message key")
    void publish_shouldDelegateToOutboxWriterAsOfferRow() {
        CatalogOfferNoticePayloadDto payload = new CatalogOfferNoticePayloadDto("12", COURSE_ID,
                "TPL_SHIELD_BASIC", "Escudo anti-error", ItemType.SHIELD, 120, Instant.now());
        EventEnvelope<CatalogOfferNoticePayloadDto> envelope =
                EventEnvelope.of("CATALOG_OFFER_PUBLISHED", "market-service", payload);

        publisher.publish(TOPIC, TestOrganizations.ORG_A, 12L, COURSE_ID, envelope);

        verify(outboxWriter).append(TOPIC,
                new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 12L, COURSE_ID, TestOrganizations.ORG_A), envelope);
    }
}
