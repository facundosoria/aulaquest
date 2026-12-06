package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Uses independent committed transactions so two editors hold the same old revision. */
@SpringBootTest
class SectionSettingsConcurrencyTest {

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseSectionRepository sections;

    @Test
    void databaseRejectsSecondWriterWithTheSameRevision() {
        Institution institution = institutions.saveAndFlush(new Institution("Concurrency " + UUID.randomUUID(), true));
        CourseBase base = bases.saveAndFlush(TestOrganization.courseBase(institution, "Test", "Test"));
        CourseCohort cohort = cohorts.saveAndFlush(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusDays(1)));
        CourseSection section = sections.saveAndFlush(new CourseSection(cohort, "Test", "Test", 0));
        try {
            CourseSection firstEditor = sections.findById(section.getId()).orElseThrow();
            CourseSection secondEditor = sections.findById(section.getId()).orElseThrow();
            firstEditor.setSettings(Map.of("content", Map.of("html", "Winner")));
            sections.saveAndFlush(firstEditor);
            secondEditor.setSettings(Map.of("content", Map.of("html", "Lost update")));
            assertThrows(OptimisticLockingFailureException.class, () -> sections.saveAndFlush(secondEditor));
            CourseSection stored = sections.findById(section.getId()).orElseThrow();
            assertEquals(1, stored.getRevision());
            assertEquals(Map.of("content", Map.of("html", "Winner")), stored.getSettings());
        } finally {
            sections.deleteById(section.getId());
            cohorts.deleteById(cohort.getId());
            bases.deleteById(base.getId());
            institutions.deleteById(institution.getId());
        }
    }
}
