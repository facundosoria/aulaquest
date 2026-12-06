package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.CourseMaterials;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.UnitMaterial;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.UnitMaterials;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HU-46: contrato de nombres del cuerpo HTTP en snake_case, declarado con
 * {@code @JsonProperty} campo por campo (skillhub snake-case-wire-java).
 */
class UnitMaterialWireTest {

    /** Mapper sin estrategia global: solo valen las anotaciones explícitas. */
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    /**
     * Las claves exactas del material abierto y del bloqueado.
     * @throws Exception si falla la serialización
     */
    @Test
    @DisplayName("el cuerpo viaja en snake_case con las claves exactas")
    void bodyUsesExactSnakeCaseKeys() throws Exception {
        UUID id = UUID.randomUUID();
        UnitMaterial open = new UnitMaterial(UUID.randomUUID(), id, "Guía", "FILE", "PUBLISHED", "https://cdn/x",
                Instant.parse("2026-12-31T23:59:59Z"));
        CourseMaterials body = new CourseMaterials(UUID.randomUUID(), List.of(
                new UnitMaterials(UUID.randomUUID(), "Unidad 1", List.of(open, UnitMaterial.locked(UUID.randomUUID(), id)))));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(body));
        JsonNode unit = json.get("units").get(0);

        assertEquals(Set.of("course_id", "units"), names(json));
        assertEquals(Set.of("section_id", "name", "materials"), names(unit));
        assertEquals(Set.of("node_id", "content_id", "title", "type", "status", "access_url",
                "access_url_expires_at"),
                names(unit.get("materials").get(0)));
        assertEquals(Set.of("node_id", "content_id", "status"), names(unit.get("materials").get(1)));
    }

    /**
     * Nombres de los campos de un nodo JSON.
     * @param node objeto JSON
     * @return el conjunto de claves
     */
    private static Set<String> names(JsonNode node) {
        Set<String> keys = new java.util.HashSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }
}
