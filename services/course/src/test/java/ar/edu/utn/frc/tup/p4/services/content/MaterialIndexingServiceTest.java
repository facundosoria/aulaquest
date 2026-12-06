package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.MaterialIndexingStatus;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Covers what is kept of the answer llm-service gives about a published file. */
class MaterialIndexingServiceTest {

    private CourseContentRepository contents;

    private MaterialIndexingService service;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentRepository.class);
        service = new MaterialIndexingService(contents);
    }

    @Test
    void anAnnouncedFileIsMarkedIndexed() {
        CourseContent file = announced("application/pdf");

        service.indexed(file.getId(), 1);

        assertThat(file.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.INDEXED);
        assertThat(file.getIndexingFailureReason()).isNull();
        assertThat(file.getIndexingUpdatedDatetime()).isNotNull();
    }

    @Test
    void aFailureKeepsItsReason() {
        CourseContent file = announced("application/pdf");

        service.failed(file.getId(), 1, "HASH_MISMATCH", null, null);

        assertThat(file.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.FAILED);
        assertThat(file.getIndexingFailureReason()).isEqualTo("HASH_MISMATCH");
    }

    @Test
    void aFailureKeepsItsDetailCutToTheColumns() {
        CourseContent file = announced("application/pdf");

        service.failed(file.getId(), 1, "HASH_MISMATCH", "X".repeat(100), "Y".repeat(600));

        assertThat(file.getIndexingFailureSubReason()).hasSize(CourseContent.SUB_REASON_LENGTH);
        assertThat(file.getIndexingFailureHint()).hasSize(CourseContent.HINT_LENGTH);
    }

    @Test
    void aLateSuccessReplacesAnEarlierFailure() {
        CourseContent file = announced("application/pdf");
        service.failed(file.getId(), 1, "EMBEDDING_UNAVAILABLE", "TIMEOUT", "Reintentá más tarde");

        service.indexed(file.getId(), 1);

        assertThat(file.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.INDEXED);
        assertThat(file.getIndexingFailureReason()).isNull();
        assertThat(file.getIndexingFailureSubReason()).isNull();
        assertThat(file.getIndexingFailureHint()).isNull();
    }

    @Test
    void aReasonLongerThanTheColumnIsCut() {
        CourseContent file = announced("application/pdf");

        service.failed(file.getId(), 1, "X".repeat(100), null, null);

        assertThat(file.getIndexingFailureReason()).hasSize(CourseContent.REASON_LENGTH);
    }

    @Test
    void anAnswerForAnUnknownMaterialIsIgnored() {
        UUID unknown = UUID.randomUUID();
        when(contents.findById(unknown)).thenReturn(Optional.empty());

        assertThatCode(() -> {
            service.indexed(unknown, 1);
            service.failed(unknown, 1, "OBJECT_NOT_FOUND", null, null);
        }).doesNotThrowAnyException();
    }

    @Test
    void anAnswerForAFileThatWasNeverAnnouncedIsIgnored() {
        CourseContent other = announced("application/zip");

        service.indexed(other.getId(), 1);

        assertThat(other.getIndexingStatus()).isNull();
    }

    @Test
    void anAnswerForAnotherVersionIsIgnored() {
        CourseContent file = announced("application/pdf");

        service.indexed(file.getId(), 2);

        assertThat(file.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.PENDING);
    }

    @Test
    void anAnswerForTheCurrentRepositoryVersionIsAccepted() {
        CourseContent repository = CourseContent.githubRepository(new CourseCohort(), null, "Repo",
                new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false), UUID.randomUUID());
        ReflectionTestUtils.setField(repository, "id", UUID.randomUUID());
        repository.repin(new RepositoryVersion("utn", "tp", "main", "b".repeat(40), null, false),
                UUID.randomUUID());
        when(contents.findById(repository.getId())).thenReturn(Optional.of(repository));

        service.indexed(repository.getId(), 2);

        assertThat(repository.getMaterialVersion()).isEqualTo(2);
        assertThat(repository.getIndexingStatus()).isEqualTo(MaterialIndexingStatus.INDEXED);
    }

    private CourseContent announced(String contentType) {
        CourseContent file = CourseContent.pendingFile(new CourseCohort(), null, "Apunte",
                new StoredFileInfo("cohorts/x/y.pdf", "apunte.pdf", contentType, 10), UUID.randomUUID());
        ReflectionTestUtils.setField(file, "id", UUID.randomUUID());
        file.markReady(UUID.randomUUID());
        file.registerVerifiedBytes("a".repeat(64));
        when(contents.findById(file.getId())).thenReturn(Optional.of(file));
        return file;
    }
}
