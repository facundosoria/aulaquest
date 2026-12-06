package ar.edu.utn.frc.tup.p4.models;

/**
 * HU74 (spike) - Como ve el alumno un contenido teorico: lo elige el profesor al componerlo.
 *
 * <p>Es solo presentacion: el juego es una forma de mostrar el intento y lo unico que sale
 * del juego son las respuestas. Las preguntas, la correccion y la nota son las mismas en
 * todos los modos, asi que no viaja al motor ni cambia {@link CorrectionMode}.</p>
 */
public enum PresentationMode {

    /** Los controles de siempre. Es el modo de todo contenido anterior a HU74. */
    CLASSIC,

    /** La pasarela 2D: el alumno camina y las mascotas del mundo le hacen las preguntas. */
    ARCADE
}
