package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Mercado's access derived from the role Cursos reports (US-5202 T01, US-7343 T01): the role is the source of truth
 * and an explicit {@code can_write=false} may narrow write access but a flag never widens it. Parsing the wire role
 * (trimming, exact case, unknown means not a member) is covered by {@code MembershipRoleTest}.
 */
class CourseMembershipTest {

    /**
     * What a membership grants, read through the three public predicates.
     *
     * @param enrolled   {@link CourseMembership#isEnrolled()}
     * @param instructor {@link CourseMembership#isInstructor()}
     * @param write      {@link CourseMembership#hasWriteAccess()}
     */
    private record Access(boolean enrolled, boolean instructor, boolean write) {

        static Access of(CourseMembership membership) {
            return new Access(membership.isEnrolled(), membership.isInstructor(), membership.hasWriteAccess());
        }
    }

    /**
     * The role table of the spec, written out per constant. A constant added without a row here fails
     * {@link #everyConstant_hasExplicitTableRow()}.
     */
    private static final Map<CourseMembership, Access> TABLE = Map.of(
            CourseMembership.STUDENT, new Access(true, false, false),
            CourseMembership.GESTOR, new Access(false, true, true),
            CourseMembership.PROFESSOR, new Access(false, true, true),
            CourseMembership.PROFESSOR_READ_ONLY, new Access(false, true, false));

    @ParameterizedTest(name = "[{index}] role={0}, canWrite={1} -> {2}")
    @CsvSource(value = {
            // no flag: the constant of the same name
            "STUDENT,                  , STUDENT",
            "GESTOR,                   , GESTOR",
            "PROFESSOR,                , PROFESSOR",
            "PROFESSOR_READ_ONLY,      , PROFESSOR_READ_ONLY",
            // canWrite=true never widens
            "STUDENT,              true, STUDENT",
            "GESTOR,               true, GESTOR",
            "PROFESSOR,            true, PROFESSOR",
            "PROFESSOR_READ_ONLY,  true, PROFESSOR_READ_ONLY",
            // an explicit canWrite=false narrows only a role that could write
            "STUDENT,             false, STUDENT",
            "GESTOR,              false, PROFESSOR_READ_ONLY",
            "PROFESSOR,           false, PROFESSOR_READ_ONLY",
            "PROFESSOR_READ_ONLY, false, PROFESSOR_READ_ONLY"
    }, ignoreLeadingAndTrailingWhitespace = true)
    @DisplayName("A parsed Cursos role and can_write derive the effective membership (US-7343 T01)")
    void of_roleAndCanWrite_deriveMembership(MembershipRole role, Boolean canWrite, CourseMembership expected) {
        CourseMembership result = CourseMembership.of(role, canWrite);

        assertThat(result).isEqualTo(expected);
        assertThat(Access.of(result)).isEqualTo(TABLE.get(expected));
    }

    @Test
    @DisplayName("Deriving a membership without a role is a programming error (US-7343 T01)")
    void of_nullRole_throwsNullPointerException() {
        assertThatNullPointerException().isThrownBy(() -> CourseMembership.of(null, true)).withMessage("role");
    }

    @Test
    @DisplayName("Every Cursos role maps to the membership of the same name when no flag narrows it (US-7343 T01)")
    void everyMembershipRole_mapsToTheConstantOfTheSameName() {
        for (MembershipRole role : MembershipRole.values()) {
            assertThat(CourseMembership.of(role, null).name()).as(role.name()).isEqualTo(role.name());
        }
    }

    @Test
    @DisplayName("Every constant has an explicit row in the role table (fail closed when the enum grows)")
    void everyConstant_hasExplicitTableRow() {
        assertThat(TABLE).containsOnlyKeys(CourseMembership.values());

        for (CourseMembership membership : CourseMembership.values()) {
            assertThat(Access.of(membership)).as(membership.name()).isEqualTo(TABLE.get(membership));
        }
    }
}
