package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * D23: editar la copia anterior cambia la clave con la que se corrige, tambien la de un intento que todavia
 * esta abierto. Cambiar el tipo de la pregunta lo dejaria sin forma de acertar la version que vio, asi que con
 * intentos abiertos solo se admiten ediciones del mismo tipo. Sin intentos abiertos (solo entregas) el cambio
 * de tipo se recalcula como cualquier otro.
 *
 * <p>Es la misma regla para el guardado del cuestionario y para la vista previa conjunta, que tiene que
 * responder lo mismo que el {@code PUT} (d23-edicion-con-entregas.md).</p>
 */
@Component
@RequiredArgsConstructor
public class OpenAttemptTypeGuard {

    /** D23: la clave sola; el texto va en los diccionarios del front. */
    static final String TYPE_CHANGE_WITH_OPEN_ATTEMPTS = "question_edits: content.edit.type_change_with_open_attempts";

    /** Si el desafio tiene intentos abiertos. */
    private final ContentEditability editability;

    /** Las versiones de cada pregunta, para conocer su tipo vigente. */
    private final ItemVersionRepository versions;

    /** Los contenidos que usan una pregunta. */
    private final ContentRepository contents;

    /**
     * Rechaza el cambio de tipo cuando el desafio del cuestionario tiene intentos abiertos.
     *
     * @param organizationId HU112: organization of the content
     * @param challengeId el desafio del cuestionario
     * @param edits       las preguntas guardadas que cambiaron
     * @throws ResponseStatusException 409 si hay intentos abiertos y una edicion cambia el tipo
     */
    public void requireSameTypeInChallenge(final UUID organizationId, final UUID challengeId,
                                          final List<QuestionEdit> edits) {
        if (edits.isEmpty() || editability.attempts(organizationId, challengeId).open() == 0) {
            return;
        }
        edits.forEach(this::requireSameType);
    }

    /**
     * Lo mismo para la vista previa, que no sabe de que desafio es cada pregunta: lo busca en los contenidos
     * vigentes que la usan.
     *
     * @param organizationId HU112: caller organization
     * @param edits las preguntas guardadas que cambiaron
     * @throws ResponseStatusException 409 si algun desafio que la usa tiene intentos abiertos y cambia el tipo
     */
    public void requireSameTypeWherever(final UUID organizationId, final List<QuestionEdit> edits) {
        for (final QuestionEdit edit : edits) {
            final Set<UUID> challenges = contents.findAllById(
                            contents.findActiveIdsUsingItemAndOrganizationId(edit.itemId(), organizationId)).stream()
                    .map(ContentEntity::getChallengeId).collect(Collectors.toSet());
            if (hasOpenAttempts(organizationId, challenges)) {
                requireSameType(edit);
            }
        }
    }

    private boolean hasOpenAttempts(final UUID organizationId, final Collection<UUID> challenges) {
        return challenges.stream().anyMatch(challenge -> editability.attempts(organizationId, challenge).open() > 0);
    }

    private void requireSameType(final QuestionEdit edit) {
        final ItemVersionEntity latest = versions.findAllByItemIdOrderByVersionNumberAsc(edit.itemId()).getLast();
        if (latest.getType() != edit.question().getType()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, TYPE_CHANGE_WITH_OPEN_ATTEMPTS);
        }
    }
}
