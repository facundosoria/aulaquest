package ar.edu.utn.frc.tup.p4.models;

/**
 * HU108 - De donde vino una pregunta importada al banco: del generador de Tema 07 (HU84) o de un archivo
 * (HU93, HU108).
 *
 * <p>Las dos llevan un {@code origin} con pedido y posicion, que es lo que evita importarlas dos veces. Pero el
 * de un archivo no es un pedido de Tema 07: se calcula del contenido de la pregunta. Sin este dato, una pregunta
 * de un archivo se presentaria como generada por IA y HU91 le pediria a Tema 07 la sugerencia de un pedido que no
 * existe. Los valores validos los guarda la tabla {@code item_origin_source} (CONTRIBUTING §8), no un CHECK.</p>
 */
public enum ItemOriginSource {

    /** HU84: una pregunta aprobada en el generador de Tema 07. */
    GENERATOR,

    /** HU93, HU108: una fila de un archivo; el pedido del origin se calcula de su contenido. */
    FILE
}
