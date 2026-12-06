package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Covers the version and repair state transitions of a course content. */
class CourseContentVersionTest {

    private static final String OLD_SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String NEW_SHA = "fedcba9876543210fedcba9876543210fedcba98";

    private static final UUID USER = UUID.randomUUID();

    @Test
    void repinningAtTheSameCommitKeepsTheMaterialVersion() {
        CourseContent content = repository(OLD_SHA);

        content.repin(version(OLD_SHA), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(1);
    }

    @Test
    void repinningContentThatWasNotARepositoryBumpsTheMaterialVersion() {
        CourseContent link = CourseContent.external(new CourseCohort(), null, "Repo",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp"), USER);

        link.repin(version(OLD_SHA), USER);

        assertThat(link.getMaterialVersion()).isEqualTo(2);
    }

    @Test
    void repinningANewCommitBumpsTheMaterialVersion() {
        CourseContent content = repository(OLD_SHA);

        content.repin(version(NEW_SHA), USER);

        assertThat(content.getMaterialVersion()).isEqualTo(2);
    }

    @Test
    void onlyALinkCanBeAdoptedAndASecondAdoptionFails() {
        CourseContent link = CourseContent.external(new CourseCohort(), null, "Repo",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp"), USER);

        link.adoptRepository(version(OLD_SHA), USER);

        assertThat(link.getType()).isEqualTo(CourseContentType.GITHUB_REPO);
        assertThat(link.getMaterialVersion()).isEqualTo(2);
        assertThat(link.isAnnounced()).isTrue();
        assertThatThrownBy(() -> link.adoptRepository(version(NEW_SHA), USER))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void adoptingAPrivateRepositoryStopsAnnouncingIt() {
        CourseContent link = CourseContent.external(new CourseCohort(), null, "Repo",
                new ExternalLink(CourseContentType.LINK, "https://github.com/utn/tp"), USER);

        link.adoptRepository(new RepositoryVersion("utn", "tp", "main", OLD_SHA, null, false, true), USER);

        assertThat(link.isAnnounced()).isFalse();
    }

    @Test
    void reannouncingBumpsTheVersionAndResetsTheIndexingState() {
        CourseContent content = repository(OLD_SHA);
        content.markIndexed();

        content.reannounce();

        assertThat(content.getMaterialVersion()).isEqualTo(2);
        assertThat(content.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void htmlAndMarkdownFilesAreAnnouncedAsIndexable() {
        CourseContent html = file("text/html", "page.html");
        CourseContent markdown = file("text/markdown", "guide.md");

        html.markReady(USER);
        markdown.markReady(USER);
        html.registerVerifiedBytes(OLD_SHA);
        markdown.registerVerifiedBytes(OLD_SHA);

        assertThat(html.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        assertThat(markdown.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void stoppingAnnouncementClearsTheIndexingState() {
        CourseContent content = repository(OLD_SHA);

        content.stopAnnouncing();

        assertThat(content.isAnnounced()).isFalse();
    }

    @Test
    void aFailureKeepsItsDetailAndAnotherAttemptClearsIt() {
        CourseContent content = repository(OLD_SHA);

        content.markIndexingFailed("OBJECT_NOT_FOUND", "GH_REF_MISSING", "Elegí otra rama");
        assertThat(content.getIndexingFailureSubReason()).isEqualTo("GH_REF_MISSING");
        assertThat(content.getIndexingFailureHint()).isEqualTo("Elegí otra rama");

        content.reannounce();

        assertThat(content.getIndexingFailureReason()).isNull();
        assertThat(content.getIndexingFailureSubReason()).isNull();
        assertThat(content.getIndexingFailureHint()).isNull();
    }

    @Test
    void repairAttemptsAreCounted() {
        CourseContent content = repository(OLD_SHA);

        content.registerGithubRepairAttempt();
        content.markGithubRepairAttempted();

        assertThat(content.getGithubRepairAttempts()).isEqualTo(1);
        assertThat(content.isGithubRepairAttempted()).isTrue();
    }

    private static CourseContent repository(String sha) {
        return CourseContent.githubRepository(new CourseCohort(), null, "Repo",
                new RepositoryVersion("utn", "tp", "main", sha, null, false), USER);
    }

    private static CourseContent file(String contentType, String fileName) {
        return CourseContent.pendingFile(new CourseCohort(), null, "Material",
                new StoredFileInfo("cohorts/test/" + fileName, fileName, contentType, 10), USER);
    }

    private static RepositoryVersion version(String sha) {
        return new RepositoryVersion("utn", "tp", "main", sha, null, false);
    }
}
