package ar.edu.utn.frc.tup.p4.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * CI-72 - Para los tests que componen con el banco y despues responden (HU50).
 *
 * <p>Desde HU50 el contenido no apunta a la version del banco sino a su copia, asi
 * que el {@code itemVersionId} que ve el alumno, el que guarda el borrador y el que
 * se corrige es el de la copia. Estos tests arman la pregunta en el banco y
 * necesitan saber cual es esa copia.</p>
 */
public final class ComposedCopies {

    private ComposedCopies() {
    }

    /**
     * La version que quedo en el contenido al copiar una version del banco.
     *
     * @param jdbc          acceso a la base del test
     * @param contentId     el contenido compuesto
     * @param bankVersionId la version del banco que se eligio al componer
     * @return la version de la copia que usa el contenido
     */
    public static long versionIn(final JdbcTemplate jdbc, final UUID contentId, final long bankVersionId) {
        return jdbc.queryForObject("SELECT ci.item_version_id FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id "
                + "JOIN teoricos.items i ON i.id = v.item_id "
                + "WHERE ci.content_id = ? AND i.source_item_version_id = ?", Long.class, contentId, bankVersionId);
    }

    /**
     * Borra las copias de una pregunta del banco. Va despues de borrar los
     * {@code content_items} que las usan y antes de borrar la pregunta.
     *
     * @param jdbc       acceso a la base del test
     * @param bankItemId la pregunta del banco
     */
    public static void deleteCopiesOf(final JdbcTemplate jdbc, final long bankItemId) {
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE source_item_id = ?)", bankItemId);
        jdbc.update("DELETE FROM teoricos.items WHERE source_item_id = ?", bankItemId);
    }
}
