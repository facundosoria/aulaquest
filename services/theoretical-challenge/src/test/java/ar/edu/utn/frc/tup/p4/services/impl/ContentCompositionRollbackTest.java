package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HU14 - Que el "todo o nada" sea de verdad, y no solo que el rechazo llegue
 * antes de guardar.
 *
 * <p>Sin {@code @Transactional} de test a proposito: con el, la transaccion es
 * la del test y nunca se confirma, asi que "no quedo nada" seria cierto tambien
 * si el rollback no funcionara. Aca cada llamada abre y cierra la transaccion
 * del servicio, como en produccion, y lo que se mira es lo que quedo commiteado
 * despues.</p>
 *
 * <p>El caso elegido es una violacion que ocurre <em>durante el flush</em>, ya
 * empezado el guardado: dos preguntas en la misma posicion. Por HTTP no llega
 * nunca --la validacion del pedido lo corta antes (ver ContentControllerTest)--
 * y justamente por eso sirve: prueba que la unica barrera que queda, la de la
 * base, frena el guardado a medias.</p>
 */
@SpringBootTest
class ContentCompositionRollbackTest {

    private static final String TEACHER = "42";

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private ContentRepository contentRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.content_items");
        jdbc.update("DELETE FROM teoricos.contents");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("Una violacion durante el guardado no deja el contenido a medias")
    void aFailureWhileSavingLeavesNothingBehind() {
        ItemVersionEntity first = ownQuestion("Que es un puerto");
        ItemVersionEntity second = ownQuestion("Que es un adaptador");

        assertThrows(DataIntegrityViolationException.class,
                () -> composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(java.util.UUID.randomUUID(), List.of(
                        new ContentItemRequest(first.getId(), 1, new BigDecimal("50.00")),
                        new ContentItemRequest(second.getId(), 1, new BigDecimal("50.00"))))));

        assertEquals(0, contentRepository.count(), "quedo un contenido de una composicion que fallo");
        // HU50: las copias se guardan en la misma transaccion, asi que tampoco quedan.
        assertEquals(2, itemRepository.count(), "quedo una copia de una composicion que fallo");
    }

    @Test
    @DisplayName("Una composicion valida si queda commiteada")
    void aValidCompositionIsActuallyCommitted() {
        ItemVersionEntity only = ownQuestion("Para que sirve una migracion");

        composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(java.util.UUID.randomUUID(), List.of(
                new ContentItemRequest(only.getId(), 1, new BigDecimal("100.00")))));

        assertEquals(1, contentRepository.count());
    }

    private ItemVersionEntity ownQuestion(final String statement) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion(statement, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", now);
        return itemRepository.save(item).getLatestVersion();
    }
}
