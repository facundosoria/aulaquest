package ar.edu.utn.frc.tup.p4.entities;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BaseTemplateEntity} defaults and lifecycle callbacks.
 */
class BaseTemplateEntityTest {

    @Test
    void constructorSetsFlagDefaults() {
        BaseTemplateEntity template = new BaseTemplateEntity();

        assertThat(template.getActive()).isTrue();
        assertThat(template.getDeleted()).isFalse();
        assertThat(template.getCreatedAt()).isNull();
        assertThat(template.getUpdatedAt()).isNull();
    }

    @Test
    void builderSetsFlagDefaults() {
        BaseTemplateEntity template = BaseTemplateEntity.builder().templateId("tpl-shield-base").build();

        assertThat(template.getActive()).isTrue();
        assertThat(template.getDeleted()).isFalse();
    }

    @Test
    void jsonDeserializationSetsFlagDefaults() throws Exception {
        BaseTemplateEntity template = new ObjectMapper().readValue("""
                {"templateId": "tpl-life-potion", "itemType": "LIFE", "name": "Vida",
                 "defaultCoinPrice": 500, "defaultLivesGranted": 1}
                """, BaseTemplateEntity.class);

        assertThat(template.getActive()).isTrue();
        assertThat(template.getDeleted()).isFalse();
        assertThat(template.getCreatedAt()).isNull();
    }

    @Test
    void prePersistFillsDefaults() {
        BaseTemplateEntity template = new BaseTemplateEntity();
        template.setActive(null);
        template.setDeleted(null);

        template.prePersist();

        assertThat(template.getActive()).isTrue();
        assertThat(template.getDeleted()).isFalse();
        assertThat(template.getCreatedAt()).isNotNull();
        assertThat(template.getUpdatedAt()).isNotNull();
    }

    @Test
    void prePersistKeepsExplicitValues() {
        LocalDateTime created = LocalDateTime.of(2026, 1, 1, 0, 0);
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .active(false)
                .deleted(true)
                .createdAt(created)
                .build();

        template.prePersist();

        assertThat(template.getActive()).isFalse();
        assertThat(template.getDeleted()).isTrue();
        assertThat(template.getCreatedAt()).isEqualTo(created);
    }

    @Test
    void preUpdateRefreshesUpdatedAt() {
        LocalDateTime old = LocalDateTime.of(2026, 1, 1, 0, 0);
        BaseTemplateEntity template = BaseTemplateEntity.builder().updatedAt(old).build();

        template.preUpdate();

        assertThat(template.getUpdatedAt()).isAfter(old);
    }
}
