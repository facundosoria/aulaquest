package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Verifies the full D8 permission matrix (informe §10) for the six effective
 * roles: every role/permission pair must match the table.
 */
class CohortPermissionsMatrixTest {

    private static Stream<Arguments> d8Matrix() {
        return allowedByRole().entrySet().stream()
                .flatMap(entry -> Arrays.stream(CohortPermission.values())
                        .map(permission -> Arguments.of(entry.getKey(), permission,
                                entry.getValue().contains(permission))));
    }

    /**
     * Allowed permissions per effective role, transcribed from the D8 table.
     *
     * @return role to its allowed permission set
     */
    private static Map<CommunityRole, Set<CohortPermission>> allowedByRole() {
        final Map<CommunityRole, Set<CohortPermission>> allowed = new EnumMap<>(CommunityRole.class);
        final Set<CohortPermission> member = EnumSet.of(
                CohortPermission.CREATE_POSTS, CohortPermission.REPLY, CohortPermission.VOTE);
        allowed.put(CommunityRole.STUDENT, member);
        final Set<CohortPermission> studentModerator = EnumSet.copyOf(member);
        studentModerator.addAll(EnumSet.of(
                CohortPermission.EDIT_TAGS_AND_TITLES, CohortPermission.CLOSE_QUESTIONS,
                CohortPermission.MARK_DUPLICATES, CohortPermission.HIDE_CONTENT,
                CohortPermission.MANAGE_REPORTS));
        allowed.put(CommunityRole.STUDENT_MODERATOR, studentModerator);
        // D8: PROFESSOR_READ_ONLY reads, replies and votes, and is the only
        // non-staff role that can view the audit log; it never moderates.
        final Set<CohortPermission> readOnlyTeacher = EnumSet.copyOf(member);
        readOnlyTeacher.add(CohortPermission.VIEW_AUDIT);
        allowed.put(CommunityRole.PROFESSOR_READ_ONLY, readOnlyTeacher);
        final Set<CohortPermission> all = EnumSet.allOf(CohortPermission.class);
        allowed.put(CommunityRole.PROFESSOR, all);
        allowed.put(CommunityRole.GESTOR, all);
        allowed.put(CommunityRole.ADMIN, all);
        return allowed;
    }

    @ParameterizedTest(name = "{0} -> {1} = {2}")
    @MethodSource("d8Matrix")
    @DisplayName("Each role/permission pair matches the D8 matrix of the informe §10")
    void allows_matchesD8Matrix(final CommunityRole role, final CohortPermission permission,
            final boolean expected) {
        assertThat(CohortPermissions.forRole(role).allows(permission))
                .as("%s must%s allow %s", role, expected ? "" : " not", permission)
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("NONE is not one of the six matrix roles and is denied everything")
    void forRole_none_deniesEverything() {
        final CohortPermissions permissions = CohortPermissions.forRole(CommunityRole.NONE);

        assertThat(Arrays.stream(CohortPermission.values())
                .noneMatch(permissions::allows)).isTrue();
    }

    @Test
    @DisplayName("A null role is denied everything instead of failing")
    void forRole_null_deniesEverything() {
        final CohortPermissions permissions = CohortPermissions.forRole(null);

        assertThat(Arrays.stream(CohortPermission.values())
                .noneMatch(permissions::allows)).isTrue();
    }
}
