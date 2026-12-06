package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.ItemEffects;
import com.utn.tpi.roadmap.models.NodeType;
import org.springframework.stereotype.Service;

/**
 * Resuelve los parámetros efectivos de desafío de un nodo para el Motor.
 * Precedencia: override del nodo &gt; versión anclada del desafío en Motor. Cuando el
 * nodo no tiene override el parámetro viaja {@code null} y la decisión vuelve al
 * desafío; el tope PAR-13 de la cohorte se aplica siempre después y nunca lo
 * supera el nodo.
 *
 * <p>Roadmap no calcula XP final ni multiplica por dificultad: el XP base lo
 * resuelve Motor desde PAR-01. {@code is_exam} se deriva de {@link NodeType#EXAM};
 * no existe columna propia.</p>
 *
 * <p>Los defaults locales de {@link ChallengeDefaultsProperties} ya no se aplican:
 * reemplazaban la versión anclada del desafío con valores operativos de Roadmap.
 * La clase y sus claves de configuración se conservan por compatibilidad.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class ChallengeParameterResolver {

    /**
     * Resuelve los parámetros efectivos del nodo sin tope de cohorte.
     * @param node nodo persistido del roadmap
     * @return parámetros efectivos con {@code null} explícito cuando no hay override
     */
    public ChallengeParameters resolve(NodeEntity node) {
        return resolve(node, null);
    }

    /**
     * Resuelve los parámetros efectivos del nodo aplicando el tope PAR-13 de la cohorte.
     * <p>El valor efectivo es el override del nodo acotado al máximo de la cohorte. Si
     * el nodo no tiene override, el techo de la cohorte es el valor que viaja al Motor;
     * si tampoco se conoce PAR-13, viaja {@code null} y decide el desafío.</p>
     * @param node nodo persistido del roadmap
     * @param cohortMaxRetries tope PAR-13 de la cohorte, o {@code null} si no se conoce
     * @return parámetros efectivos con {@code null} explícito cuando no hay valor
     */
    public ChallengeParameters resolve(NodeEntity node, Integer cohortMaxRetries) {
        return new ChallengeParameters(
                allowedRetries(node, cohortMaxRetries),
                node.getTimeLimitMinutes(),
                ItemEffects.toWire(node.getAllowedItemEffects()),
                node.getType() == NodeType.EXAM,
                node.getDifficulty(),
                node.getUsesAi(),
                AiRoles.toWire(node.getAiRoles()),
                itemsAllowed(node));
    }

    /**
     * Decisión explícita del nodo sobre ítems: sin override no se informa (hereda), lista
     * vacía apaga los ítems y una lista no vacía decidida por el docente los habilita (el Motor
     * reemplaza la lista). Una lista no vacía anterior al contrato de reemplazo solo estrechaba:
     * no se informa y el Motor sigue intersectando.
     * @param node nodo
     * @return la decisión del nodo, o null si hereda
     */
    private static Boolean itemsAllowed(NodeEntity node) {
        String storedEffects = node.getAllowedItemEffects();
        if (storedEffects == null) {
            return null;
        }
        // Un examen nunca habilita ítems, aunque la fila guardada traiga efectos.
        if (storedEffects.isBlank() || node.getType() == NodeType.EXAM) {
            return false;
        }
        return node.isItemEffectsDecided() ? Boolean.TRUE : null;
    }

    /**
     * Solo el {@code allowed_retries} de {@link #resolve(NodeEntity, Integer)}: el mapa
     * lo manda al Motor sin armar el resto de los parámetros (#438).
     * @param node nodo persistido del roadmap
     * @param cohortMaxRetries tope PAR-13 de la cohorte, o {@code null} si no se conoce
     * @return el override del nodo acotado, o {@code null} si el nodo no pide reintentos
     */
    public Integer allowedRetries(NodeEntity node, Integer cohortMaxRetries) {
        return capRetries(node.getAllowedRetries(), cohortMaxRetries);
    }

    /**
     * Acota con PAR-13 el valor pedido por el nodo. Sin override propio viaja {@code null}:
     * el Motor aplica el techo sobre el valor de la versión anclada, así que mandar el techo
     * como valor del nodo reemplazaría al desafío en vez de sólo acotarlo.
     * @param retries valor pedido por el nodo, puede ser {@code null}
     * @param maxRetries techo de la cohorte, puede ser {@code null}
     * @return el menor de ambos, o {@code null} cuando el nodo no pide reintentos
     */
    private static Integer capRetries(Integer retries, Integer maxRetries) {
        if (retries == null) {
            return null;
        }
        return maxRetries == null ? retries : Math.min(retries, maxRetries);
    }
}
