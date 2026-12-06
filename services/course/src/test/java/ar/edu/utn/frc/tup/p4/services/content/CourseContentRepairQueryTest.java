package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the repair queries against the real schema, not only against mocks. */
@SpringBootTest
class CourseContentRepairQueryTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    @Autowired
    private CourseContentRepository contents;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private InstitutionRepository institutions;

    private Institution institution;

    private CourseBase base;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        institution = institutions.saveAndFlush(new Institution("Repair " + UUID.randomUUID(), true));
        base = bases.saveAndFlush(TestOrganization.courseBase(institution, "Test", "Test"));
        cohort = cohorts.saveAndFlush(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusDays(1)));
    }

    @AfterEach
    void tearDown() {
        contents.deleteAll();
        cohorts.deleteById(cohort.getId());
        bases.deleteById(base.getId());
        institutions.deleteById(institution.getId());
    }

    @Test
    void findsOnlyHistoricalGithubLinksThatStillHaveAttempts() {
        CourseContent candidate = contents.saveAndFlush(link("https://github.com/utn/tp"));
        contents.saveAndFlush(link("https://example.com/guia"));
        CourseContent broken = link("https://github.com/utn/broken");
        broken.registerGithubRepairAttempt();
        contents.saveAndFlush(broken);
        CourseContent exhausted = link("https://github.com/utn/exhausted");
        exhausted.registerGithubRepairAttempt();
        exhausted.registerGithubRepairAttempt();
        exhausted.registerGithubRepairAttempt();
        contents.saveAndFlush(exhausted);

        List<CourseContent> found = contents.findGithubLinksForRepair(
                LocalDateTime.now().plusDays(1), 3, PageRequest.of(0, 20));

        assertThat(found).extracting(CourseContent::getId)
                .containsExactlyInAnyOrder(candidate.getId(), broken.getId());
    }

    @Test
    void findsPendingAndFailedRepositoriesBeforeTheCutoffButNotIndexedOnes() {
        CourseContent pending = contents.saveAndFlush(repository(false));
        CourseContent failed = repository(false);
        failed.markIndexingFailed("the old LINK event could not be indexed");
        contents.saveAndFlush(failed);
        CourseContent indexed = repository(false);
        indexed.markIndexed();
        contents.saveAndFlush(indexed);
        contents.saveAndFlush(repository(true));
        contents.saveAndFlush(link("https://github.com/utn/tp"));

        List<CourseContent> found = contents.findRepositoriesForRepair(
                LocalDateTime.now().plusDays(1), 3, PageRequest.of(0, 20));

        assertThat(found).extracting(CourseContent::getId)
                .containsExactlyInAnyOrder(pending.getId(), failed.getId());
    }

    @Test
    void theCutoffExcludesEverythingNewerThanIt() {
        contents.saveAndFlush(link("https://github.com/utn/tp"));

        assertThat(contents.findGithubLinksForRepair(
                LocalDateTime.now().minusMinutes(1), 3, PageRequest.of(0, 20))).isEmpty();
    }

    @Test
    void findsReadyHtmlAndMarkdownWithoutIndexingStatus() {
        CourseContent html = withoutIndexing("text/html", "page.html");
        CourseContent markdown = withoutIndexing("text/markdown", "guide.md");
        withoutIndexing("application/pdf", "guide.pdf");
        CourseContent indexed = withoutIndexing("text/html", "indexed.html");
        indexed.markIndexed();
        contents.saveAndFlush(indexed);

        List<CourseContent> found = contents.findReadyWithoutIndexing(
                Set.of("text/html", "text/markdown"));

        assertThat(found).extracting(CourseContent::getId)
                .containsExactlyInAnyOrder(html.getId(), markdown.getId());
    }

    private CourseContent withoutIndexing(String contentType, String fileName) {
        CourseContent content = CourseContent.pendingFile(cohort, null, fileName,
                new StoredFileInfo("cohorts/test/" + fileName, fileName, contentType, 10),
                UUID.randomUUID());
        content.markReady(UUID.randomUUID());
        ReflectionTestUtils.setField(content, "contentHash", SHA);
        return contents.saveAndFlush(content);
    }

    private CourseContent link(String url) {
        return CourseContent.external(cohort, null, "Link",
                new ExternalLink(CourseContentType.LINK, url), UUID.randomUUID());
    }

    private CourseContent repository(boolean privateRepository) {
        return CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", SHA, null, false, privateRepository),
                UUID.randomUUID());
    }
}
