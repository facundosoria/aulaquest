package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.node.IntNode;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("CatalogOfferRules: fixed terms of a robot skin offer, only for that type")
class CatalogOfferRulesRobotSkinTest {

    private static final String TEMPLATE = "tpl-skin-robot-silver";

    @Mock
    private BaseTemplateRepository templateRepository;

    @Mock
    private OrderRepository orderRepository;

    private CatalogOfferRules rules;

    @BeforeEach
    void setUp() {
        rules = new CatalogOfferRules(templateRepository, orderRepository);
        lenient().when(templateRepository.findByTemplateIdIn(List.of(TEMPLATE))).thenReturn(List.of(
                BaseTemplateEntity.builder().templateId(TEMPLATE).itemType(ItemType.ROBOT_SKIN)
                        .defaultCoinPrice(400).build()));
    }

    private static CatalogOfferPublishDto.CatalogOfferPublishDtoBuilder publish() {
        return CatalogOfferPublishDto.builder().templateId(TEMPLATE).itemType(ItemType.ROBOT_SKIN)
                .customName("Skin plateada").coinPrice(400);
    }

    private static CourseCatalogOfferEntity skinOffer() {
        return CourseCatalogOfferEntity.builder().templateId(TEMPLATE).itemType(ItemType.ROBOT_SKIN)
                .coinPrice(400).active(true).deleted(false).build();
    }

    private static void assertRejected(Runnable call, String field) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(CatalogValidationException.class,
                ex -> assertThat(ex.getField()).isEqualTo(field));
    }

    @Test
    @DisplayName("publish: the template price, unlimited stock and no expiry pass")
    void publishFixedTermsPass() {
        assertThatCode(() -> rules.requireFixedSkinTerms(publish().build())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("publish: a price different from the template's is rejected")
    void publishRejectsOtherPrice() {
        assertRejected(() -> rules.requireFixedSkinTerms(publish().coinPrice(399).build()), "coinPrice");
    }

    @Test
    @DisplayName("publish: finite stock, a paused offer and an expiry are rejected")
    void publishRejectsStockPauseAndExpiry() {
        assertRejected(() -> rules.requireFixedSkinTerms(publish().totalStock(5).build()), "totalStock");
        assertRejected(() -> rules.requireFixedSkinTerms(publish().active(false).build()), "active");
        assertRejected(() -> rules.requireFixedSkinTerms(publish().publicationDurationMinutes(60).build()),
                "publicationDurationMinutes");
        assertRejected(() -> rules.requireFixedSkinTerms(publish().publicationTtlMinutes(IntNode.valueOf(60)).build()),
                "publicationExpiresAt");
    }

    @Test
    @DisplayName("edit: name, description and icon stay editable; the same price is accepted")
    void editAllowsCosmeticFields() {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().customName("Otro nombre")
                .customDescription("Otra descripción").coinPrice(400).iconShape(1).iconVariant("azure").build();

        assertThatCode(() -> rules.requireFixedSkinTerms(skinOffer(), request)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("edit: a different price is rejected")
    void editRejectsOtherPrice() {
        assertRejected(() -> rules.requireFixedSkinTerms(skinOffer(),
                CatalogOfferUpdateDto.builder().coinPrice(1).build()), "coinPrice");
    }

    @Test
    @DisplayName("edit: pausing, unpublishing, finite stock and an expiry are rejected")
    void editRejectsPauseStockAndExpiry() {
        assertRejected(() -> rules.requireFixedSkinTerms(skinOffer(),
                CatalogOfferUpdateDto.builder().active(false).build()), "active");
        assertRejected(() -> rules.requireFixedSkinTerms(skinOffer(),
                CatalogOfferUpdateDto.builder().totalStock(10).build()), "totalStock");
        assertRejected(() -> rules.requireFixedSkinTerms(skinOffer(),
                CatalogOfferUpdateDto.builder().publicationExpiresAt(IntNode.valueOf(1)).build()),
                "publicationExpiresAt");
    }

    @Test
    @DisplayName("edit: re-activating (active=true) and unlimited stock are fine")
    void editAllowsActivationAndUnlimitedStock() {
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).unlimitedStock(true).build();

        assertThatCode(() -> rules.requireFixedSkinTerms(skinOffer(), request)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Other item types are not touched: any price, stock and pause keep working, with no lookup")
    void otherTypesAreUnchanged() {
        CatalogOfferPublishDto shield = CatalogOfferPublishDto.builder().templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).coinPrice(1).totalStock(3).active(false).build();
        CourseCatalogOfferEntity shieldOffer = CourseCatalogOfferEntity.builder().templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).build();
        CatalogOfferUpdateDto edit = CatalogOfferUpdateDto.builder().coinPrice(1).totalStock(3).active(false).build();

        assertThatCode(() -> {
            rules.requireFixedSkinTerms(shield);
            rules.requireFixedSkinTerms(shieldOffer, edit);
        }).doesNotThrowAnyException();
        verifyNoInteractions(templateRepository);
    }

    @Test
    @DisplayName("Without the template row, the constant price of RobotSkins is the reference")
    void fallsBackToTheConstant() {
        lenient().when(templateRepository.findByTemplateIdIn(any())).thenReturn(List.of());

        assertThatCode(() -> rules.requireFixedSkinTerms(publish().build())).doesNotThrowAnyException();
        assertRejected(() -> rules.requireFixedSkinTerms(publish().coinPrice(401).build()), "coinPrice");
    }
}
