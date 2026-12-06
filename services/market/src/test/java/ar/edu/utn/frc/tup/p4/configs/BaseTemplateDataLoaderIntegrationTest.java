package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for the base template seed against the real schema.
 */
@SpringBootTest
@Transactional
@Tag("integration")
class BaseTemplateDataLoaderIntegrationTest {

    @Autowired
    private BaseTemplateRepository baseTemplateRepository;

    @Autowired
    private BaseTemplateDataLoader loader;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void startupPersistsFourActiveTemplates() {
        List<BaseTemplateEntity> templates = baseTemplateRepository.findAll();

        assertThat(templates)
                .extracting(BaseTemplateEntity::getItemType)
                .containsExactlyInAnyOrder(ItemType.SHIELD, ItemType.BOOST_XP, ItemType.BOOST_COINS, ItemType.LIFE, ItemType.AI_CREDITS,
                        ItemType.ROBOT_SKIN, ItemType.ROBOT_SKIN, ItemType.ROBOT_SKIN);
        assertThat(templates).allSatisfy(template -> {
            assertThat(template.getActive()).isTrue();
            assertThat(template.getDeleted()).isFalse();
            assertThat(template.getCreatedAt()).isNotNull();
        });
    }

    @Test
    void boostTemplatePersistsDefaultConfiguration() {
        BaseTemplateEntity boostXp = baseTemplateRepository.findAll().stream()
                .filter(t -> t.getItemType() == ItemType.BOOST_XP)
                .findFirst()
                .orElseThrow();

        assertThat(boostXp.getDefaultBoostMode()).isEqualTo(BoostMode.TTL);
        assertThat(boostXp.getDefaultDurationMinutes()).isEqualTo(120);
        assertThat(boostXp.getDefaultMultiplier()).isEqualByComparingTo(new BigDecimal("1.50"));
    }

    @Test
    void rerunDoesNotDuplicateNorOverwriteTemplates() {
        BaseTemplateEntity shield = baseTemplateRepository.findAll().stream()
                .filter(t -> t.getItemType() == ItemType.SHIELD)
                .findFirst()
                .orElseThrow();
        shield.setActive(false);
        baseTemplateRepository.saveAndFlush(shield);
        long countBefore = baseTemplateRepository.count();

        loader.run();
        entityManager.flush();
        entityManager.clear();

        assertThat(baseTemplateRepository.count()).isEqualTo(countBefore);
        assertThat(baseTemplateRepository.findById(shield.getId()).orElseThrow().getActive()).isFalse();
    }
}
