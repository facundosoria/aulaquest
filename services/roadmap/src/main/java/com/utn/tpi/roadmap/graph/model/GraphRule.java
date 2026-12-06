package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Grupo AND/OR de una regla de desbloqueo (etiqueta {@code :Rule}, T-16.4).
 */
@Node("Rule")
@Getter
@Setter
@NoArgsConstructor
public class GraphRule {

    // Una regla es un árbol: la raíz cuelga del nodo o de la sección con
    // UNLOCKED_BY, y sus operandos son nodos (reglas de nodo), secciones
    // (reglas de sección) u otros grupos, siempre con HAS_OPERAND. Cada
    // operando hoja se dibuja como una arista REQUIRES (decisión D1): por eso
    // el árbol es la única fuente de verdad del desbloqueo. Es el mismo árbol
    // que guarda Postgres en unlock_rule_group y unlock_rule_operand (T-59.1).

    /** Id del grupo. */
    @Id
    private UUID id;

    /** Operador del grupo: todos (AND) o alguno (OR). */
    private PrerequisiteMode op = PrerequisiteMode.AND;

    /** XP mínimo del grupo (HU-58); null = sin mínimo. */
    private Long minXp;

    /** Alta del grupo. */
    private Instant createdAt;

    /** Nodos que exige el grupo. */
    @Relationship(type = "HAS_OPERAND")
    private List<NodeOperand> nodeOperands = new ArrayList<>();

    /** Secciones que exige el grupo, en las reglas de sección (HU-58). */
    @Relationship(type = "HAS_OPERAND")
    private List<SectionOperand> sectionOperands = new ArrayList<>();

    /** Grupos anidados: «A y (B o C)». */
    @Relationship(type = "HAS_OPERAND")
    private List<GroupOperand> groupOperands = new ArrayList<>();
}
