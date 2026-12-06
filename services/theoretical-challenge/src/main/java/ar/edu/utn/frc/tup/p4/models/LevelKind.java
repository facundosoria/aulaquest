package ar.edu.utn.frc.tup.p4.models;

/**
 * HU74 - La forma del nivel del modo arcade, elegida por el profesor al componer el contenido.
 *
 * <p>El back solo lo guarda y lo devuelve: quien dibuja el nivel es el front.</p>
 */
public enum LevelKind {

    /** Una pasarela horizontal, por donde el alumno camina. Es el nivel por defecto. */
    WALKWAY,

    /** Una torre en zigzag, que el alumno sube de piso en piso. */
    TOWER
}
