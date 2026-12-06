package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link AiCreditsPolicy}.
 */
class AiCreditsPolicyTest {

    @Test
    @DisplayName("Con el flag apagado, requireOfferPublishable para AI_CREDITS lanza CatalogValidationException en item_type")
    void requireOfferPublishable_whenDisabled_throwsException() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(false);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatThrownBy(() -> policy.requireOfferPublishable(ItemType.AI_CREDITS))
                .isInstanceOf(CatalogValidationException.class)
                .satisfies(error -> {
                    CatalogValidationException ex = (CatalogValidationException) error;
                    assertThat(ex.getField()).isEqualTo("item_type");
                    assertThat(ex.getMessage()).isEqualTo("Los créditos de IA todavía no están disponibles.");
                });
    }

    @Test
    @DisplayName("Con el flag encendido, requireOfferPublishable para AI_CREDITS pasa sin error")
    void requireOfferPublishable_whenEnabled_passes() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatCode(() -> policy.requireOfferPublishable(ItemType.AI_CREDITS))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Con el flag apagado, requireOfferPublishable para otros tipos pasa sin error")
    void requireOfferPublishable_otherTypes_passes() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(false);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatCode(() -> policy.requireOfferPublishable(ItemType.SHIELD))
                .doesNotThrowAnyException();
        assertThatCode(() -> policy.requireOfferPublishable(ItemType.LIFE))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Con auctions apagado, requireAuctionable para AI_CREDITS lanza AuctionOfferTypeNotAllowedException")
    void requireAuctionable_whenDisabled_throwsException() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getAuctions().setEnabled(false);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatThrownBy(() -> policy.requireAuctionable(ItemType.AI_CREDITS, "tpl-ai-credits"))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);

        assertThatThrownBy(() -> policy.requireAuctionable(ItemType.AI_CREDITS))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
    }

    @Test
    @DisplayName("Con auctions encendido y master encendido, requireAuctionable para AI_CREDITS pasa sin error")
    void requireAuctionable_whenEnabled_passes() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        properties.getAuctions().setEnabled(true);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatCode(() -> policy.requireAuctionable(ItemType.AI_CREDITS, "tpl-ai-credits"))
                .doesNotThrowAnyException();
        assertThatCode(() -> policy.requireAuctionable(ItemType.AI_CREDITS))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Con auctions encendido pero master apagado, requireAuctionable para AI_CREDITS lanza excepción")
    void requireAuctionable_whenMasterDisabledButAuctionsEnabled_throwsException() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(false);
        properties.getAuctions().setEnabled(true);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatThrownBy(() -> policy.requireAuctionable(ItemType.AI_CREDITS, "tpl-ai-credits"))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
        assertThatThrownBy(() -> policy.requireAuctionable(ItemType.AI_CREDITS))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
    }

    @Test
    @DisplayName("Con auctions apagado, requireAuctionable para otros tipos pasa sin error")
    void requireAuctionable_otherTypes_passes() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getAuctions().setEnabled(false);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThatCode(() -> policy.requireAuctionable(ItemType.SHIELD, "tpl-shield-base"))
                .doesNotThrowAnyException();
        assertThatCode(() -> policy.requireAuctionable(ItemType.BOOST_XP))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Con chests apagado (default), isChestsEnabled es false aunque el master esté encendido")
    void isChestsEnabled_whenChestsFlagOff_isFalse() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        AiCreditsPolicy policy = new AiCreditsPolicy(properties);

        assertThat(properties.isChestsEnabled()).isFalse();
        assertThat(policy.isChestsEnabled()).isFalse();
    }

    @Test
    @DisplayName("Con chests encendido pero master apagado, isChestsEnabled es false")
    void isChestsEnabled_whenMasterOff_isFalse() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(false);
        properties.getChests().setEnabled(true);

        assertThat(new AiCreditsPolicy(properties).isChestsEnabled()).isFalse();
    }

    @Test
    @DisplayName("Con chests y master encendidos, isChestsEnabled es true")
    void isChestsEnabled_whenBothOn_isTrue() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        properties.getChests().setEnabled(true);

        assertThat(new AiCreditsPolicy(properties).isChestsEnabled()).isTrue();
    }
}
