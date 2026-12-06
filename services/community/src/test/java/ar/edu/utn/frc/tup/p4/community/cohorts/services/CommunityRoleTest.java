package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Pins the permission matrix encoded in {@link CommunityRole}: one row per capability. */
class CommunityRoleTest {

    private static final Set<CommunityRole> STAFF =
            EnumSet.of(CommunityRole.ADMIN, CommunityRole.GESTOR, CommunityRole.PROFESSOR);

    @ParameterizedTest
    @EnumSource(CommunityRole.class)
    @DisplayName("Only ADMIN, GESTOR and PROFESSOR count as staff")
    void staffIsExactlyAdminGestorProfessor(final CommunityRole role) {
        assertThat(role.isStaffOrAdmin()).isEqualTo(STAFF.contains(role));
    }

    @Test
    @DisplayName("A read-only professor is not staff: it can read and post but not moderate")
    void readOnlyProfessorIsNotStaff() {
        assertThat(CommunityRole.PROFESSOR_READ_ONLY.isStaffOrAdmin()).isFalse();
        assertThat(CommunityRole.PROFESSOR_READ_ONLY.canEditThirdPartyContent()).isFalse();
        assertThat(CommunityRole.PROFESSOR_READ_ONLY.canDeleteThirdPartyContent()).isFalse();
        assertThat(CommunityRole.PROFESSOR_READ_ONLY.hasAccess()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(CommunityRole.class)
    @DisplayName("Third-party titles and tags are editable by staff and by student moderators only")
    void titlesAndTagsExtendStaffWithStudentModerator(final CommunityRole role) {
        final boolean expected = STAFF.contains(role) || role == CommunityRole.STUDENT_MODERATOR;

        assertThat(role.canEditThirdPartyTitlesAndTags()).isEqualTo(expected);
    }

    @Test
    @DisplayName("A student moderator may fix titles and tags but not rewrite or delete someone else's content")
    void studentModeratorIsLimitedToTitlesAndTags() {
        final CommunityRole moderator = CommunityRole.STUDENT_MODERATOR;

        assertThat(moderator.canEditThirdPartyTitlesAndTags()).isTrue();
        assertThat(moderator.canEditThirdPartyContent()).isFalse();
        assertThat(moderator.canDeleteThirdPartyContent()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(CommunityRole.class)
    @DisplayName("Editing and deleting third-party content follow the staff set exactly")
    void contentRightsFollowStaff(final CommunityRole role) {
        assertThat(role.canEditThirdPartyContent()).isEqualTo(STAFF.contains(role));
        assertThat(role.canDeleteThirdPartyContent()).isEqualTo(STAFF.contains(role));
    }

    @ParameterizedTest
    @EnumSource(CommunityRole.class)
    @DisplayName("Everybody but NONE has access to the community")
    void accessIsDeniedOnlyToNone(final CommunityRole role) {
        assertThat(role.hasAccess()).isEqualTo(role != CommunityRole.NONE);
    }
}
