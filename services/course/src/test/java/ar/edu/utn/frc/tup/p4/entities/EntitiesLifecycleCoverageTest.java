package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntitiesLifecycleCoverageTest {

    @Test
    void cohortGroupLifecycle() {
        CohortGroup group = new CohortGroup();
        group.setName("Group A");
        group.prePersist();
        assertNotNull(group.getCreatedDatetime());
        assertNotNull(group.getLastUpdatedDatetime());

        LocalDateTime prev = group.getLastUpdatedDatetime();
        group.preUpdate();
        assertThat(group.getLastUpdatedDatetime()).isAfterOrEqualTo(prev);
    }

    @Test
    void cohortGroupMemberLifecycle() {
        CohortGroupMember member = new CohortGroupMember();
        member.prePersist();
        assertNotNull(member.getCreatedDatetime());
        assertNotNull(member.getLastUpdatedDatetime());

        member.preUpdate();
        assertNotNull(member.getLastUpdatedDatetime());
    }

    @Test
    void cohortSurveyLifecycle() {
        CohortSurvey survey = new CohortSurvey();
        survey.prePersist();
        assertNotNull(survey.getCreatedDatetime());
        assertNotNull(survey.getLastUpdatedDatetime());
        assertNotNull(survey.getArchivedAt());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        survey.setCreatedDatetime(now);
        survey.setLastUpdatedDatetime(now);
        survey.setArchivedAt(now);
        survey.prePersist();
        assertEquals(now, survey.getCreatedDatetime());
    }

    @Test
    void cohortSurveySectionLifecycle() {
        CohortSurveySection section = new CohortSurveySection();
        section.prePersist();
        assertNotNull(section.getCreatedDatetime());
        assertNotNull(section.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        section.setCreatedDatetime(now);
        section.setLastUpdatedDatetime(now);
        section.prePersist();
        assertEquals(now, section.getCreatedDatetime());
    }

    @Test
    void cohortSurveyQuestionLifecycle() {
        CohortSurveyQuestion question = new CohortSurveyQuestion();
        question.prePersist();
        assertNotNull(question.getCreatedDatetime());
        assertNotNull(question.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        question.setCreatedDatetime(now);
        question.setLastUpdatedDatetime(now);
        question.prePersist();
        assertEquals(now, question.getCreatedDatetime());
    }

    @Test
    void cohortSurveySubmissionLifecycle() {
        CohortSurveySubmission sub = new CohortSurveySubmission();
        sub.prePersist();
        assertNotNull(sub.getSubmittedAt());
        assertNotNull(sub.getCreatedDatetime());
        assertNotNull(sub.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        sub.setSubmittedAt(now);
        sub.setCreatedDatetime(now);
        sub.setLastUpdatedDatetime(now);
        sub.prePersist();
        assertEquals(now, sub.getSubmittedAt());
    }

    @Test
    void cohortSurveyAnswerLifecycle() {
        CohortSurveyAnswer ans = new CohortSurveyAnswer();
        ans.prePersist();
        assertNotNull(ans.getCreatedDatetime());
        assertNotNull(ans.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        ans.setCreatedDatetime(now);
        ans.setLastUpdatedDatetime(now);
        ans.prePersist();
        assertEquals(now, ans.getCreatedDatetime());
    }

    @Test
    void cohortSurveyParticipantLifecycle() {
        CohortSurveyParticipant part = new CohortSurveyParticipant();
        part.prePersist();
        assertNotNull(part.getCreatedDatetime());
        assertNotNull(part.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        part.setCreatedDatetime(now);
        part.setLastUpdatedDatetime(now);
        part.prePersist();
        assertEquals(now, part.getCreatedDatetime());
    }

    @Test
    void contentRestrictionConditionAndSetLifecycle() {
        ContentRestrictionCondition cond = new ContentRestrictionCondition();
        cond.prePersist();
        assertNotNull(cond.getCreatedDatetime());
        assertNotNull(cond.getLastUpdatedDatetime());

        OffsetDateTime now = OffsetDateTime.now().minusDays(1);
        cond.setCreatedDatetime(now);
        cond.setLastUpdatedDatetime(now);
        cond.prePersist();
        assertEquals(now, cond.getCreatedDatetime());

        ContentRestrictionSet set = new ContentRestrictionSet();
        set.prePersist();
        assertNotNull(set.getCreatedDatetime());
        assertNotNull(set.getLastUpdatedDatetime());

        set.setCreatedDatetime(now);
        set.setLastUpdatedDatetime(now);
        set.prePersist();
        assertEquals(now, set.getCreatedDatetime());
    }

    @Test
    void courseActivityAndSectionLifecycle() {
        CourseActivity act = new CourseActivity();
        act.prePersist();
        assertNotNull(act.getCreatedDatetime());
        assertNotNull(act.getLastUpdatedDatetime());

        CourseSection sec = new CourseSection();
        sec.prePersist();
        assertNotNull(sec.getCreatedDatetime());
        assertNotNull(sec.getLastUpdatedDatetime());
    }

    @Test
    void courseCohortAndProfessorLifecycle() {
        CourseCohort cohort = new CourseCohort();
        cohort.prePersist();
        assertNotNull(cohort.getCreatedDatetime());
        assertNotNull(cohort.getLastUpdatedDatetime());

        CourseCohortProfessor prof = new CourseCohortProfessor();
        prof.prePersist();
        assertNotNull(prof.getCreatedDatetime());
        assertNotNull(prof.getLastUpdatedDatetime());
    }

    @Test
    void enrollmentAndWithdrawalLifecycle() {
        Enrollment en = new Enrollment();
        en.prePersist();
        assertNotNull(en.getCreatedDatetime());
        assertNotNull(en.getLastUpdatedDatetime());
        assertNotNull(en.getEnrolledDatetime());

        EnrollmentWithdrawal w = new EnrollmentWithdrawal();
        w.prePersist();
        assertNotNull(w.getWithdrawalDatetime());
        assertNotNull(w.getCreatedDatetime());
        assertNotNull(w.getLastUpdatedDatetime());

        EnrollmentWithdrawal w2 = new EnrollmentWithdrawal(en, "Withdraw reason", UUID.randomUUID());
        assertNotNull(w2.getWithdrawalDatetime());
        assertEquals("Withdraw reason", w2.getReason());
        assertEquals(en, w2.getEnrollment());
    }

    @Test
    void surveyTemplateAndSectionsLifecycle() {
        SurveyTemplate template = new SurveyTemplate();
        template.prePersist();
        assertNotNull(template.getCreatedDatetime());
        assertNotNull(template.getLastUpdatedDatetime());

        SurveyTemplateSection sec = new SurveyTemplateSection();
        sec.prePersist();
        assertNotNull(sec.getCreatedDatetime());
        assertNotNull(sec.getLastUpdatedDatetime());

        SurveyTemplateQuestion q = new SurveyTemplateQuestion();
        q.prePersist();
        assertNotNull(q.getCreatedDatetime());
        assertNotNull(q.getLastUpdatedDatetime());
    }

    @Test
    void studentSectionCompletionOperations() {
        CourseSection sec = new CourseSection();
        Enrollment en = new Enrollment();
        UUID user = UUID.randomUUID();

        StudentSectionCompletion c = new StudentSectionCompletion(sec, en, user);
        assertNotNull(c.getCourseSection());
        assertNotNull(c.getEnrollment());
        assertTrue(c.isActive());
        assertNotNull(c.getCompletionDatetime());
        assertEquals(user, c.getCreatedUser());
        assertEquals(user, c.getLastUpdatedUser());

        c.clear(user);
        assertFalse(c.isActive());

        c.complete(user);
        assertTrue(c.isActive());
    }

    @Test
    void courseIntegrationLifecycle() {
        CourseIntegration ci = new CourseIntegration();
        ci.prePersist();
        assertNotNull(ci.getCreatedDatetime());
        assertNotNull(ci.getLastUpdatedDatetime());

        LocalDateTime now = LocalDateTime.now().minusDays(1);
        ci.setCreatedDatetime(now);
        ci.setLastUpdatedDatetime(now);
        ci.prePersist();
        assertEquals(now, ci.getCreatedDatetime());
    }

    @Test
    void attendanceAuditedSubclassLifecycle() {
        AttendanceAlert alert = new AttendanceAlert();
        alert.prePersist();
        assertNotNull(alert.getCreatedDatetime());
        assertNotNull(alert.getLastUpdatedDatetime());

        LocalDateTime prev = alert.getLastUpdatedDatetime();
        alert.preUpdate();
        assertThat(alert.getLastUpdatedDatetime()).isAfterOrEqualTo(prev);

        UUID user = UUID.randomUUID();
        alert.markCreatedBy(user);
        assertEquals(user, alert.getCreatedUser());
        assertEquals(user, alert.getLastUpdatedUser());

        UUID updater = UUID.randomUUID();
        alert.markUpdatedBy(updater);
        assertEquals(updater, alert.getLastUpdatedUser());
    }
}
