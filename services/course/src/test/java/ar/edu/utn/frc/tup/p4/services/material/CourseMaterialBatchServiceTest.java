package ar.edu.utn.frc.tup.p4.services.material;

import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.content.FileDownloadLink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the contents listed by CourseMaterialBatchService.
 */
@SuppressWarnings("PMD.CommentSize")
class CourseMaterialBatchServiceTest {

    private static final UUID USER = UUID.randomUUID();
    private static final String VIDEO_URL = "https://videos.example.com/clase-1";
    private static final String LINK_URL = "https://docs.example.com/apunte";

    private CourseContentRepository contents;
    private CourseContentService fileService;
    private CourseCohort cohort;
    private CourseSection section;
    private CourseMaterialBatchService service;

    @BeforeEach
    void setUp() {
        CourseSectionRepository sections = mock(CourseSectionRepository.class);
        CourseActivityRepository activities = mock(CourseActivityRepository.class);
        SectionAccessPolicy policy = mock(SectionAccessPolicy.class);
        contents = mock(CourseContentRepository.class);
        fileService = mock(CourseContentService.class);

        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        section = new CourseSection(cohort, "S", "d", 0);
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        when(policy.requireActiveCohort(cohort.getId())).thenReturn(cohort);
        when(sections.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohort.getId()))
                .thenReturn(List.of(section));
        when(activities.findByCourseSectionIdInOrderByOrderIndexAsc(anyCollection())).thenReturn(List.of());

        service = new CourseMaterialBatchService(sections, contents, activities, fileService, policy);
    }

    @Test
    void readyLinkAndVideoArePublishedWithTheirOwnUrl() {
        CourseContent link = external(CourseContentType.LINK, LINK_URL);
        CourseContent video = external(CourseContentType.VIDEO_EXTERNAL, VIDEO_URL);
        when(contents.findByCourseSectionIdInOrderByCreatedDatetimeAsc(anyCollection()))
                .thenReturn(List.of(link, video));

        List<CourseMaterialItem> items = service.listForCohort(cohort.getId(), List.of(section.getId()));

        assertEquals(2, items.size());
        assertExternal(items.get(0), link, ActivityType.LINK, LINK_URL);
        assertExternal(items.get(1), video, ActivityType.VIDEO_EXTERNAL, VIDEO_URL);
        // External URLs are not signed.
        verify(fileService, times(0)).downloadLinkForService(any());
    }

    @Test
    void aGithubRepositoryIsPublishedWithThePermalinkOfItsCommit() {
        CourseContent repository = CourseContent.githubRepository(cohort, section, "Repo",
                new RepositoryVersion("utn", "tp", "main", "0123456789abcdef0123456789abcdef01234567", null, false),
                USER);
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        when(contents.findByCourseSectionIdInOrderByCreatedDatetimeAsc(anyCollection()))
                .thenReturn(List.of(repository));

        List<CourseMaterialItem> items = service.listForCohort(cohort.getId(), List.of(section.getId()));

        assertExternal(items.get(0), repository, ActivityType.GITHUB_REPO,
                "https://github.com/utn/tp/tree/0123456789abcdef0123456789abcdef01234567");
        verify(fileService, times(0)).downloadLinkForService(any());
    }

    @Test
    void contentsKeepTheirCreationOrderWhateverTheirType() {
        CourseContent video = external(CourseContentType.VIDEO_EXTERNAL, VIDEO_URL);
        CourseContent file = readyFile();
        CourseContent link = external(CourseContentType.LINK, LINK_URL);
        when(contents.findByCourseSectionIdInOrderByCreatedDatetimeAsc(anyCollection()))
                .thenReturn(List.of(video, file, link));
        when(fileService.downloadLinkForService(file))
                .thenReturn(new FileDownloadLink("https://signed", Instant.now().plusSeconds(300)));

        List<CourseMaterialItem> items = service.listForCohort(cohort.getId(), List.of(section.getId()));

        assertEquals(List.of(video.getId(), file.getId(), link.getId()),
                items.stream().map(CourseMaterialItem::id).toList());
        assertEquals(ActivityType.FILE, items.get(1).type());
        // One query for every content kind, not one per kind.
        verify(contents, times(1)).findByCourseSectionIdInOrderByCreatedDatetimeAsc(anyCollection());
    }

    private void assertExternal(CourseMaterialItem item, CourseContent content,
                                ActivityType type, String url) {
        assertEquals(content.getId(), item.id());
        assertEquals(type, item.type());
        assertEquals(MaterialPublicationStatus.PUBLISHED, item.publicationStatus());
        assertEquals(url, item.accessUrl());
        assertNull(item.accessUrlExpiresAt());
        assertEquals(section.getId(), item.courseSectionId());
    }

    private CourseContent external(CourseContentType type, String url) {
        CourseContent content = CourseContent.external(cohort, section, "Externo",
                new ExternalLink(type, url), USER);
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }

    private CourseContent readyFile() {
        CourseContent content = CourseContent.readyFile(cohort, section, "Apunte",
                new StoredFileInfo("k", "a.pdf", "application/pdf", 10L), "sha", USER);
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }
}
