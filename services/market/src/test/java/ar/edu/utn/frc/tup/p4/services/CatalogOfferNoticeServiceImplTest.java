package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CatalogEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.CatalogOfferNoticeServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link CatalogOfferNoticeServiceImpl} (US-1052 T02,
 * DEC-018): a notice is written only when a {@code PROFESSOR} creates an
 * offer or moves it from paused to active, and the offer is not expired.
 */
@ExtendWith(MockitoExtension.class)
class CatalogOfferNoticeServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-05T13:00:00Z");
    private static final LocalDateTime NOW_LOCAL = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Set<UserRole> PROFESSOR = Set.of(UserRole.PROFESSOR);

    @Mock
    private CatalogEventPublisher catalogEventPublisher;

    private CatalogOfferNoticeServiceImpl noticeService;

    @BeforeEach
    void setUp() {
        noticeService = new CatalogOfferNoticeServiceImpl(catalogEventPublisher, new MessagingProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static CourseCatalogOfferEntity activeOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(12L)
                .courseId(COURSE_ID)
                .templateId("TPL_SHIELD_BASIC")
                .itemType(ItemType.SHIELD)
                .customName("Escudo anti-error")
                .coinPrice(120)
                .totalStock(10)
                .availableStock(10)
                .active(true)
                .deleted(false)
                .build();
    }

    @SuppressWarnings("unchecked")
    private EventEnvelope<CatalogOfferNoticePayloadDto> capturePublished() {
        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(catalogEventPublisher).publish(eq("market.events"), eq(TestOrganizations.ORG_A), eq(12L), eq(COURSE_ID), captor.capture());
        return (EventEnvelope<CatalogOfferNoticePayloadDto>) captor.getValue();
    }

    @Test
    @DisplayName("noticePublished: a PROFESSOR creating an offer writes CATALOG_OFFER_PUBLISHED with the contract payload")
    void noticePublished_shouldWritePublishedNotice_whenProfessorCreatesOffer() {
        noticeService.noticePublished(activeOffer(), PROFESSOR);

        EventEnvelope<CatalogOfferNoticePayloadDto> envelope = capturePublished();
        assertThat(envelope.eventType()).isEqualTo("CATALOG_OFFER_PUBLISHED");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo(new CatalogOfferNoticePayloadDto("12", COURSE_ID,
                "TPL_SHIELD_BASIC", "Escudo anti-error", ItemType.SHIELD, 120, NOW));
    }

    @Test
    @DisplayName("noticePublished: PROFESSOR alongside another role still writes the notice")
    void noticePublished_shouldWriteNotice_whenProfessorHasOtherRoles() {
        noticeService.noticePublished(activeOffer(), EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN));

        assertThat(capturePublished().eventType()).isEqualTo("CATALOG_OFFER_PUBLISHED");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = UserRole.class, names = {"ADMIN", "GESTOR", "MS", "STUDENT"})
    @DisplayName("noticePublished: a creator without PROFESSOR writes nothing")
    void noticePublished_shouldWriteNothing_whenActorIsNotProfessor(UserRole role) {
        noticeService.noticePublished(activeOffer(), Set.of(role));

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticePublished: an empty role set writes nothing")
    void noticePublished_shouldWriteNothing_whenRolesAreEmpty() {
        noticeService.noticePublished(activeOffer(), Set.of());

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticePublished: an offer whose publication already expired writes nothing")
    void noticePublished_shouldWriteNothing_whenOfferExpired() {
        CourseCatalogOfferEntity offer = activeOffer();
        offer.setPublicationExpiresAt(NOW_LOCAL);

        noticeService.noticePublished(offer, PROFESSOR);

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticeReactivated: a PROFESSOR moving a paused offer to active writes CATALOG_OFFER_REACTIVATED")
    void noticeReactivated_shouldWriteReactivatedNotice_whenPausedOfferBecomesActive() {
        CourseCatalogOfferEntity offer = activeOffer();
        offer.setPublicationExpiresAt(NOW_LOCAL.plusMinutes(1));

        noticeService.noticeReactivated(offer, false, PROFESSOR);

        EventEnvelope<CatalogOfferNoticePayloadDto> envelope = capturePublished();
        assertThat(envelope.eventType()).isEqualTo("CATALOG_OFFER_REACTIVATED");
        assertThat(envelope.payload().publishedAt()).isEqualTo(NOW);
        assertThat(envelope.payload().courseId()).isEqualTo(COURSE_ID);
    }

    @Test
    @DisplayName("noticeReactivated: an offer that was already active writes nothing")
    void noticeReactivated_shouldWriteNothing_whenOfferWasAlreadyActive() {
        noticeService.noticeReactivated(activeOffer(), true, PROFESSOR);

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticeReactivated: an offer that stays paused writes nothing")
    void noticeReactivated_shouldWriteNothing_whenOfferIsNotActive() {
        CourseCatalogOfferEntity offer = activeOffer();
        offer.setActive(false);

        noticeService.noticeReactivated(offer, false, PROFESSOR);

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticeReactivated: an expired offer activated through a status route writes nothing")
    void noticeReactivated_shouldWriteNothing_whenOfferExpired() {
        CourseCatalogOfferEntity offer = activeOffer();
        offer.setPublicationExpiresAt(NOW_LOCAL.minusMinutes(1));

        noticeService.noticeReactivated(offer, false, PROFESSOR);

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("noticeReactivated: an ADMIN reactivating a paused offer writes nothing")
    void noticeReactivated_shouldWriteNothing_whenActorIsAdmin() {
        noticeService.noticeReactivated(activeOffer(), false, Set.of(UserRole.ADMIN));

        verify(catalogEventPublisher, never()).publish(anyString(), any(), any(), any(), any());
    }
}
