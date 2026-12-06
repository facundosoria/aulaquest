package com.utn.tpi.roadmap.rules;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Validaciones de la forma de una regla combinada antes de guardarla (HU-58 y
 * HU-59, T-58.2 y T-59.1). No toca la base ni mira el resto del grafo.
 * <ul>
 *   <li>Un grupo sin operandos ni XP mínimo no exige nada: se rechaza (400).</li>
 *   <li>El XP mínimo no puede ser negativo (400).</li>
 *   <li>Un mismo elemento no se repite en el mismo grupo (400).</li>
 *   <li>El anidamiento tiene un tope configurable para no armar reglas ilegibles (400).</li>
 * </ul>
 * Los ciclos no se deciden acá: los decide {@code DependencyGraphService}, el
 * único lugar que mezcla nodos, secciones y la contención de subsecciones.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RuleTreeValidator {

    /** Límites de las reglas, de configuración externa. */
    private final RuleProperties properties;

    /** Dynamic override; a single read is used throughout one validation. */
    private final DynamicParameterCache parameters;

    /**
     * Valida la forma de la regla.
     * @param root grupo raíz de la regla
     * @throws ApiException 400 si algún grupo está vacío, tiene XP negativo,
     *         repite un operando o la regla es más honda que el tope configurado
     */
    public void validateShape(RuleGroup root) {
        int maximum = parameters.integer(ParameterCatalog.MAX_DEPTH, properties.maxDepth());
        if (root.depth() > maximum) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.too-deep", maximum);
        }
        checkGroup(root);
    }

    private void checkGroup(RuleGroup group) {
        if (group.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.empty-group");
        }
        if (group.minXp() != null && group.minXp() < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.min-xp-negative", group.minXp());
        }
        Set<UUID> seen = new HashSet<>();
        for (RuleNode operand : group.operands()) {
            if (operand instanceof RuleLeaf leaf) {
                if (!seen.add(leaf.elementId())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "rule.duplicate-operand", leaf.elementId());
                }
            } else {
                checkGroup((RuleGroup) operand);
            }
        }
    }
}
