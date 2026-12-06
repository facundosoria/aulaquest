package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Compara el antes y el después de una edición de nodo (HU-41, CA6, T-41.4).
 * La lista de campos es central y extensible: si otro cambio agrega campos
 * editables (T-41.2), se agregan aquí.
 */
public final class NodeEditLogSupport {

    /** No instanciable. */
    private NodeEditLogSupport() {
    }

    /**
     * Nombres de los campos que cambiaron entre dos estados del nodo.
     * @param before estado previo a la edición
     * @param after estado posterior a la edición
     * @return campos cambiados, vacío si no cambió nada
     */
    public static List<String> changedFields(Node before, Node after) {
        List<String> changed = new ArrayList<>();
        if (before.getType() != after.getType()) {
            changed.add("type");
        }
        if (!Objects.equals(before.getName(), after.getName())) {
            changed.add("name");
        }
        if (before.getSortOrder() != after.getSortOrder()) {
            changed.add("sortOrder");
        }
        if (!Objects.equals(before.getChallengeId(), after.getChallengeId())) {
            changed.add("challengeId");
        }
        if (before.isMandatory() != after.isMandatory()) {
            changed.add("mandatory");
        }
        if (before.getLivesPolicy() != after.getLivesPolicy()) {
            changed.add("livesPolicy");
        }
        if (before.getPrerequisiteMode() != after.getPrerequisiteMode()) {
            changed.add("prerequisiteMode");
        }
        if (before.isAvailable() != after.isAvailable()) {
            changed.add("available");
        }
        if (!Objects.equals(before.getUsesAi(), after.getUsesAi())) {
            changed.add("usesAi");
        }
        if (before.getAiMode() != after.getAiMode()) {
            changed.add("aiMode");
        }
        if (before.getAgentLevel() != after.getAgentLevel()) {
            changed.add("agentLevel");
        }
        if (!Objects.equals(before.getAiRoles(), after.getAiRoles())) {
            changed.add("aiRoles");
        }
        if (before.getIconKey() != after.getIconKey()) {
            changed.add("iconKey");
        }
        addEditorFields(changed, before, after);
        addConfigurationFields(changed, before, after);
        return List.copyOf(changed);
    }

    /**
     * Agrega la ventana de disponibilidad y los parámetros del desafío que cambiaron.
     * @param changed acumulador de nombres
     * @param before estado previo a la edición
     * @param after estado posterior a la edición
     */
    private static void addConfigurationFields(List<String> changed, Node before, Node after) {
        if (!Objects.equals(before.getAvailableFrom(), after.getAvailableFrom())) {
            changed.add("availableFrom");
        }
        if (!Objects.equals(before.getAvailableUntil(), after.getAvailableUntil())) {
            changed.add("availableUntil");
        }
        if (!Objects.equals(before.getAllowedRetries(), after.getAllowedRetries())) {
            changed.add("allowedRetries");
        }
        if (!Objects.equals(before.getTimeLimitMinutes(), after.getTimeLimitMinutes())) {
            changed.add("timeLimitMinutes");
        }
    }

    /**
     * Agrega los campos del editor que cambiaron (HU-41, T-41.2).
     * @param changed acumulador de nombres
     * @param before estado previo a la edición
     * @param after estado posterior a la edición
     */
    private static void addEditorFields(List<String> changed, Node before, Node after) {
        if (!Objects.equals(before.getDescription(), after.getDescription())) {
            changed.add("description");
        }
        if (!Objects.equals(before.getDifficulty(), after.getDifficulty())) {
            changed.add("difficulty");
        }
        if (!Objects.equals(before.getResourceUrl(), after.getResourceUrl())) {
            changed.add("resourceUrl");
        }
        if (before.getResourceType() != after.getResourceType()) {
            changed.add("resourceType");
        }
        if (!Objects.equals(before.getPositionX(), after.getPositionX())) {
            changed.add("positionX");
        }
        if (!Objects.equals(before.getPositionY(), after.getPositionY())) {
            changed.add("positionY");
        }
        if (!Objects.equals(before.getBiome(), after.getBiome())) {
            changed.add("biome");
        }
    }

    /**
     * Serializa los campos como arreglo JSON (nombres controlados, sin escape).
     * @param changedFields campos cambiados
     * @return arreglo JSON, {@code []} si está vacío
     */
    public static String toJson(List<String> changedFields) {
        return changedFields.stream().map(field -> "\"" + field + "\"").collect(Collectors.joining(",", "[", "]"));
    }

    /**
     * Lee el arreglo JSON guardado.
     * @param json arreglo como {@code ["name","mandatory"]}
     * @return nombres de los campos, vacío si no hay
     */
    public static List<String> fromJson(String json) {
        String body = json == null ? "" : json.trim();
        if (body.length() < 2 || !body.startsWith("[") || !body.endsWith("]")) {
            return List.of();
        }
        String inner = body.substring(1, body.length() - 1).trim();
        if (inner.isEmpty()) {
            return List.of();
        }
        List<String> fields = new ArrayList<>();
        for (String part : inner.split(",")) {
            String field = part.trim();
            if (field.startsWith("\"") && field.endsWith("\"") && field.length() >= 2) {
                fields.add(field.substring(1, field.length() - 1));
            }
        }
        return List.copyOf(fields);
    }
}
