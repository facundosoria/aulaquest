package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeIntroResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/** The introduction a student reads before opening an attempt: published, own organization, enrolled. */
@DisplayName("ChallengeIntro")
class ChallengeIntroTest {

    private static final UUID COURSE_ID = UUID.fromString("6b2f0000-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE_ID = UUID.fromString("6b2f0000-0000-4000-8000-000000000002");
    private static final CurrentUser STUDENT = new CurrentUser(
            UUID.fromString("6b2f0000-0000-4000-8000-000000000003"), false, TestOrganizations.TEST_ORGANIZATION);
    private static final CurrentUser PROFESSOR = new CurrentUser(
            UUID.fromString("6b2f0000-0000-4000-8000-000000000004"), false, TestOrganizations.TEST_ORGANIZATION);

    private ChallengeAccess access;
    private AcademicVersions versions;
    private CourseAccessClient courseAccess;

    @BeforeEach
    void setUp() {
        access = Mockito.mock(ChallengeAccess.class);
        versions = Mockito.mock(AcademicVersions.class);
        courseAccess = Mockito.mock(CourseAccessClient.class);
    }

    private ChallengeIntro intro(boolean checkEnabled) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("courseAccess", courseAccess);
        return new ChallengeIntro(access, versions, beans.getBeanProvider(CourseAccessClient.class), checkEnabled);
    }

    private ChallengeIntro introWithoutCourses(boolean checkEnabled) {
        return new ChallengeIntro(access, versions,
                new StaticListableBeanFactory().getBeanProvider(CourseAccessClient.class), checkEnabled);
    }

    private static ChallengeEntity challenge(ChallengeStatus status, ChallengeType type) {
        ChallengeEntity challenge = new ChallengeEntity();
        challenge.setId(CHALLENGE_ID);
        challenge.setOrganizationId(TestOrganizations.TEST_ORGANIZATION);
        challenge.setType(type);
        challenge.setStatus(status);
        challenge.setCurrentVersion(2);
        return challenge;
    }

    private static ChallengeVersionEntity version() {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setChallengeId(CHALLENGE_ID);
        version.setVersionNumber(2);
        version.setTitle("Binary search");
        version.setDescription("<p>Search a <b>sorted</b> array</p>");
        version.setDifficulty(ChallengeDifficulty.MEDIUM);
        version.setContentReference("git:secret-repo");
        version.setRetries(3);
        version.setTimeLimitMinutes(45);
        version.setDueDate(LocalDateTime.of(2026, 11, 30, 23, 59));
        version.setApprovalThreshold(60);
        version.setThresholdInclusive(true);
        version.setXp(120);
        version.setCoins(15);
        version.setItemsAllowed(true);
        version.setLlmAllowed(false);
        return version;
    }

