package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.entities.ChestAttemptEntity;

/**
 * Lectura del reparto guardado, para que un test o un escenario elijan a propósito
 * dos cartas que formen pareja o que no.
 * @param attempt intento ya repartido
 */
public record ChestBoard(ChestAttemptEntity attempt) {

    /**
     * Posición de la otra carta del mismo símbolo.
     * @param index posición de una carta
     * @return posición de su pareja
     */
    public int pairOf(int index) {
        String symbol = attempt.symbolAt(index);
        for (int position = 0; position < ChestDeck.SIZE; position++) {
            if (position != index && attempt.symbolAt(position).equals(symbol)) {
                return position;
            }
        }
        throw new IllegalStateException("La carta " + index + " no tiene pareja");
    }

    /**
     * Posición de una carta que no forma pareja.
     * @param index posición de una carta
     * @return posición de una carta de otro símbolo
     */
    public int mismatchOf(int index) {
        String symbol = attempt.symbolAt(index);
        for (int position = 0; position < ChestDeck.SIZE; position++) {
            if (!attempt.symbolAt(position).equals(symbol)) {
                return position;
            }
        }
        throw new IllegalStateException("El mazo tiene un solo símbolo");
    }
}
