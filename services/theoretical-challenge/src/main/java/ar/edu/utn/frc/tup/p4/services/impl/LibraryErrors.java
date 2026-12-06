package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * D24 T-R4 - Los rechazos de la biblioteca del curso.
 *
 * <p>Un curso del que no se es docente, y un criterio o una rubrica de la ruta inexistente, de otro curso o dada de
 * baja, dan el mismo 404 (HU11, D8): no revelan que ids existen. Un criterio que nombra el cuerpo de una rubrica es
 * otra cosa: el docente ya paso el control del curso, y el front tiene que saber que campo arreglar. Por eso sale
 * con su campo y su codigo, y con 422 y no 404.</p>
 */
final class LibraryErrors {

    private LibraryErrors() {
    }

    /**
     * Lo que recibe quien no es docente del curso, o pide por la ruta algo que no esta en su biblioteca.
     *
     * @return 404
     */
    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe en la biblioteca del curso");
    }

    /**
     * Un criterio de una rubrica apunta a un criterio guardado que no esta en la biblioteca del curso.
     *
     * @param kind  criterio o penalizacion: decide el campo y el codigo
     * @param index el lugar del criterio en el pedido, base 0
     * @return 422 con el campo que lo causa
     */
    static ResponseStatusException criterionNotFound(final LibraryKind kind, final int index) {
        return new FieldRuleViolationException(HttpStatus.UNPROCESSABLE_CONTENT, kind.idAt(index),
                kind.code("not_found"));
    }

    /**
     * Un criterio de una rubrica nombra un criterio guardado sin decir de que version partio.
     *
     * @param kind  criterio o penalizacion: decide el campo y el codigo
     * @param index el lugar del criterio en el pedido, base 0
     * @return 400 con el campo que falta
     */
    static ResponseStatusException criterionVersionRequired(final LibraryKind kind, final int index) {
        return new FieldRuleViolationException(HttpStatus.BAD_REQUEST, kind.versionAt(index),
                kind.code("version_required"));
    }

    /**
     * La version de la que dice partir la rubrica no existe para ese criterio.
     *
     * @param kind  criterio o penalizacion: decide el campo y el codigo
     * @param index el lugar del criterio en el pedido, base 0
     * @return 422 con el campo que lo causa
     */
    static ResponseStatusException criterionVersionNotFound(final LibraryKind kind, final int index) {
        return new FieldRuleViolationException(HttpStatus.UNPROCESSABLE_CONTENT, kind.versionAt(index),
                kind.code("version_not_found"));
    }

    /**
     * La rubrica cambia el texto de una version vieja del criterio: otro docente lo edito despues.
     *
     * @param kind    criterio o penalizacion: decide el campo y el codigo
     * @param index   el lugar del criterio en el pedido, base 0
     * @param current la version vigente, para que el front la relea
     * @return 409 con el campo y la version vigente
     */
    static ResponseStatusException criterionVersionStale(final LibraryKind kind, final int index, final int current) {
        return new FieldRuleViolationException(HttpStatus.CONFLICT, kind.versionAt(index),
                kind.code("version_stale"), Map.of("currentVersion", current));
    }

    /**
     * H-39: ya hay un criterio vivo del curso con esa clave; dos criterios con la misma clave no se distinguen en la
     * biblioteca. Las claves de penalizaciones son otra biblioteca: no chocan con las de criterios.
     *
     * @param kind criterio o penalizacion: decide el codigo
     * @return 409 con el campo {@code key}
     */
    static ResponseStatusException keyTaken(final LibraryKind kind) {
        return new FieldRuleViolationException(HttpStatus.CONFLICT, "key", kind.code("key_taken"));
    }

    /**
     * DOC-02: impide reemplazar una version que cambio desde que el cliente la leyo.
     * @param expected version opcional del cliente
     * @param current version vigente leida bajo el lock de cabecera
     */
    static void requireExpectedVersion(final Integer expected, final int current) {
        if (expected != null && expected != current) {
            throw new FieldRuleViolationException(HttpStatus.CONFLICT, "expected_version", "library.version_stale",
                    Map.of("currentVersion", current));
        }
    }
}
