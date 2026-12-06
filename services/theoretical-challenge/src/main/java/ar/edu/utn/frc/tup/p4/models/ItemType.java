package ar.edu.utn.frc.tup.p4.models;

/**
 * Los tipos de pregunta del banco: los cuatro autocorregibles originales del
 * sprint (HU12), los cuatro que agrega HU37 (respuesta corta, numerica, palabra
 * perdida y emparejamiento aleatorio), los dos de arrastrar y soltar de HU39
 * (marcadores e imagen), CLOZE (HU40), las tres calculadas (HU38) y la
 * respuesta abierta (HU13), la unica que corrige un profesor.
 *
 * <p>Es solo el valor del contrato (JSON y columna {@code type} de
 * {@code item_versions}), un conjunto cerrado a proposito. La logica de como
 * se valida el {@code payload} y el {@code criterion} de cada tipo no vive
 * aca: vive en su propio {@code PayloadValidator} bajo
 * {@code validation.impl}, para que sumar un tipo nuevo sea agregar un
 * archivo y no editar este enum mas alla de la constante nueva.</p>
 *
 * <p>Implementa {@link Gradable}: si una pregunta la corrige un profesor se
 * deriva del tipo y no se guarda en ninguna columna (D4), asi que no hay forma
 * de que una pregunta abierta quede marcada como autocorregible ni al reves.</p>
 *
 * <p>{@code CONVERSATION} y {@code STRUCTURED_DEBATE} no estan aca a proposito:
 * son tipos diferidos (D-09) y se rechazan antes de llegar a este enum (ver
 * {@link DeferredItemType}).</p>
 */
public enum ItemType implements Gradable {

    /** Una pregunta con varias opciones, de las cuales una es la correcta. */
    MULTIPLE_CHOICE,

    /** Una pregunta cuya respuesta es un valor booleano. */
    TRUE_FALSE,

    /** Una pregunta que empareja elementos de dos listas. */
    MATCHING,

    /** Una pregunta que pide ordenar una lista de elementos. */
    ORDERING,

    /** Una pregunta cuya respuesta es un texto libre corto (HU37). */
    SHORT_ANSWER,

    /** Una pregunta cuya respuesta es un valor numerico dentro de un margen de error (HU37). */
    NUMERIC,

    /** Una pregunta con uno o mas huecos a completar eligiendo entre opciones (HU37). */
    MISSING_WORD,

    /**
     * Un emparejamiento generado en el momento a partir de preguntas de
     * {@link #SHORT_ANSWER} del banco propio del profesor (HU37).
     *
     * <p>No se crea a mano: no tiene {@code criterion} propio que un profesor
     * pueda cargar, por eso su {@code PayloadValidator} rechaza siempre el
     * alta directa via {@code POST /teoricos/items}.</p>
     */
    RANDOM_MATCHING,

    /**
     * Arrastrar marcadores hasta zonas de destino identificadas por
     * coordenadas puntuales, con un margen de tolerancia en px (HU39).
     */
    DRAG_AND_DROP_MARKERS,

    /**
     * Arrastrar marcadores hasta zonas de destino sobre una imagen externa,
     * por coordenadas puntuales o poligonos, con un margen de tolerancia en
     * px. La URL de la imagen nunca se resuelve ni se descarga desde este
     * backend (HU39, Regla de la Frontera / proteccion SSRF).
     */
    DRAG_AND_DROP_IMAGE,

    /**
     * Respuestas anidadas (Cloze): un texto continuo con varios huecos, cada uno
     * de su propio subtipo, con su criterio propio y su peso dentro del item (HU40).
     */
    CLOZE,

    /**
     * Pregunta calculada: variables que se sortean dentro de un rango en cada intento y
     * una formula en el {@code criterion}; el alumno responde un numero libre que se
     * corrige con el margen de error de {@link #NUMERIC} (HU38).
     */
    CALCULATED,

    /**
     * Pregunta calculada de opcion multiple: el resultado correcto y resultados
     * incorrectos plausibles (distractores) de la misma formula (HU38).
     */
    CALCULATED_MULTIPLE_CHOICE,

    /**
     * Pregunta calculada simple: una sola variable y una formula lineal, para dar de
     * alta rapido (HU38).
     */
    CALCULATED_SIMPLE,

    /**
     * Pregunta de respuesta abierta: el alumno escribe un texto libre y lo corrige
     * un profesor, nunca el servicio (HU13, D-01). La consigna va en el
     * {@code payload} y la rubrica, opcional, en el {@code criterion}.
     */
    OPEN_ANSWER;

    /**
     * Si el tipo sortea variables en cada intento (HU38): la vista del alumno muestra
     * los valores sorteados y la correccion necesita ese mismo sorteo.
     *
     * @return {@code true} para las tres variantes de calculada
     */
    public boolean isCalculated() {
        return this == CALCULATED || this == CALCULATED_MULTIPLE_CHOICE || this == CALCULATED_SIMPLE;
    }

    /**
     * Si la respuesta la tiene que corregir un profesor (D-01, D4). Con una sola
     * pregunta asi, el contenido entero se compone como {@code DEFERRED} (CI-73).
     *
     * @return {@code true} solo para {@link #OPEN_ANSWER}
     */
    @Override
    public boolean needsTeacherReview() {
        return this == OPEN_ANSWER;
    }
}
