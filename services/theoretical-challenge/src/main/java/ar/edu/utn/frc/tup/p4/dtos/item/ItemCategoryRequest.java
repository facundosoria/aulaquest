package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * HU110 - Alta o renombre de una categoria del banco.
 *
 * <p>El nombre se recorta al leerlo, asi que las validaciones miden el nombre que se guarda: "  a  "
 * es "a" y un nombre de solo espacios queda vacio.</p>
 *
 * @param name el nombre de la categoria, de 1 a 60 caracteres despues de recortarlo
 */
public record ItemCategoryRequest(
        @Schema(description = "Nombre de la categoria; se recorta y va de 1 a 60 caracteres. No se repite entre "
                + "las categorias del profesor sin distinguir mayusculas.", example = "Angular moderno - signals",
                maxLength = ItemCategoryEntity.NAME_MAX_LENGTH)
        @NotBlank(message = "item.category.name.required")
        @Size(max = ItemCategoryEntity.NAME_MAX_LENGTH, message = "item.category.name.too_long")
        String name) {

    /**
     * Recorta el nombre antes de validarlo.
     *
     * @param name el nombre recibido
     */
    // PMD no ve que reasignar el parametro de un constructor compacto es lo que guarda el componente.
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"})
    public ItemCategoryRequest {
        name = name == null ? null : name.strip();
    }
}
