package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ContentEditability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * D23 (D-B) - Las copias anteriores de una pregunta de cuestionario que todavia contestan intentos.
 *
 * <p>Cada edicion del cuestionario copia sus preguntas: la copia nueva recuerda la version de la que salio
 * ({@code source_item_version_id}), asi que las copias de una misma pregunta forman una cadena hacia atras
 * hasta la pregunta del banco. El {@code PUT} nombra solo la copia del contenido que reemplaza; si la clave
 * se corrigiera solo ahi, una segunda edicion no llegaria a las entregas de la primera version. D-B pide
 * que una clave corregida recalcule a todos los alcanzados, asi que la edicion, su vista previa conjunta y
 * el impacto por pregunta leen la cadena con esta misma clase.</p>
 *
 * <p>La cadena se limita al desafio de la copia nombrada: un profesor puede componer un desafio con una copia
 * suya de otro desafio, y corregir la clave de uno no tiene que mover las notas del otro. Se detiene en la
 * pregunta del banco (que se edita por el banco, no por el cuestionario) o al salir del desafio, y saltea las
 * copias de contenidos dados de baja o sin intentos: nadie contesto esas copias.</p>
 */
@Component
@RequiredArgsConstructor
public class EarlierQuestionCopies {

    /** Las copias y la pregunta del banco de la cadena. */
    private final ItemRepository items;

    /** De que copia es cada version de la que salio otra. */
    private final ItemVersionRepository versions;

    /** Los contenidos vigentes que usan una copia, y de que desafio son. */
    private final ContentRepository contents;

    /** Si un contenido todavia tiene intentos abiertos o entregas. */
    private final ContentEditability editability;

    /**
     * Las copias anteriores a la nombrada, de la mas nueva a la mas vieja, que siguen en un contenido vigente con
     * intentos del mismo desafio.
     *
     * @param organizationId HU112: the caller's organization
     * @param copy           la copia que nombra la edicion
     * @return las copias anteriores con intentos; vacia si no hay ninguna
     */
    public List<ItemEntity> withAttempts(final UUID organizationId, final ItemEntity copy) {
        final Set<UUID> challenges = challengesUsing(organizationId, copy.getId());
        final List<ItemEntity> earlier = new ArrayList<>();
        if (challenges.isEmpty()) {
            return earlier;
        }
        final Set<Long> seen = new HashSet<>();
        seen.add(copy.getId());
        Optional<ItemEntity> previous = previousCopy(organizationId, copy);
        while (previous.isPresent() && seen.add(previous.get().getId())) {
            final ItemEntity candidate = previous.get();
            final List<UUID> using = contentsOf(organizationId, candidate.getId(), challenges);
            if (using.isEmpty() && !challengesUsing(organizationId, candidate.getId()).isEmpty()) {
                // La copia es de otro desafio: la cadena sale del que se edita y termina aca.
                break;
            }
            if (editability.hasAttemptsIn(using)) {
                earlier.add(candidate);
            }
            previous = previousCopy(organizationId, candidate);
        }
        return earlier;
    }

    /**
     * La copia de la que salio otra, o vacio si salio de la pregunta del banco.
     *
     * @param organizationId HU112: the caller's organization
     * @param copy           la copia
     * @return la copia anterior, viva y de la organizacion
     */
    private Optional<ItemEntity> previousCopy(final UUID organizationId, final ItemEntity copy) {
        if (!copy.isCopy() || copy.getSourceItemVersionId() == null) {
            return Optional.empty();
        }
        return versions.findById(copy.getSourceItemVersionId())
                .map(ItemVersionEntity::getItem)
                .filter(ItemEntity::isCopy)
                .flatMap(item -> items.findByIdAndOrganizationIdAndDeletedAtIsNull(item.getId(), organizationId));
    }

    /**
     * Los desafios de los contenidos vigentes que usan una copia.
     *
     * @param organizationId HU112: the caller's organization
     * @param copyId         la copia
     * @return los desafios; vacio si ningun contenido vigente la usa
     */
    private Set<UUID> challengesUsing(final UUID organizationId, final Long copyId) {
        final Set<UUID> challenges = new HashSet<>();
        contents.findAllById(contents.findActiveIdsUsingItemAndOrganizationId(copyId, organizationId))
                .forEach(content -> challenges.add(content.getChallengeId()));
        return challenges;
    }

    /**
     * Los contenidos vigentes que usan una copia y son de alguno de los desafios dados.
     *
     * @param organizationId HU112: the caller's organization
     * @param copyId         la copia
     * @param challenges     los desafios de la copia nombrada
     * @return los contenidos del mismo desafio que usan la copia
     */
    private List<UUID> contentsOf(final UUID organizationId, final Long copyId, final Set<UUID> challenges) {
        return contents.findAllById(contents.findActiveIdsUsingItemAndOrganizationId(copyId, organizationId))
                .stream()
                .filter(content -> challenges.contains(content.getChallengeId()))
                .map(ContentEntity::getId)
                .toList();
    }
}
