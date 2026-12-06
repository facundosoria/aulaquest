package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** HU107-CA1 · HU15 (CI-53): el lector JPA proyecta la version fija del contenido y rechaza el que no existe. */
class JpaContentReaderTest {

    private final ContentRepository contents = mock(ContentRepository.class);
    private final JpaContentReader reader = new JpaContentReader(contents, JsonMapper.builder().build());
    private final UUID contentId = UUID.fromString("c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d");

    @Test
    @DisplayName("HU107-CA1 · HU15: un contenido inexistente da 404 con su mensaje")
    void anUnknownContentIsNotFound() {
        when(contents.findById(contentId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reader.read(contentId))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(rejected.getReason()).isEqualTo("no existe el contenido");
                });
    }

    @Test
    @DisplayName("HU107-CA1 · HU15 (CI-53): se proyecta la version fija de cada pregunta, con su puntaje y su clave")
    void theFixedVersionOfEachQuestionIsProjected() {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(77L);
        version.setStatement("Cuanto es 2 + 2?");
        version.setType(ItemType.MULTIPLE_CHOICE);
        version.setPayload("{\"options\":[\"3\",\"4\"]}");
        version.setCriterion("{\"correct_index\":1}");
        final ContentItemEntity item = new ContentItemEntity();
        item.setItemVersion(version);
        item.setPoints(new BigDecimal("100.00"));
        final ContentEntity content = new ContentEntity();
        content.setAuthorId("teacher-1");
        content.setGradeScale(10);
        content.setShuffleQuestions(true);
        content.setItems(List.of(item));
        when(contents.findById(contentId)).thenReturn(Optional.of(content));

        final ReadableContent read = reader.read(contentId);

        assertThat(read.contentId()).isEqualTo(contentId);
        assertThat(read.teacherId()).isEqualTo("teacher-1");
        assertThat(read.gradeScale()).isEqualTo(10);
        assertThat(read.quizMode()).isEqualTo(content.getQuizMode());
        assertThat(read.shuffleQuestions()).isTrue();
        assertThat(read.questions()).hasSize(1);
        final ReadableContent.Question question = read.questions().getFirst();
        assertThat(question.itemVersionId()).isEqualTo(77L);
        assertThat(question.statement()).isEqualTo("Cuanto es 2 + 2?");
        assertThat(question.type()).isEqualTo("MULTIPLE_CHOICE");
        assertThat(question.points()).isEqualByComparingTo("100");
        assertThat(question.payload().path("options")).hasSize(2);
        assertThat(question.criterion().path("correct_index").asInt()).isEqualTo(1);
    }
}
