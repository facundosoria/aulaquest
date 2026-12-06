package com.utn.tpi.roadmap.clients.backoffice;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * PAR-09: curva de niveles del contrato Backoffice. Acepta las dos formas del
 * valor — lista de objetos ({@code [{level, xpRequired}]} o
 * {@code [{nivel, xpRequerida}]}) y mapa {@code {level_1: 0, level_2: 500, ...}}
 * — y valida el tope, la continuidad y el crecimiento estricto. El nivel se lee
 * de su número, nunca del texto de la clave: en jsonb las claves no conservan
 * orden y {@code level_10} quedaría antes de {@code level_2}.
 */
public final class ParLevelCurve {

    /** Tope de niveles soportado por Backoffice. */
    static final int MAX_LEVELS = 200;

    private ParLevelCurve() {
    }

    /**
     * Parsea y valida el valor crudo de PAR-09.
     * @param value valor tal cual lo publica Backoffice
     * @return la curva ordenada por número de nivel
     */
    public static List<ParLevel> parse(JsonNode value) {
        List<ParLevel> levels = raw(value);
        if (levels.isEmpty() || levels.size() > MAX_LEVELS) {
            throw new ParUnavailableException("PAR-09 trae " + levels.size() + " niveles, se esperan 1 a "
                    + MAX_LEVELS);
        }
        levels.sort(Comparator.comparingInt(ParLevel::level));
        for (int i = 0; i < levels.size(); i++) {
            if (levels.get(i).level() != i + 1) {
                throw new ParUnavailableException("PAR-09 espera el nivel " + (i + 1) + " en la posición " + i);
            }
        }
        List<Integer> thresholds = levels.stream().map(ParLevel::xpRequired).toList();
        if (thresholds.get(0) != 0) {
            throw new ParUnavailableException("PAR-09 no arranca en 0");
        }
        for (int i = 1; i < thresholds.size(); i++) {
            if (thresholds.get(i) <= thresholds.get(i - 1)) {
                throw new ParUnavailableException("PAR-09 no es estrictamente ascendente");
            }
        }
        return List.copyOf(levels);
    }

    /**
     * Lee las dos formas posibles sin ordenar ni validar la secuencia.
     * @param value valor crudo de PAR-09
     * @return niveles, sin ordenar
     */
    private static List<ParLevel> raw(JsonNode value) {
        List<ParLevel> levels = new ArrayList<>();
        if (value.isArray()) {
            for (JsonNode entry : value) {
                levels.add(new ParLevel(
                        nonNegative(entry, "level", "nivel"),
                        nonNegative(entry, "xpRequired", "xpRequerida")));
            }
            return levels;
        }
        if (value.isObject()) {
            value.fields().forEachRemaining(field -> {
                String digits = field.getKey().replaceAll("\\D+", "");
                if (!digits.isEmpty() && field.getValue().isInt() && field.getValue().asInt() >= 0) {
                    levels.add(new ParLevel(Integer.parseInt(digits), field.getValue().asInt()));
                }
            });
            return levels;
        }
        throw new ParUnavailableException("PAR-09 no es lista ni mapa: " + value.getNodeType());
    }

    /**
     * Entero no negativo, aceptando el nombre del contrato o su alias.
     * @param node objeto del contrato
     * @param field campo primario (contrato)
     * @param alias nombre alternativo del mismo campo
     * @return el valor validado
     */
    private static int nonNegative(JsonNode node, String field, String alias) {
        JsonNode value = node.has(field) ? node.get(field) : node.path(alias);
        if (!value.isInt() || value.asInt() < 0) {
            throw new ParUnavailableException("Campo " + field + " inválido en PAR-09");
        }
        return value.asInt();
    }
}
