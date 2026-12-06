package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Un formato de archivo de preguntas: con que extensiones se importa y que tipos importa y exporta, para que el front
 * le diga al profesor que entra en cada uno antes de que suba o descargue un archivo.
 *
 * @param format     el nombre con el que se exporta, el {@code format} de {@code GET /items/exports}
 * @param extensions las extensiones con las que se importa
 * @param types      los tipos de pregunta que importa y exporta, los mismos en los dos sentidos
 */
@Schema(description = "Un formato de archivo de preguntas y los tipos que importa y exporta")
public record ItemFileFormatResponse(
        @Schema(description = "Nombre del formato, el mismo de la exportacion", example = "gift")
        String format,
        @ArraySchema(arraySchema = @Schema(description = "Extensiones con las que se importa"),
                schema = @Schema(example = "txt"))
        List<String> extensions,
        @ArraySchema(arraySchema = @Schema(description = "Tipos de pregunta que importa y exporta"))
        List<ItemType> types) {
}
