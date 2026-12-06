package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseSectionTest {

    @Test
    void constructorCreatesAnActiveHiddenSection() {
        CourseSection section = new CourseSection(new CourseCohort(), "Unidad", "desc", 3);

        assertTrue(section.isActive());
        assertFalse(section.isVisible());
        assertEquals(3, section.getOrderIndex());
        assertNotNull(section.getCreatedDatetime());
        assertEquals(section.getCreatedDatetime(), section.getLastUpdatedDatetime());
    }

    @Test
    void visibilityFlagIsStoredInSettings() {
        CourseSection section = new CourseSection(new CourseCohort(), "Unidad", null, 0);
        section.setVisible(true);
        assertTrue(section.isVisible());
        assertEquals(Boolean.TRUE, section.getSettings().get(CourseSection.VISIBLE_SETTING_KEY));

        section.setVisible(false);
        assertFalse(section.isVisible());
    }

    @Test
    void isVisibleIsFalseWhenSettingsAreNull() {
        CourseSection section = new CourseSection();
        section.setSettings(null);
        assertFalse(section.isVisible());
    }

    @Test
    void setVisibleInitializesSettingsWhenNull() {
        CourseSection section = new CourseSection();
        section.setSettings(null);
        section.setVisible(true);
        assertTrue(section.isVisible());
    }

    @Test
    void prePersistFillsDefaultsWhenMissing() {
        CourseSection section = new CourseSection();
        section.setCreatedDatetime(null);
        section.setLastUpdatedDatetime(null);
        section.setSettings(null);

        section.prePersist();

        assertNotNull(section.getCreatedDatetime());
        assertEquals(section.getCreatedDatetime(), section.getLastUpdatedDatetime());
        assertNotNull(section.getSettings());
    }

    @Test
    void markCreatedByAndDeactivateRecordTheActor() {
        UUID creator = UUID.randomUUID();
        UUID remover = UUID.randomUUID();
        CourseSection section = new CourseSection(new CourseCohort(), "Unidad", null, 0);

        section.markCreatedBy(creator);
        assertEquals(creator, section.getCreatedUser());
        assertEquals(creator, section.getLastUpdatedUser());

        section.deactivate(remover);
        assertFalse(section.isActive());
        assertEquals(remover, section.getLastUpdatedUser());
    }

    @Test
    void touchUpdatesTheEditingUser() {
        UUID editor = UUID.randomUUID();
        CourseSection section = new CourseSection(new CourseCohort(), "Unidad", null, 0);
        section.touch(editor);
        assertEquals(editor, section.getLastUpdatedUser());
    }
}
