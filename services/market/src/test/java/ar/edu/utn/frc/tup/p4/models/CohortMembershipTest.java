package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseMembership;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What Cursos reports about a user in a cohort (US-7343 T03): an absent status means the cohort is missing or its
 * status is unknown, an absent role means "not a member", and both read as "no" for every question Mercado asks.
 */
class CohortMembershipTest {

    @ParameterizedTest(name = "[{index}] role={0}, canWrite={1} -> {2}")
    @CsvSource(value = {
            "STUDENT,                  , STUDENT",
            "PROFESSOR,                , PROFESSOR",
            "PROFESSOR,           true , PROFESSOR",
            "PROFESSOR,           false, PROFESSOR_READ_ONLY",
            "GESTOR,              false, PROFESSOR_READ_ONLY",
            "PROFESSOR_READ_ONLY, true , PROFESSOR_READ_ONLY"
    }, ignoreLeadingAndTrailingWhitespace = true)
    @DisplayName("A member's access is the effective membership of its role and can_write")
    void access_member_isDerivedFromRoleAndCanWrite(MembershipRole role, Boolean canWrite,
                                                    CourseMembership expected) {
        CohortMembership membership = new CohortMembership(CohortStatus.ACTIVE, role, true, canWrite);

        assertThat(membership.access()).contains(expected);
    }

    @Test
    @DisplayName("A non-member (no role) has no access")
    void access_noRole_isEmpty() {
        CohortMembership membership = new CohortMembership(CohortStatus.ACTIVE, null, false, false);

        assertThat(membership.access()).isEmpty();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @EnumSource(CohortStatus.class)
    @DisplayName("Only an ACTIVE cohort is active")
    void isCohortActive_onlyForActive(CohortStatus status) {
        CohortMembership membership = new CohortMembership(status, MembershipRole.STUDENT, true, false);

        assertThat(membership.isCohortActive()).isEqualTo(status == CohortStatus.ACTIVE);
    }

    @Test
    @DisplayName("An absent status (missing cohort or unknown status) is not active")
    void isCohortActive_absentStatus_isFalse() {
        CohortMembership membership = new CohortMembership(null, MembershipRole.STUDENT, true, false);

        assertThat(membership.isCohortActive()).isFalse();
    }

    @Test
    @DisplayName("none() grants nothing: no status, no role, no access, not active")
    void none_grantsNothing() {
        CohortMembership none = CohortMembership.none();

        assertThat(none.cohortStatus()).isNull();
        assertThat(none.role()).isNull();
        assertThat(none.canRead()).isFalse();
        assertThat(none.canWrite()).isFalse();
        assertThat(none.access()).isEmpty();
        assertThat(none.isCohortActive()).isFalse();
    }
}
