package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Uses independent committed transactions so two refreshes hold the same old revision. */
@SpringBootTest
class CourseContentVersionConcurrencyTest {

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseContentRepository contents;

    @Test
    void databaseRejectsASecondRefreshOfTheSameRevision() {
        Institution institution = institutions.saveAndFlush(new Institution("Concurrency " + UUID.randomUUID(), true));
        CourseBase base = bases.saveAndFlush(TestOrganization.courseBase(institution, "Test", "Test"));
        CourseCohort cohort = cohorts.saveAndFlush(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusDays(1)));
        CourseContent content = contents.saveAndFlush(CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false), UUID.randomUUID()));
        try {
            CourseContent firstRefresh = contents.findById(content.getId()).orElseThrow();
            CourseContent secondRefresh = contents.findById(content.getId()).orElseThrow();
            firstRefresh.registerGithubRepairAttempt();
            contents.saveAndFlush(firstRefresh);
            secondRefresh.registerGithubRepairAttempt();
            assertThrows(OptimisticLockingFailureException.class, () -> contents.saveAndFlush(secondRefresh));
            CourseContent stored = contents.findById(content.getId()).orElseThrow();
            assertEquals(1, stored.getGithubRepairAttempts());
        } finally {
            contents.deleteById(content.getId());
            cohorts.deleteById(cohort.getId());
            bases.deleteById(base.getId());
            institutions.deleteById(institution.getId());
        }
    }
}
