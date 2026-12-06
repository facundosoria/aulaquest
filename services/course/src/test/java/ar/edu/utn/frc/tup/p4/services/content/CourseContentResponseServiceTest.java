package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.mappers.CourseContentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Covers who receives the detail of an indexing failure. */
class CourseContentResponseServiceTest {

    private static final UUID COHORT = UUID.randomUUID();

    private CourseContentService contentService;

    private CourseContentResponseService service;

    @BeforeEach
    void setUp() {
        contentService = mock(CourseContentService.class);
        service = new CourseContentResponseService(contentService, mock(RepositoryFiles.class),
                new CourseContentMapper());
        CourseContent content = CourseContent.pendingFile(new CourseCohort(), null, "Apunte",
                new StoredFileInfo("cohorts/x/y.pdf", "apunte.pdf", "application/pdf", 10), UUID.randomUUID());
        content.markIndexingFailed("HASH_MISMATCH", "DECLARED_HASH_DIFFERS", "Volvé a subir el archivo");
        when(contentService.list(COHORT, null, false)).thenReturn(List.of(content));
    }

    @Test
    void aStudentReceivesTheReasonButNotTheDetail() {
        when(contentService.isTeacherViewer(COHORT)).thenReturn(false);

        CourseContentResponseDto response = service.list(COHORT, null, false).get(0);

        assertThat(response.getIndexingFailureReason()).isEqualTo("HASH_MISMATCH");
        assertThat(response.getIndexingFailureSubReason()).isNull();
        assertThat(response.getIndexingFailureHint()).isNull();
    }

    @Test
    void teachingStaffReceivesTheDetail() {
        when(contentService.isTeacherViewer(COHORT)).thenReturn(true);

        CourseContentResponseDto response = service.list(COHORT, null, false).get(0);

        assertThat(response.getIndexingFailureSubReason()).isEqualTo("DECLARED_HASH_DIFFERS");
        assertThat(response.getIndexingFailureHint()).isEqualTo("Volvé a subir el archivo");
    }
}