    private void visible(CurrentUser caller, ChallengeStatus status, ChallengeType type, ChallengeVersionEntity version) {
        ChallengeEntity challenge = challenge(status, type);
        when(access.visible(CHALLENGE_ID, caller)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(version);
    }

    private void published(ChallengeType type, ChallengeVersionEntity version) {
        visible(STUDENT, ChallengeStatus.PUBLISHED, type, version);
    }

    @Test
    @DisplayName("a published challenge gives its title and raw HTML statement")
    void publishedChallengeGivesItsStatement() {
        published(ChallengeType.PRACTICAL, version());

        ChallengeIntroResponse response = intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        assertThat(response.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.title()).isEqualTo("Binary search");
        assertThat(response.description()).isEqualTo("<p>Search a <b>sorted</b> array</p>");
        assertThat(response.type()).isEqualTo("PRACTICAL");
        assertThat(response.difficulty()).isEqualTo("MEDIUM");
    }

    @Test
    @DisplayName("it carries every rule that decides how the attempt goes")
    void carriesTheAttemptRules() {
        ChallengeVersionEntity version = version();
        version.setThresholdInclusive(false);
        published(ChallengeType.THEORETICAL, version);

        ChallengeIntroResponse response = intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        assertThat(response.retries()).isEqualTo(3);
        assertThat(response.timeLimitMinutes()).isEqualTo(45);
        assertThat(response.dueDate()).isEqualTo(LocalDateTime.of(2026, 11, 30, 23, 59));
        assertThat(response.approvalThreshold()).isEqualTo(60);
        assertThat(response.thresholdInclusive()).isTrue();
        assertThat(response.itemsAllowed()).isTrue();
        assertThat(response.llmAllowed()).isFalse();
    }

    @Test
    @DisplayName("it carries the rewards of the challenge")
    void carriesTheRewards() {
        published(ChallengeType.THEORETICAL, version());

        ChallengeIntroResponse response = intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        assertThat(response.xp()).isEqualTo(120);
        assertThat(response.coins()).isEqualTo(15);
    }

    @Test
    @DisplayName("zero or negative rewards are reported as no reward")
    void emptyRewardsAreNull() {
        ChallengeVersionEntity version = version();
        version.setXp(0);
        version.setCoins(-5);
        published(ChallengeType.THEORETICAL, version);

        ChallengeIntroResponse response = intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        assertThat(response.xp()).isNull();
        assertThat(response.coins()).isNull();
    }

    @Test
    @DisplayName("missing rules stay empty instead of inventing defaults")
    void missingRulesStayEmpty() {
        ChallengeVersionEntity version = version();
        version.setTimeLimitMinutes(null);
        version.setDueDate(null);
        version.setXp(null);
        published(ChallengeType.PRACTICAL, version);

        ChallengeIntroResponse response = intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        assertThat(response.timeLimitMinutes()).isNull();
        assertThat(response.dueDate()).isNull();
        assertThat(response.xp()).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ChallengeStatus.class, names = "PUBLISHED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("a challenge that is not published answers as missing, so its content never leaks")
    void unpublishedIsNotFound(ChallengeStatus status) {
        visible(STUDENT, status, ChallengeType.THEORETICAL, version());

        assertThatThrownBy(() -> intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(versions, never()).current(any());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ChallengeStatus.class, names = "PUBLISHED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("with the Courses check on, an unpublished challenge answers 404 even without enrollment")
    void unpublishedIsNotFoundWithCoursesCheckEvenWhenNotEnrolled(ChallengeStatus status) {
        visible(STUDENT, status, ChallengeType.THEORETICAL, version());
        when(courseAccess.belongsToStudent(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> intro(true).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
        verify(versions, never()).current(any());
    }

    @Test
    @DisplayName("a challenge of another organization answers as missing, through the organization check")
    void anotherOrganizationIsNotFound() {
        CurrentUser foreign = new CurrentUser(STUDENT.id(), false, TestOrganizations.OTHER);
        when(access.visible(CHALLENGE_ID, foreign)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> intro(false).intro(COURSE_ID, CHALLENGE_ID, foreign, true))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(versions, never()).current(any());
    }

    @Test
    @DisplayName("with the Courses check on, another organization is refused with 404 even without enrollment")
    void anotherOrganizationIsNotFoundWithTheCheckOn() {
        CurrentUser foreign = new CurrentUser(STUDENT.id(), false, TestOrganizations.OTHER);
        when(access.visible(CHALLENGE_ID, foreign)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> intro(true).intro(COURSE_ID, CHALLENGE_ID, foreign, true))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("an unknown challenge answers as missing")
    void unknownIsNotFound() {
        when(access.visible(CHALLENGE_ID, STUDENT)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("with the Courses check on, an unknown challenge answers 404 even without enrollment")
    void unknownIsNotFoundWithCoursesCheckEvenWhenNotEnrolled() {
        when(access.visible(CHALLENGE_ID, STUDENT)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> intro(true).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("every read goes through the organization check, never the bare repository lookup")
    void readsThroughTheOrganizationCheck() {
        published(ChallengeType.THEORETICAL, version());

        intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        verify(access).visible(CHALLENGE_ID, STUDENT);
        verify(access, never()).find(any());
    }

    @Test
    @DisplayName("with the Courses check on, an enrolled student reads it, asked with its organization")
    void enrolledStudentReadsIt() {
        when(courseAccess.belongsToStudent(STUDENT.id(), COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);
        published(ChallengeType.THEORETICAL, version());

        assertThat(intro(true).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true).title()).isEqualTo("Binary search");
        verify(courseAccess).belongsToStudent(STUDENT.id(), COURSE_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("with the Courses check on, a student outside the course is refused after visibility confirms publication")
    void studentOutsideTheCourseIsRefused() {
        published(ChallengeType.THEORETICAL, version());
        when(courseAccess.belongsToStudent(STUDENT.id(), COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(false);

        assertThatThrownBy(() -> intro(true).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(CourseAccessDeniedException.class);
        verify(access).visible(CHALLENGE_ID, STUDENT);
        verify(versions, never()).current(any());
    }

    @Test
    @DisplayName("with the Courses check off, Courses is never asked")
    void checkOffNeverAsksCourses() {
        published(ChallengeType.THEORETICAL, version());

        intro(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true);

        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }

    @Test
    @DisplayName("a teaching caller is never checked as a student, but still within its organization")
    void teachingCallerIsNotChecked() {
        visible(PROFESSOR, ChallengeStatus.PUBLISHED, ChallengeType.PRACTICAL, version());

        intro(true).intro(COURSE_ID, CHALLENGE_ID, PROFESSOR, false);

        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
        verify(access).visible(CHALLENGE_ID, PROFESSOR);
    }

    @Test
    @DisplayName("with the Courses check on but no Courses client, the student is refused")
    void missingCoursesClientFailsClosed() {
        published(ChallengeType.THEORETICAL, version());

        assertThatThrownBy(() -> introWithoutCourses(true).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("with the Courses check off, a missing Courses client changes nothing")
    void missingCoursesClientIsIgnoredWhenCheckIsOff() {
        published(ChallengeType.THEORETICAL, version());

        assertThat(introWithoutCourses(false).intro(COURSE_ID, CHALLENGE_ID, STUDENT, true).title())
                .isEqualTo("Binary search");
    }

    // ------------------------------------------------------------ publishedVersion (#489)

    @Test
    @DisplayName("publishedVersion gives the current version of a published challenge")
    void publishedVersionGivesTheCurrentVersion() {
        ChallengeVersionEntity version = version();
        published(ChallengeType.PRACTICAL, version);

        assertThat(intro(false).publishedVersion(COURSE_ID, CHALLENGE_ID, STUDENT, true)).isSameAs(version);
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeStatus.class, names = "PUBLISHED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("publishedVersion reads any other status as missing, like the introduction")
    void publishedVersionRefusesOtherStatuses(ChallengeStatus status) {
        visible(STUDENT, status, ChallengeType.PRACTICAL, version());

        assertThatThrownBy(() -> intro(false).publishedVersion(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("publishedVersion refuses a student outside the course when the check is on")
    void publishedVersionRefusesAStudentOutsideTheCourse() {
        published(ChallengeType.THEORETICAL, version());
        when(courseAccess.belongsToStudent(STUDENT.id(), COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(false);

        assertThatThrownBy(() -> intro(true).publishedVersion(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("publishedVersion lets an enrolled student through when the check is on")
    void publishedVersionLetsAnEnrolledStudentThrough() {
        ChallengeVersionEntity version = version();
        published(ChallengeType.THEORETICAL, version);
        when(courseAccess.belongsToStudent(STUDENT.id(), COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);

        assertThat(intro(true).publishedVersion(COURSE_ID, CHALLENGE_ID, STUDENT, true)).isSameAs(version);
    }

    @Test
    @DisplayName("publishedVersion fails closed for a student when Courses is not wired")
    void publishedVersionFailsClosedWithoutCourses() {
        published(ChallengeType.THEORETICAL, version());

        assertThatThrownBy(() -> introWithoutCourses(true).publishedVersion(COURSE_ID, CHALLENGE_ID, STUDENT, true))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("publishedVersion never checks the enrollment of course staff")
    void publishedVersionSkipsTheCheckForStaff() {
        ChallengeVersionEntity version = version();
        visible(PROFESSOR, ChallengeStatus.PUBLISHED, ChallengeType.PRACTICAL, version);

        assertThat(intro(true).publishedVersion(COURSE_ID, CHALLENGE_ID, PROFESSOR, false)).isSameAs(version);
        verify(courseAccess, never()).belongsToStudent(any(), any(), any());
    }
}
