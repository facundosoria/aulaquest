package com.utn.tpi.roadmap.layout;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.graph.schema.ClosedSchema;

import java.util.List;
import java.util.UUID;

/** Contrato visual acordado con el editor.
 * @param regions desplazamientos de regiones
 * @param edges recorridos manuales
 */
@ClosedSchema
@SuppressWarnings("PMD.CommentSize")
public record LayoutDocument(@JsonProperty("regions") List<Region> regions,
                             @JsonProperty("edges") List<Edge> edges) {
    /** Desplazamiento de una región respecto del layout automático.
     * @param regionId sección
     * @param offsetX desplazamiento horizontal
     * @param offsetY desplazamiento vertical
     */
    @ClosedSchema
    public record Region(@JsonProperty("region_id") @JsonAlias("regionId") UUID regionId,
                         @JsonProperty("offset_x") @JsonAlias("offsetX") Double offsetX,
                         @JsonProperty("offset_y") @JsonAlias("offsetY") Double offsetY) { }

    /** Recorrido manual identificado por la clave que construye el front.
     * @param key clave canónica
     * @param kind tipo de relación
     * @param sourceType tipo de origen
     * @param sourceId origen
     * @param targetType tipo de destino
     * @param targetId destino
     * @param relationId id de relación informativa, nulo para REQUIRES
     * @param sourceSide lado de origen
     * @param targetSide lado de destino
     * @param waypoints puntos intermedios
     * @param start inicio
     * @param end fin
     * @param basis geometría usada para crear el recorrido
     */
    @ClosedSchema
    public record Edge(@JsonProperty("key") String key,
                       @JsonProperty("kind") String kind,
                       @JsonProperty("source_type") @JsonAlias("sourceType") String sourceType,
                       @JsonProperty("source_id") @JsonAlias("sourceId") UUID sourceId,
                       @JsonProperty("target_type") @JsonAlias("targetType") String targetType,
                       @JsonProperty("target_id") @JsonAlias("targetId") UUID targetId,
                       @JsonProperty("relation_id") @JsonAlias("relationId") UUID relationId,
                       @JsonProperty("source_side") @JsonAlias("sourceSide") String sourceSide,
                       @JsonProperty("target_side") @JsonAlias("targetSide") String targetSide,
                       @JsonProperty("waypoints") List<Point> waypoints,
                       @JsonProperty("start") Point start,
                       @JsonProperty("end") Point end,
                       @JsonProperty("basis") Basis basis) { }

    /** Punto del canvas.
     * @param x coordenada horizontal
     * @param y coordenada vertical
     */
    @ClosedSchema
    public record Point(@JsonProperty("x") Double x,
                        @JsonProperty("y") Double y) { }

    /** Rectángulo del elemento al crear el recorrido.
     * @param x origen horizontal
     * @param y origen vertical
     * @param width ancho
     * @param height alto
     */
    @ClosedSchema
    public record Rectangle(@JsonProperty("x") Double x,
                            @JsonProperty("y") Double y,
                            @JsonProperty("width") Double width,
                            @JsonProperty("height") Double height) { }

    /** Geometría de referencia del origen y destino.
     * @param source geometría del origen
     * @param target geometría del destino
     */
    @ClosedSchema
    public record Basis(@JsonProperty("source") Rectangle source,
                        @JsonProperty("target") Rectangle target) { }
}
