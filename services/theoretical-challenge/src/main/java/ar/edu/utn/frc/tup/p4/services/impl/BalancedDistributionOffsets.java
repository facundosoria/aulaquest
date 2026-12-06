package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Reparto equitativo: el conteo con el que arranca cada pregunta de una regla equitativa al componer.
 *
 * <p>Una pregunta que ya estaba en una regla del contenido anterior conserva su desplazamiento. Una que entra
 * vale igual que la menos recibida de las que siguen: si las que estaban van 20, 20 y 18, la nueva arranca en 18
 * y el reparto sigue parejo entre todas. Si ninguna seguia, todas arrancan en 0.</p>
 *
 * <p>Se calcula en la composicion, que tiene bloqueado en exclusivo al dueno del desafio: ninguna apertura
 * cuenta mientras tanto. El desplazamiento nunca viene del cliente.</p>
 */
final class BalancedDistributionOffsets {

    private BalancedDistributionOffsets() {
    }

    /**
     * Pone el desplazamiento de cada pregunta de las reglas equitativas del contenido nuevo.
     *
     * @param composed el contenido que se esta componiendo, con sus reglas y preguntas
     * @param previous el contenido vigente antes de esta composicion
     * @param received lo recibido por pregunta de origen en todo el desafio
     */
    static void assign(final ContentEntity composed, final ContentEntity previous, final Map<Long, Long> received) {
        // Las preguntas que ya estaban en alguna regla, con su desplazamiento.
        final Map<Long, Integer> carried = previous.getItems().stream()
                .filter(item -> !item.isDeleted() && item.getDrawRule() != null)
                .collect(Collectors.toMap(ContentItemEntity::originItemId, ContentItemEntity::getDistributionOffset,
                        (first, second) -> first));
        for (final ContentDrawRuleEntity rule : composed.getDrawRules()) {
            if (rule.isDeleted() || !rule.isBalanced()) {
                continue;
            }
            final List<ContentItemEntity> members = composed.getItems().stream()
                    .filter(item -> rule.equals(item.getDrawRule())).toList();
            members.stream().filter(item -> carried.containsKey(item.originItemId()))
                    .forEach(item -> item.setDistributionOffset(carried.get(item.originItemId())));
            final long floor = members.stream().filter(item -> carried.containsKey(item.originItemId()))
                    .mapToLong(item -> item.effectiveCount(received)).min().orElse(0L);
            members.stream().filter(item -> !carried.containsKey(item.originItemId()))
                    .forEach(item -> item.setDistributionOffset(
                            Math.toIntExact(floor - received.getOrDefault(item.originItemId(), 0L))));
        }
    }
}
