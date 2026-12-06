package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * D23 (D-B): la cadena de copias anteriores de una pregunta, sin base de datos. Cada copia sale de la version de
 * la anterior; la de la entrega se corrige, la que no tiene intentos se saltea, y la cadena no sale del desafio.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EarlierQuestionCopiesTest {

    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-17T00:00:00Z");
    private static final UUID CHALLENGE = UUID.randomUUID();

    @Mock
    private ItemRepository items;
    @Mock
    private ItemVersionRepository versions;
    @Mock
    private ContentRepository contents;
    @Mock
    private ContentEditability editability;

    private EarlierQuestionCopies copies;
    private final Map<UUID, ContentEntity> contentById = new HashMap<>();
    private final Map<Long, List<UUID>> contentsOfItem = new HashMap<>();
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        copies = new EarlierQuestionCopies(items, versions, contents, editability);
        when(contents.findActiveIdsUsingItemAndOrganizationId(anyLong(), eq(ORGANIZATION)))
                .thenAnswer(call -> contentsOfItem.getOrDefault(call.<Long>getArgument(0), List.of()));
        when(contents.findAllById(anyCollection())).thenAnswer(call -> {
            final List<ContentEntity> found = new ArrayList<>();
            call.<Iterable<UUID>>getArgument(0).forEach(id -> found.add(contentById.get(id)));
            return found;
        });
    }

    @Test
    @DisplayName("D23 (D-B): devuelve la copia de la primera version que tiene la entrega")
    void returnsTheCopyOfTheFirstVersionWithASubmission() {
        final ItemEntity bank = bankQuestion();
        final ItemEntity answered = copyOf(bank, contentWithAttempts(CHALLENGE));
        final ItemEntity current = copyOf(answered, contentWithoutAttempts(CHALLENGE));

        assertThat(copies.withAttempts(ORGANIZATION, current)).containsExactly(answered);
    }

    @Test
    @DisplayName("D23 (D-B): saltea la copia del medio sin intentos y sigue hasta la que tiene la entrega")
    void skipsTheMiddleCopyWithoutAttempts() {
        final ItemEntity answered = copyOf(bankQuestion(), contentWithAttempts(CHALLENGE));
        final ItemEntity middle = copyOf(answered, contentWithoutAttempts(CHALLENGE));
        final ItemEntity current = copyOf(middle, contentWithoutAttempts(CHALLENGE));

        assertThat(copies.withAttempts(ORGANIZATION, current)).containsExactly(answered);
    }

    @Test
    @DisplayName("D23 (D-B): no sale del desafio aunque la copia de otro desafio tenga entregas")
    void stopsAtACopyOfAnotherChallenge() {
        final ItemEntity foreign = copyOf(bankQuestion(), contentWithAttempts(UUID.randomUUID()));
        final ItemEntity current = copyOf(foreign, contentWithoutAttempts(CHALLENGE));

        assertThat(copies.withAttempts(ORGANIZATION, current)).isEmpty();
    }

    @Test
    @DisplayName("D23 (D-B): se detiene en la pregunta del banco, que se edita por el banco")
    void stopsAtTheBankQuestion() {
        final ItemEntity current = copyOf(bankQuestion(), contentWithAttempts(CHALLENGE));

        assertThat(copies.withAttempts(ORGANIZATION, current)).isEmpty();
    }

    private ItemEntity bankQuestion() {
        final ItemEntity bank = new ItemEntity(ORGANIZATION, "profesor", NOW);
        bank.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{}", "{}", NOW);
        return saved(bank);
    }

    /** Una copia de la ultima version de la pregunta dada, usada por el contenido dado. */
    private ItemEntity copyOf(final ItemEntity source, final UUID content) {
        final ItemEntity copy = saved(ItemEntity.copyOf(source.getLatestVersion(), "profesor", NOW));
        contentsOfItem.put(copy.getId(), List.of(content));
        return copy;
    }

    private ItemEntity saved(final ItemEntity item) {
        ReflectionTestUtils.setField(item, "id", nextId++);
        for (final ItemVersionEntity version : item.getVersions()) {
            ReflectionTestUtils.setField(version, "id", nextId++);
            when(versions.findById(version.getId())).thenReturn(Optional.of(version));
        }
        when(items.findByIdAndOrganizationIdAndDeletedAtIsNull(item.getId(), ORGANIZATION))
                .thenReturn(Optional.of(item));
        return item;
    }

    private UUID contentWithAttempts(final UUID challenge) {
        final UUID id = content(challenge);
        when(editability.hasAttemptsIn(List.of(id))).thenReturn(true);
        return id;
    }

    private UUID contentWithoutAttempts(final UUID challenge) {
        return content(challenge);
    }

    private UUID content(final UUID challenge) {
        final ContentEntity content = new ContentEntity(ORGANIZATION, UUID.randomUUID(), "profesor", NOW);
        content.setChallengeId(challenge);
        contentById.put(content.getId(), content);
        return content.getId();
    }
}
