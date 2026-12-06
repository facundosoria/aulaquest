package ar.edu.utn.frc.tup.p4.dtos.common;

/**
 * Los tipos de OpenAPI 3.1 que se repiten en {@code @Schema(types = ...)} de un campo que puede ser
 * {@code null}. Una constante por tipo, para no repetir el literal en cada campo del DTO.
 */
public final class SchemaTypes {

    /** Un texto, tambien una fecha o un UUID. */
    public static final String STRING = "string";

    /** Un numero decimal. */
    public static final String NUMBER = "number";

    /** El campo puede venir en {@code null}. */
    public static final String NULL = "null";

    private SchemaTypes() {
    }
}
