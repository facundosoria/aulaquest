package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ContentEditor;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * La edicion del cuestionario es todo o nada de verdad: la baja del contenido anterior y los cambios
 * de sus preguntas se deshacen si el reemplazo se rechaza.
 *
 * <p>Sin {@code @Transactional} de test a proposito, como {@link ContentCompositionRollbackTest}: con el,
 * la transaccion es la del test y lo que se hizo antes del rechazo se seguiria viendo. Aca cada llamada
 * abre y cierra la transaccion del servicio, como en produccion.</p>
 */
@SpringBootTest
class ContentEditRollbackTest {

    private static final String TEACHER = "prof-edicion-rollback";

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ContentEditor editor;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private UUID challenge;
    private Long bankItem;
    private UUID original;

    @BeforeEach
    void setUp() {
        challenge = UUID.randomUUID();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", Instant.now());
        final ItemEntity saved = itemRepository.saveAndFlush(item);
        bankItem = saved.getId();
        original = composer.compose(TestOrganizations.PRIMARY, TEACHER,
                request(saved.getLatestVersion().getId(), "100")).contentId();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE source_item_id = ? OR id = ?)", bankItem, bankItem);
        ComposedCopies.deleteCopiesOf(jdbc, bankItem);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", bankItem);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", bankItem);
    }

    @Test
    @DisplayName("Puntajes que no suman 100: el contenido anterior sigue vigente y su pregunta no cambia")
    void aRejectedEditLeavesTheContentAndItsQuestionAsTheyWere() {
        final long copyVersion = jdbc.queryForObject(
                "SELECT item_version_id FROM teoricos.content_items WHERE content_id = ?", Long.class, original);
        final long copy = jdbc.queryForObject(
                "SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class, copyVersion);

        final EditContentRequest editRequest = new EditContentRequest(request(copyVersion, "90"),
                List.of(new QuestionEdit(copy, statement("Que es un puerto TCP"))));
        assertThrows(TheoryException.class, () -> editor.edit(TestOrganizations.PRIMARY, TEACHER, original, editRequest));

        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "SELECT deleted_at IS NULL FROM teoricos.contents WHERE id = ?", Boolean.class, original));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", Integer.class, challenge));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class, copy),
                "quedo la version nueva de una pregunta cuya edicion se rechazo");
    }

    private ComposeContentRequest request(final long versionId, final String points) {
        return new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(versionId, 1, new BigDecimal(points))));
    }

    private ItemRequestDto statement(final String text) {
        return ItemRequestDto.builder().statement(text).type(ItemType.MULTIPLE_CHOICE)
                .payload(mapper.readTree("{\"options\":[\"a\",\"b\"]}"))
                .criterion(mapper.readTree("{\"correct_index\":0}"))
                .build();
    }
}
