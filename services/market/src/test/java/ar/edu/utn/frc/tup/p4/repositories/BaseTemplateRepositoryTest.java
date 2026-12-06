package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repository slice tests for the active template query. The seed loader is not
 * part of the JPA slice, so every test starts from an empty table.
 */
@DataJpaTest
class BaseTemplateRepositoryTest {

    @Autowired
    private BaseTemplateRepository baseTemplateRepository;

    @Test
    @DisplayName("CA3: la consulta de activas excluye plantillas desactivadas y dadas de baja, en orden de alta")
    void findActiveShouldExcludeDeactivatedAndDeletedTemplatesInInsertionOrder() {
        BaseTemplateEntity shield = baseTemplateRepository.save(template("tpl-shield-base", ItemType.SHIELD, true, false));
        baseTemplateRepository.save(template("tpl-boost-xp", ItemType.BOOST_XP, false, false));
        baseTemplateRepository.save(template("tpl-boost-coins", ItemType.BOOST_COINS, true, true));
        BaseTemplateEntity life = baseTemplateRepository.save(template("tpl-life-potion", ItemType.LIFE, true, false));

        assertThat(baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc())
                .extracting(BaseTemplateEntity::getTemplateId)
                .containsExactly(shield.getTemplateId(), life.getTemplateId());
    }

    @Test
    @DisplayName("CA3: la consulta de activas devuelve lista vacía si todas están desactivadas")
    void findActiveShouldReturnEmptyWhenEveryTemplateIsDeactivated() {
        baseTemplateRepository.save(template("tpl-shield-base", ItemType.SHIELD, false, false));
        baseTemplateRepository.save(template("tpl-life-potion", ItemType.LIFE, false, true));

        assertThat(baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc()).isEmpty();
    }

    private static BaseTemplateEntity template(String templateId, ItemType itemType, boolean active, boolean deleted) {
        return BaseTemplateEntity.builder()
                .templateId(templateId)
                .itemType(itemType)
                .name(templateId)
                .defaultCoinPrice(100)
                .active(active)
                .deleted(deleted)
                .build();
    }
}
