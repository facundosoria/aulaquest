package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;

/**
 * El {@code payload} y el {@code criterion} de un emparejamiento aleatorio
 * recien generado (HU37), listos para persistirse como cualquier otra version
 * de item.
 *
 * @param payload   lo que ve el alumno: {@code { "left": [...], "right": [...] } },
 *                  misma forma que {@link ItemType#MATCHING}
 * @param criterion la clave de correccion: {@code { "pairs": [{ "left", "right", "source_item_version_id" }, ...] } }.
 *                  El corrector (HU41) compara contra {@code right} tal cual, la misma
 *                  respuesta que el alumno vio en el emparejamiento: no hace falta
 *                  normalizar porque no es texto libre, es una opcion entre las mostradas.
 *                  {@code source_item_version_id} referencia la pregunta de {@link ItemType#SHORT_ANSWER}
 *                  de origen de cada par, para trazabilidad; el corrector no lo necesita para puntuar
 */
public record GeneratedRandomMatching(JsonNode payload, JsonNode criterion) {
}
