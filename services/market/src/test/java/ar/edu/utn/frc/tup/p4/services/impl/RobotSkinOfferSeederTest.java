package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RobotSkinOfferSeeder: the three skin offers of a course, created once")
class RobotSkinOfferSeederTest {

    private static final String COURSE = "COURSE_PROG4_2026";

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private BaseTemplateRepository templateRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private RobotSkinOfferSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new RobotSkinOfferSeeder(offerRepository, templateRepository, transactionManager, true);
    }

    @Test
    @DisplayName("With market.robot-skins.enabled off no offer is read nor created")
    void createsNothingWhenDisabled() {
        new RobotSkinOfferSeeder(offerRepository, templateRepository, transactionManager, false)
                .ensureOffers(TestOrganizations.ORG_A, COURSE);

        verifyNoInteractions(offerRepository, templateRepository, transactionManager);
    }

    private static List<BaseTemplateEntity> templates() {
        return RobotSkins.ALL.stream().map(skin -> BaseTemplateEntity.builder()
                .templateId(skin.templateId())
                .itemType(ItemType.ROBOT_SKIN)
                .name("Skin " + skin.skinId())
                .description("Cosmetic")
                .icon(skin.icon())
                .defaultCoinPrice(skin.defaultPrice())
                .active(true)
                .deleted(false)
                .build()).toList();
    }

    @Test
    @DisplayName("A course without skin offers gets the three, active, unlimited and at the template price")
    void createsTheThreeOffers() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE)).thenReturn(List.of());
        when(templateRepository.findByTemplateIdIn(any())).thenReturn(templates());

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        ArgumentCaptor<CourseCatalogOfferEntity> saved = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository, times(3)).saveAndFlush(saved.capture());
        assertThat(saved.getAllValues()).allSatisfy(offer -> {
            assertThat(offer.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
            assertThat(offer.getCourseId()).isEqualTo(COURSE);
            assertThat(offer.getItemType()).isEqualTo(ItemType.ROBOT_SKIN);
            assertThat(offer.getActive()).isTrue();
            assertThat(offer.getDeleted()).isFalse();
            assertThat(offer.getTotalStock()).isNull();
            assertThat(offer.getAvailableStock()).isNull();
        });
        assertThat(saved.getAllValues()).extracting(CourseCatalogOfferEntity::getCoinPrice)
                .containsExactly(150, 400, 900);
    }

    @Test
    @DisplayName("A course that already has the three offers is left alone: one read, no writes")
    void doesNothingWhenAllExist() {
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE))
                .thenReturn(RobotSkins.templateIds());

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        verifyNoInteractions(templateRepository, transactionManager);
        verify(offerRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Only the missing offers are created")
    void createsOnlyTheMissingOnes() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE))
                .thenReturn(List.of("tpl-skin-robot-red", "tpl-skin-robot-silver"));
        when(templateRepository.findByTemplateIdIn(any())).thenAnswer(invocation -> {
            Collection<String> asked = invocation.getArgument(0);
            assertThat(asked).containsExactly("tpl-skin-robot-gold");
            return templates().stream().filter(t -> asked.contains(t.getTemplateId())).toList();
        });

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        ArgumentCaptor<CourseCatalogOfferEntity> saved = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTemplateId()).isEqualTo("tpl-skin-robot-gold");
    }

    @Test
    @DisplayName("A concurrent request that created the offer first is not an error: the unique violation is ignored")
    void ignoresTheLosingSideOfARace() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE)).thenReturn(List.of());
        when(templateRepository.findByTemplateIdIn(any())).thenReturn(templates());
        when(offerRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_offers_robot_skin"));

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        verify(offerRepository, times(3)).saveAndFlush(any());
    }

    @Test
    @DisplayName("Each offer is written in its own new transaction, so a lost race does not poison the others")
    void usesANewTransactionPerOffer() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE)).thenReturn(List.of());
        when(templateRepository.findByTemplateIdIn(any())).thenReturn(templates());

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager, times(3)).getTransaction(definition.capture());
        assertThat(definition.getAllValues()).allSatisfy(def ->
                assertThat(def.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    @DisplayName("An inactive or deleted template is not turned into an offer")
    void skipsUnavailableTemplates() {
        when(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_A, COURSE)).thenReturn(List.of());
        BaseTemplateEntity inactive = templates().get(0);
        inactive.setActive(false);
        when(templateRepository.findByTemplateIdIn(any())).thenReturn(List.of(inactive));

        seeder.ensureOffers(TestOrganizations.ORG_A, COURSE);

        verify(offerRepository, never()).saveAndFlush(any());
    }
}
