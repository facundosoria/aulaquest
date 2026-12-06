package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

class KeyTermsServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-19T15:00:00Z");
    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final String TEACHER = "teacher-1";
    private static final UUID CORRECTION = UUID.randomUUID();
    private static final UUID EVALUATION = UUID.randomUUID();
    private static final long OPEN_QUESTION = 11L;
    private static final long CHOICE_QUESTION = 12L;
    private static final long BANK_ITEM = 99L;

    private final ManualCorrectionRepository corrections = mock(ManualCorrectionRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final ContentAccessGuard access = mock(ContentAccessGuard.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final KeyTermsService service = new KeyTermsService(corrections, items, access, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private ContentEntity content;
    private ContentItemEntity open;
    private ItemEntity bank;

    @BeforeEach
    void aQuestionnaireWithAnOpenAndAChoiceQuestion() {
        content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), TEACHER, NOW);
        bank = new ItemEntity(ORGANIZATION, TEACHER, NOW);
        bank.setId(BANK_ITEM);
        final ItemEntity copy = new ItemEntity(ORGANIZATION, TEACHER, NOW);
        copy.setSourceItemId(BANK_ITEM);
        open = content.addItem(copy.addVersion("¿Qué es un Counter?", ItemType.OPEN_ANSWER, "{}", "{}", NOW),
                1, BigDecimal.TEN);
        open.setId(OPEN_QUESTION);
        final ItemEntity choice = new ItemEntity(ORGANIZATION, TEACHER, NOW);
        content.addItem(choice.addVersion("Elegí", ItemType.MULTIPLE_CHOICE, "{}", "{}", NOW), 2, BigDecimal.TEN)
                .setId(CHOICE_QUESTION);
        when(corrections.findTarget(CORRECTION)).thenReturn(Optional.of(
                new ManualCorrectionRepository.Target(EVALUATION, OPEN_QUESTION, TEACHER, null)));
        when(access.forEvaluation(EVALUATION)).thenReturn(content);
        when(access.content(content.getId())).thenReturn(content);
        when(items.findById(BANK_ITEM)).thenReturn(Optional.of(bank));
    }

    @Test
    @DisplayName("llm 4.109.0 - los terminos se guardan en la pregunta, en su copia y en el banco, y sube la revision")
    void replacingTheTermsSavesThemEverywhereAndBumpsTheRevision() {
        final ManualCorrectionEntity pending = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        pending.requestSuggestion(NOW.minusSeconds(60));
        when(corrections.findToSuggestAgain(List.of(OPEN_QUESTION), KeyTermsService.SUGGEST_AGAIN, NOW))
                .thenReturn(List.of(pending));

        final var response = service.replace(TEACHER, CORRECTION, List.of(
                new KeyTermDto("  sube ", List.of("aumenta", " aumenta ", "Sube", "")),
                new KeyTermDto("valor puntual", null)));

        assertThat(response.keyTerms()).containsExactly(new KeyTermDto("sube", List.of("aumenta")),
                new KeyTermDto("valor puntual", List.of()));
        assertThat(response.revision()).isEqualTo(1);
        assertThat(response.requested()).isEqualTo(1);
        assertThat(open.getKeyTerms()).contains("\"sube\"").contains("\"aumenta\"");
        assertThat(open.getItemVersion().getItem().getKeyTerms()).isEqualTo(open.getKeyTerms());
        assertThat(bank.getKeyTerms()).isEqualTo(open.getKeyTerms());
        assertThat(pending.getSuggestionStatus()).isEqualTo(SuggestionStatus.REQUESTED);
        assertThat(pending.getSuggestionRequestedAt()).isEqualTo(NOW);
        verify(access).requireCorrector(content, TEACHER);
    }

    @Test
    @DisplayName("llm 4.109.0 - una lista vacia vuelve a los terminos del Tema 07, pero igual cambia la clave")
    void anEmptyListClearsTheTerms() {
        open.setKeyTerms("[{\"term\":\"sube\",\"synonyms\":[]}]");

        final var response = service.replace(TEACHER, CORRECTION, List.of());

        assertThat(response.keyTerms()).isEmpty();
        assertThat(open.getKeyTerms()).isNull();
        assertThat(bank.getKeyTerms()).isNull();
        assertThat(open.getKeyTermsRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("llm 4.109.0 - una suggestion ya pedida que no tenia nada guardado se vuelve a pedir limpia")
    void aSuggestionIsRequestedAgainWithoutTheOldOne() {
        final ManualCorrectionEntity suggested = new ManualCorrectionEntity(UUID.randomUUID(), 2L, NOW);
        suggested.requestSuggestion(NOW.minusSeconds(120));
        suggested.recordSuggestion(true, "FULL_COVERAGE", false, "{}", NOW.minusSeconds(60));
        when(corrections.findToSuggestAgain(any(), any(), eq(NOW))).thenReturn(List.of(suggested));

        service.replace(TEACHER, CORRECTION, List.of(new KeyTermDto("sube", null)));

        assertThat(suggested.getSuggestionStatus()).isEqualTo(SuggestionStatus.REQUESTED);
        assertThat(suggested.getSuggestionCorrect()).isNull();
        assertThat(suggested.getSuggestionReason()).isNull();
        assertThat(suggested.getSuggestionDetail()).isNull();
        assertThat(suggested.getSuggestedAt()).isNull();
    }

    @Test
    @DisplayName("llm 4.109.0 - leer devuelve lo guardado, sin pedir nada de nuevo")
    void readingReturnsTheStoredTerms() {
        open.setKeyTerms("[{\"term\":\"sube\",\"synonyms\":[\"aumenta\"]}]");

        final var response = service.read(TEACHER, CORRECTION);

        assertThat(response.contentItemId()).isEqualTo(OPEN_QUESTION);
        assertThat(response.keyTerms()).containsExactly(new KeyTermDto("sube", List.of("aumenta")));
        assertThat(response.requested()).isZero();
        verify(corrections, never()).findToSuggestAgain(anyCollection(), any(), any());
    }

    @Test
    @DisplayName("llm 4.109.0 - una pregunta que no es abierta da 422; una correccion ajena o inexistente, 404")
    void onlyOpenQuestionsOfAKnownCorrection() {
        when(corrections.findTarget(CORRECTION)).thenReturn(Optional.of(
                new ManualCorrectionRepository.Target(EVALUATION, CHOICE_QUESTION, TEACHER, null)));
        assertThatThrownBy(() -> service.read(TEACHER, CORRECTION))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));

        when(corrections.findTarget(CORRECTION)).thenReturn(Optional.of(
                new ManualCorrectionRepository.Target(EVALUATION, 404L, TEACHER, null)));
        assertThatThrownBy(() -> service.read(TEACHER, CORRECTION))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        when(corrections.findTarget(CORRECTION)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.replace(TEACHER, CORRECTION, List.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("llm 4.109.0 - una copia sin pregunta de banco guarda los terminos solo en ella")
    void aCopyWithoutBankKeepsTheTermsToItself() {
        open.getItemVersion().getItem().setSourceItemId(null);

        service.replace(TEACHER, CORRECTION, List.of(new KeyTermDto("sube", null)));

        verify(items, never()).findById(any());
        assertThat(open.getItemVersion().getItem().getKeyTerms()).isNotNull();
    }
}
