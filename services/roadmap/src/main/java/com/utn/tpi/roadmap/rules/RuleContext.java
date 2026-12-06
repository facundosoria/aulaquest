package com.utn.tpi.roadmap.rules;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Lo que se sabe del alumno al evaluar una regla: qué nodos superó, qué
 * secciones completó y cuánto XP tiene. Se arma una vez por consulta.
 * <p>Las reglas nuevas guardan el tipo de cada hoja; las heredadas lo heredan
 * de {@code ownerType}. Si tampoco hay dueño, la hoja se evalúa como nodo.
 * @param passedNodes dice si el alumno superó el nodo indicado
 * @param passedSections dice si el alumno completó la sección indicada
 * @param xp XP del alumno según cómo esté configurado el roadmap
 * @param ownerType tipo de las hojas heredadas; nulo si no se conoce
 */
@SuppressWarnings("PMD.CommentSize")
public record RuleContext(Predicate<UUID> passedNodes, Predicate<UUID> passedSections, long xp,
                          RuleElementType ownerType) {

    /**
     * Crea el contexto completo.
     * @param passedNodes predicado de nodos superados; no puede ser nulo
     * @param passedSections predicado de secciones completadas; no puede ser nulo
     * @param xp XP del alumno
     * @param ownerType tipo de las hojas heredadas, o nulo
     */
    public RuleContext {
        Objects.requireNonNull(passedNodes, "passedNodes");
        Objects.requireNonNull(passedSections, "passedSections");
    }

    /**
     * Contexto con un único predicado para cualquier elemento.
     * @param passed dice si el alumno superó el elemento indicado
     * @param studentXp XP del alumno
     */
    public RuleContext(Predicate<UUID> passed, long studentXp) {
        this(passed, passed, studentXp, null);
    }

    /**
     * Contexto con un único predicado y el tipo del dueño de la regla.
     * @param passed dice si el alumno superó el elemento indicado
     * @param studentXp XP del alumno
     * @param elementType tipo de las hojas heredadas, o nulo
     */
    public RuleContext(Predicate<UUID> passed, long studentXp, RuleElementType elementType) {
        this(passed, passed, studentXp, elementType);
    }
}
