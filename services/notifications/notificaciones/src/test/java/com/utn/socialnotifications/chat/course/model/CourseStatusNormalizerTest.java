package com.utn.socialnotifications.chat.course.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link CourseStatusNormalizer} (HU3/12, T05): every external wording maps to the
 * canonical state, and anything unknown fails closed.
 */
class CourseStatusNormalizerTest {

    @Test
    @DisplayName("The canonical English states map to themselves")
    void canonicalStatesMapToThemselves() {
        assertThat(CourseStatusNormalizer.normalize("DRAFT")).isEqualTo(CourseStatus.DRAFT);
        assertThat(CourseStatusNormalizer.normalize("ACTIVE")).isEqualTo(CourseStatus.ACTIVE);
        assertThat(CourseStatusNormalizer.normalize("ARCHIVED")).isEqualTo(CourseStatus.ARCHIVED);
        assertThat(CourseStatusNormalizer.normalize("DISABLED")).isEqualTo(CourseStatus.DISABLED);
    }

    @Test
    @DisplayName("The alternative wordings of the courses domain are translated")
    void alternativeWordingsAreTranslated() {
        assertThat(CourseStatusNormalizer.normalize("BORRADOR")).isEqualTo(CourseStatus.DRAFT);
        assertThat(CourseStatusNormalizer.normalize("ENABLED")).isEqualTo(CourseStatus.ACTIVE);
        assertThat(CourseStatusNormalizer.normalize("IN_PROGRESS")).isEqualTo(CourseStatus.ACTIVE);
        assertThat(CourseStatusNormalizer.normalize("ARCHIVADO")).isEqualTo(CourseStatus.ARCHIVED);
        assertThat(CourseStatusNormalizer.normalize("FINISHED")).isEqualTo(CourseStatus.ARCHIVED);
        assertThat(CourseStatusNormalizer.normalize("INACTIVE")).isEqualTo(CourseStatus.DISABLED);
        assertThat(CourseStatusNormalizer.normalize("SUSPENDED")).isEqualTo(CourseStatus.DISABLED);
    }

    @Test
    @DisplayName("Case and surrounding blanks do not change the result")
    void caseAndBlanksAreIgnored() {
        assertThat(CourseStatusNormalizer.normalize("  active ")).isEqualTo(CourseStatus.ACTIVE);
        assertThat(CourseStatusNormalizer.normalize("Archived")).isEqualTo(CourseStatus.ARCHIVED);
    }

    @Test
    @DisplayName("Null, blank and unknown values fall back to DISABLED")
    void unknownValuesFailClosed() {
        assertThat(CourseStatusNormalizer.normalize(null)).isEqualTo(CourseStatus.DISABLED);
        assertThat(CourseStatusNormalizer.normalize("")).isEqualTo(CourseStatus.DISABLED);
        assertThat(CourseStatusNormalizer.normalize("   ")).isEqualTo(CourseStatus.DISABLED);
        assertThat(CourseStatusNormalizer.normalize("WHATEVER")).isEqualTo(CourseStatus.DISABLED);
    }

    @Test
    @DisplayName("Only ACTIVE is active")
    void onlyActiveIsActive() {
        assertThat(CourseStatus.ACTIVE.isActive()).isTrue();
        assertThat(CourseStatus.DRAFT.isActive()).isFalse();
        assertThat(CourseStatus.ARCHIVED.isActive()).isFalse();
        assertThat(CourseStatus.DISABLED.isActive()).isFalse();
    }
}
