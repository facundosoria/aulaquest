package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Publica lo cosmético del podio: el baile equipado y la apariencia
 * del personaje, de una lista permitida del avatar global, sin su JSON
 * privado ni datos de identidad.
 */
@Component
@RequiredArgsConstructor
public class RankingCelebrations {

    /** Celebración de los avatares anteriores a la elección de emotes. */
    private static final String DEFAULT_DANCE = "samba";
    /** Primeros puestos que muestran un personaje sobre el escenario. */
    private static final int PODIUM_SIZE = 3;
    /** Catálogo de emotes públicos, sin rutas ni texto libre del alumno. */
    private static final Set<String> DANCES = Set.of(
            "samba", "thriller", "breakdance", "thriller-3", "thriller-4", "salsa", "swing",
            "headspin", "breakdance-ending", "chapa-giratoria", "taunt", "pain-gesture", "guitar", "strut",
            "fishing", "shooting", "goalkeeper-kick", "soccer-header", "hit-backwards", "flip-kick",
            "six-seven", "belgrano-pirata");
    /** Campos de la apariencia que se publican: catálogo y colores. */
    private static final Set<String> LOOK = Set.of(
            "character_class", "head_style", "hair_style", "hair_color", "beard_style", "beard_color",
            "top_style", "pants_style", "shoes_style", "shoes_color", "show_cape", "back_item",
            "backpack_color", "guitar_color", "head_item", "star_orbit_color", "chicken_variant",
            "robot_variant", "show_helmet", "show_hat");
    /** Un id de catálogo o un color: sin espacios, rutas ni texto libre. */
    private static final Pattern LOOK_VALUE = Pattern.compile("^[A-Za-z0-9_#.-]{1,48}$");
    /** Separa las palabras de un nombre camelCase para pasarlo a snake. */
    private static final Pattern CAMEL = Pattern.compile("([a-z0-9])([A-Z])");
    /** Configuraciones globales guardadas por alumno. */
    private final StudentGlobalAvatarRepository avatars;
    /** Lee la estructura opaca sin publicarla ni registrarla en logs. */
    private final ObjectMapper mapper;

    /**
     * Lo que el podio muestra de un alumno.
     * @param dance id del baile equipado
     * @param look apariencia permitida; vacía si no guardó ninguna
     */
    public record Celebration(String dance, Map<String, Object> look) {
    }

    /**
     * Lee solo los primeros tres puestos en una consulta, incluidos empates.
     * @param ranking filas autorizadas de la cohorte o comisión
     * @return celebración por alumno, usada antes de anonimizar la fila
     */
    public Map<UUID, Celebration> of(List<RankingEntry> ranking) {
        return ofStage(ranking.stream().filter(row -> row.position() <= PODIUM_SIZE).toList());
    }

    /**
     * Lee en lote la apariencia de las filas que ocupan el escenario compacto.
     * @param stage filas autorizadas que se muestran en el escenario
     * @return celebración por alumno
     */
    public Map<UUID, Celebration> ofStage(List<RankingEntry> stage) {
        List<UUID> ids = stage.stream().map(RankingEntry::studentId).toList();
        Map<UUID, Celebration> celebrations = new HashMap<>();
        ids.forEach(id -> celebrations.put(id, new Celebration(DEFAULT_DANCE, Map.of())));
        if (!ids.isEmpty()) {
            avatars.findAllByStudentIdIn(ids).forEach(avatar ->
                    celebrations.put(avatar.getStudentId(), celebrationOf(avatar.getAvatar())));
        }
        return celebrations;
    }

    /**
     * Acepta los nombres del front y su variante snake_case.
     * @param json configuración opaca del avatar
     * @return baile conocido o el predeterminado, y la apariencia permitida
     */
    private Celebration celebrationOf(String json) {
        try {
            JsonNode avatar = mapper.readTree(json);
            if (avatar == null || !avatar.isObject()) {
                return new Celebration(DEFAULT_DANCE, Map.of());
            }
            String dance = avatar.path("danceId").asText(avatar.path("dance_id").asText());
            return new Celebration(DANCES.contains(dance) ? dance : DEFAULT_DANCE, lookOf(avatar));
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            return new Celebration(DEFAULT_DANCE, Map.of());
        }
    }

    /**
     * Solo los campos de la lista, con valores de catálogo o booleanos;
     * lo demás se descarta.
     * @param avatar configuración leída
     * @return apariencia en snake_case
     */
    private static Map<String, Object> lookOf(JsonNode avatar) {
        Map<String, Object> look = new LinkedHashMap<>();
        avatar.fields().forEachRemaining(field -> {
            String key = CAMEL.matcher(field.getKey()).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
            JsonNode value = field.getValue();
            if (!LOOK.contains(key)) {
                return;
            }
            if (value.isBoolean()) {
                look.put(key, value.booleanValue());
            } else if (value.isTextual() && LOOK_VALUE.matcher(value.textValue()).matches()) {
                look.put(key, value.textValue());
            }
        });
        return look;
    }
}
