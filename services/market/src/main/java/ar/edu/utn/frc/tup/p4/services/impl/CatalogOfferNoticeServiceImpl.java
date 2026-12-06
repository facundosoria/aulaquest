package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CatalogEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CatalogOfferNoticeService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * Implementation of {@link CatalogOfferNoticeService} (US-1052 T02, DEC-018).
 * Publishes through {@link CatalogEventPublisher}, which writes the outbox
 * row in the caller's transaction, on the configured {@code market.events}
 * topic with the configured producer name.
 */
@Service
@RequiredArgsConstructor
public class CatalogOfferNoticeServiceImpl implements CatalogOfferNoticeService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CatalogOfferNoticeServiceImpl.class);

    /**
     * Event type of the notice for a newly created offer.
     */
    private static final String PUBLISHED_EVENT_TYPE = "CATALOG_OFFER_PUBLISHED";

    /**
     * Event type of the notice for an offer that went from paused to active.
     */
    private static final String REACTIVATED_EVENT_TYPE = "CATALOG_OFFER_REACTIVATED";

    /**
     * Roles whose actions notify the course (DEC-018: who acts, not which
     * route). Any of them is enough, even alongside other roles.
     */
    private static final Set<UserRole> NOTIFYING_ROLES = Set.of(UserRole.PROFESSOR);

    /**
     * Port writing the notice to the outbox.
     */
    private final CatalogEventPublisher catalogEventPublisher;

    /**
     * Source of the producer name and the {@code market.events} topic.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Clock used for the expiry check and the {@code publishedAt} instant.
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public void noticePublished(CourseCatalogOfferEntity offer, Set<UserRole> actorRoles) {
        if (isNoticeable(offer, actorRoles)) {
            publish(PUBLISHED_EVENT_TYPE, offer);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void noticeReactivated(CourseCatalogOfferEntity offer, boolean wasActive, Set<UserRole> actorRoles) {
        if (wasActive) {
            LOGGER.debug("No offer notice: offer {} was already active", offer.getId());
            return;
        }
        if (isNoticeable(offer, actorRoles)) {
            publish(REACTIVATED_EVENT_TYPE, offer);
        }
    }

    /**
     * Applies the rules shared by both notices: a {@code PROFESSOR} acts, and
     * the offer is active and not expired.
     *
     * @param offer the offer after the change
     * @param actorRoles roles of the acting user
     * @return {@code true} when the notice must be written
     */
    private boolean isNoticeable(CourseCatalogOfferEntity offer, Set<UserRole> actorRoles) {
        if (!UserRole.hasAny(actorRoles, NOTIFYING_ROLES)) {
            LOGGER.debug("No offer notice: offer {} changed by roles {} without any of {}",
                    offer.getId(), actorRoles, NOTIFYING_ROLES);
            return false;
        }
        if (!Boolean.TRUE.equals(offer.getActive())) {
            LOGGER.debug("No offer notice: offer {} is not active", offer.getId());
            return false;
        }
        if (offer.isExpiredAt(LocalDateTime.now(clock))) {
            LOGGER.debug("No offer notice: offer {} publication has expired", offer.getId());
            return false;
        }
        return true;
    }

    /**
     * Builds the envelope and hands it to the publisher, keyed by the course
     * so the notices of one course stay in order (contract: key
     * {@code courseId}).
     *
     * @param eventType notice event type
     * @param offer the offer the notice is about
     */
    private void publish(String eventType, CourseCatalogOfferEntity offer) {
        EventEnvelope<CatalogOfferNoticePayloadDto> envelope =
                EventEnvelope.of(eventType, messagingProperties.getProducer(), buildPayload(offer));
        catalogEventPublisher.publish(messagingProperties.getTopics().getMarketEvents(),
                offer.getOrganizationId(), offer.getId(), offer.getCourseId(), envelope);
        LOGGER.info("Offer notice {} written for offerId={}, courseId={}",
                eventType, offer.getId(), offer.getCourseId());
    }

    /**
     * Builds the contract payload from the offer as it stands after the
     * change; {@code publishedAt} is the moment of the change.
     *
     * @param offer the created or reactivated offer
     * @return the notice payload
     */
    private CatalogOfferNoticePayloadDto buildPayload(CourseCatalogOfferEntity offer) {
        return new CatalogOfferNoticePayloadDto(
                String.valueOf(offer.getId()),
                offer.getCourseId(),
                offer.getTemplateId(),
                offer.getCustomName(),
                offer.getItemType(),
                offer.getCoinPrice(),
                clock.instant());
    }
}
