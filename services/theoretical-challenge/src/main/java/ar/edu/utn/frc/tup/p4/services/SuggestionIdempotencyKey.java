package ar.edu.utn.frc.tup.p4.services;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * HU91-CA6 (#10479): la {@code Idempotency-Key} del pedido de sugerencia al Tema 07.
 *
 * <p>Es un UUID v5 (RFC 9562) del {@code evaluation_item_id} de la respuesta: la misma respuesta da siempre
 * la misma clave, asi un reintento no duplica la sugerencia y no hace falta guardar la clave aparte. El
 * espacio de nombres es propio de este pedido, para que la misma fila no choque con otra clave derivada.</p>
 *
 * <p>No revela nada del alumno: el id de {@code evaluation_item} es interno, y el SHA-1 no se puede
 * invertir para recuperarlo.</p>
 */
public final class SuggestionIdempotencyKey {

    /** El espacio de nombres de las claves de sugerencia de Teoricos. Fijo: cambiarlo cambia todas las claves. */
    static final UUID NAMESPACE = UUID.fromString("5d2a8f3c-91b4-4e6a-8c1f-3b7e0d9a6f24");

    /** El prefijo del nombre: dice de que fila sale el id. */
    private static final String NAME_PREFIX = "evaluation_item:";

    /** llm 4.109.0: lo que se suma al nombre cuando cambiaron los terminos. */
    private static final String REVISION_INFIX = ":corrector_inputs:";

    /** Re-analisis: lo que se suma al nombre de la respuesta para cada re-analisis. */
    private static final String REANALYSIS_INFIX = ":reanalysis:";

    /** Version 5 en los 4 bits altos del septimo byte. */
    private static final int VERSION_5 = 0x50;

    /** La variante RFC en los 2 bits altos del noveno byte. */
    private static final int VARIANT_RFC = 0x80;

    /** Los bits que quedan del septimo byte despues de la version. */
    private static final int VERSION_MASK = 0x0f;

    /** Los bits que quedan del noveno byte despues de la variante. */
    private static final int VARIANT_MASK = 0x3f;

    /** Posicion del byte de la version. */
    private static final int VERSION_BYTE = 6;

    /** Posicion del byte de la variante. */
    private static final int VARIANT_BYTE = 8;

    /** Bytes de un UUID. */
    private static final int UUID_BYTES = 16;

    /** Bytes de cada mitad de un UUID. */
    private static final int LONG_BYTES = 8;

    private SuggestionIdempotencyKey() {
    }

    /**
     * La clave de la respuesta.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta a corregir
     * @return siempre la misma clave para la misma respuesta
     */
    public static UUID of(final long evaluationItemId) {
        return fromName(NAME_PREFIX + evaluationItemId);
    }

    /**
     * Re-analisis - La clave de cada re-analisis de una respuesta: el mismo espacio de nombres con el nombre
     * {@code evaluation_item:{id}:reanalysis:{n}}. Cada re-analisis es un pedido nuevo para el Tema 07, y sus
     * reintentos repiten la clave. No cambia {@link #of}: eso cambiaria las claves de las sugerencias ya pedidas.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta
     * @param number           el numero de re-analisis, desde 1
     * @return siempre la misma clave para la misma respuesta y numero
     */
    public static UUID ofReanalysis(final long evaluationItemId, final int number) {
        return fromName(NAME_PREFIX + evaluationItemId + REANALYSIS_INFIX + number);
    }

    /**
     * llm 4.109.0 - La clave de una respuesta cuando el profesor cambio los terminos de la pregunta: con otro
     * cuerpo, el Tema 07 rechaza la misma clave (422). En la revision 0 es {@link #of(long)}, asi las claves de las
     * sugerencias ya pedidas no cambian.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta
     * @param revision         la revision de los terminos, desde 0
     * @return siempre la misma clave para la misma respuesta y revision
     */
    public static UUID of(final long evaluationItemId, final int revision) {
        return revision == 0 ? of(evaluationItemId) : fromName(NAME_PREFIX + evaluationItemId + REVISION_INFIX + revision);
    }

    /**
     * llm 4.109.0 - La clave de un re-analisis cuando cambiaron los terminos; en la revision 0 es
     * {@link #ofReanalysis(long, int)}.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta
     * @param number           el numero de re-analisis, desde 1
     * @param revision         la revision de los terminos, desde 0
     * @return siempre la misma clave para la misma respuesta, numero y revision
     */
    public static UUID ofReanalysis(final long evaluationItemId, final int number, final int revision) {
        return revision == 0 ? ofReanalysis(evaluationItemId, number)
                : fromName(NAME_PREFIX + evaluationItemId + REANALYSIS_INFIX + number + REVISION_INFIX + revision);
    }

    private static UUID fromName(final String text) {
        final byte[] name = text.getBytes(StandardCharsets.UTF_8);
        final byte[] hash = sha1(ByteBuffer.allocate(UUID_BYTES + name.length)
                .putLong(NAMESPACE.getMostSignificantBits())
                .putLong(NAMESPACE.getLeastSignificantBits())
                .put(name)
                .array());
        hash[VERSION_BYTE] = (byte) (hash[VERSION_BYTE] & VERSION_MASK | VERSION_5);
        hash[VARIANT_BYTE] = (byte) (hash[VARIANT_BYTE] & VARIANT_MASK | VARIANT_RFC);
        final ByteBuffer bytes = ByteBuffer.wrap(hash, 0, UUID_BYTES);
        return new UUID(bytes.getLong(), bytes.getLong(LONG_BYTES));
    }

    private static byte[] sha1(final byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(input);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("la JVM no tiene SHA-1, que exige toda implementacion de Java", ex);
        }
    }
}
