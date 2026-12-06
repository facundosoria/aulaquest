package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.MaterialIndexingStatus;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the one-time announcement of HTML and Markdown rows created before they were indexable. */
class MaterialIndexingBackfillJobTest {

    @Test
    void announcesAReadyHtmlPageWithoutIndexingStatus() {
        CourseContentRepository contents = mock(CourseContentRepository.class);
        CourseMaterialEvents events = mock(CourseMaterialEvents.class);
        CourseContent page = CourseContent.pendingFile(new CourseCohort(), null, "Page",
                new StoredFileInfo("cohorts/test/page.html", "page.html", "text/html", 10),
                UUID.randomUUID());
        page.markReady(UUID.randomUUID());
        when(contents.findReadyWithoutIndexing(any())).thenReturn(List.of(page));
        when(contents.save(page)).thenReturn(page);
        MaterialIndexingBackfillJob job = new MaterialIndexingBackfillJob(contents, events);

        int announced = job.backfill();

        assertThat(announced).isEqualTo(1);
        assertThat(page.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
        verify(events).published(page);
    }
}
