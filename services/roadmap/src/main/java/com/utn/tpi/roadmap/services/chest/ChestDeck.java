package com.utn.tpi.roadmap.services.chest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Mazo del cofre: dos cartas de cada símbolo. Los ids de los símbolos son los que el
 * front usa para elegir la imagen de cada carta.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChestDeck {

    /** Símbolos del mazo. */
    public static final List<String> SYMBOLS = List.of("kotlin", "go", "typescript", "javascript", "csharp", "python",
            "sql", "php", "rust", "neo4j", "mongodb", "java", "css", "html");

    /** Copias de cada símbolo. */
    private static final int COPIES = 2;

    /** Cantidad total de cartas. */
    public static final int SIZE = SYMBOLS.size() * COPIES;

    private ChestDeck() {
    }

    /**
     * Cartas en el orden fijo de la vista previa, que no revela el reparto.
     * @return los símbolos, con cada pareja junta
     */
    public static List<String> preview() {
        List<String> cards = new ArrayList<>(SIZE);
        SYMBOLS.forEach(symbol -> cards.addAll(Collections.nCopies(COPIES, symbol)));
        return List.copyOf(cards);
    }

    /**
     * Baraja el mazo.
     * @param random fuente de azar; en producción no debe ser predecible
     * @return los símbolos en orden de posición
     */
    public static List<String> shuffled(Random random) {
        List<String> cards = new ArrayList<>(preview());
        Collections.shuffle(cards, random);
        return List.copyOf(cards);
    }
}
