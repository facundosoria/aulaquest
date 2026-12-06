package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;

/**
 * HU48 - Una version de una pregunta tal como la comparan las reglas de edicion (CI-67): sin
 * ids de base ni fechas, con el {@code payload} y el {@code criterion} ya leidos como JSON.
 *
 * @param type      el tipo de la version
 * @param statement el enunciado
 * @param payload   lo que ve el alumno, en snake_case
 * @param criterion la clave, en snake_case; un objeto vacio si no tiene
 */
public record ItemVersionView(ItemType type, String statement, JsonNode payload, JsonNode criterion) {
}
