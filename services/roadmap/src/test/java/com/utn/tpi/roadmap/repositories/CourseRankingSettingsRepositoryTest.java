package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.dtos.RankingSettings.Rules;
import com.utn.tpi.roadmap.models.RankingVisibility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseRankingSettingsRepositoryTest {

    @Test
    void savesAndReadsEachViewsHiddenFieldsWithinItsOrganization() {
        DriverManagerDataSource source = new DriverManagerDataSource(
                "jdbc:h2:mem:ranking-fields-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V100__course_ranking_settings.sql"),
                new ClassPathResource("db/migration/V105__ranking_student_hidden_fields.sql"),
                new ClassPathResource("db/migration/V118__ranking_course_thresholds.sql"))
                .execute(source);
        CourseRankingSettingsRepository settings = new CourseRankingSettingsRepository(new JdbcTemplate(source));
        UUID course = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();

        OrganizationContext.withOrganization(organization, () -> {
            settings.saveVisibility(course, RankingVisibility.FULL,
                    Set.of(RankingField.NAME), Set.of(RankingField.XP, RankingField.STATE));
            assertEquals(RankingVisibility.FULL, settings.findVisibility(course).orElseThrow());
            assertEquals(Set.of(RankingField.NAME), settings.findHiddenFields(course, RankingVisibility.COMPACT));
            assertEquals(Set.of(RankingField.XP, RankingField.STATE),
                    settings.findHiddenFields(course, RankingVisibility.FULL));

            assertEquals(Rules.DEFAULT, settings.rulesOf(course));
            Rules edited = new Rules(1, 80, 50);
            settings.saveRules(course, edited);
            settings.saveVisibility(course, RankingVisibility.COMPACT);
            assertEquals(edited, settings.rulesOf(course));
            assertEquals(Rules.DEFAULT, settings.rulesOf(otherCourse));
            settings.saveVisibility(otherCourse, RankingVisibility.COMPACT);
            Rules otherRules = new Rules(2, 90, 25);
            settings.saveRules(otherCourse, otherRules);
            assertEquals(otherRules, settings.rulesOf(otherCourse));
            assertEquals(edited, settings.rulesOf(course));
            assertEquals(Set.of(RankingField.NAME), settings.findHiddenFields(course, RankingVisibility.COMPACT));
            assertEquals(Set.of(RankingField.XP, RankingField.STATE),
                    settings.findHiddenFields(course, RankingVisibility.FULL));
        });

        OrganizationContext.withOrganization(UUID.randomUUID(), () -> {
            assertEquals(Set.of(), settings.findHiddenFields(course, RankingVisibility.COMPACT));
            assertEquals(Set.of(), settings.findHiddenFields(course, RankingVisibility.FULL));
        });
    }

    /** Un valor guardado que ya no existe en {@link RankingField} se ignora (no tira 500). */
    @Nested
    @DisplayName("lectura tolerante de los campos ocultos guardados")
    class StoredFields {

        @Test
        @DisplayName("ignora un nombre que ya no existe y conserva los demás")
        void ignoresUnknownNames() {
            assertEquals(Set.of(RankingField.NAME, RankingField.XP),
                    CourseRankingSettingsRepository.parseFields("NAME,CAMPO_VIEJO,XP"));
        }

        @Test
        @DisplayName("tolera espacios alrededor de cada nombre")
        void trimsEachName() {
            assertEquals(Set.of(RankingField.LEVEL, RankingField.STATE),
                    CourseRankingSettingsRepository.parseFields(" LEVEL , STATE "));
        }

        @Test
        @DisplayName("vacío, en blanco o null no oculta nada")
        void blankHidesNothing() {
            assertTrue(CourseRankingSettingsRepository.parseFields("").isEmpty());
            assertTrue(CourseRankingSettingsRepository.parseFields("   ").isEmpty());
            assertTrue(CourseRankingSettingsRepository.parseFields(null).isEmpty());
        }

        @Test
        @DisplayName("distingue mayúsculas: un nombre en minúsculas no es un campo")
        void namesAreCaseSensitive() {
            assertTrue(CourseRankingSettingsRepository.parseFields("name").isEmpty());
        }
    }
}
