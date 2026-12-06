package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Un roadmap armado con el editor real que pasa por todos los casos de la
 * lectura desde Neo4j (T-18.6): si la paridad pasa con éste, pasa en general.
 */
final class ReadParityFixtures {

    /** Inicio de la ventana de disponibilidad que se copia a Neo4j. */
    static final Instant AVAILABLE_FROM = Instant.parse("2026-03-01T00:00:00Z");

    /** Fin de la ventana de disponibilidad que se copia a Neo4j. */
    static final Instant AVAILABLE_UNTIL = Instant.parse("2026-06-30T23:59:59Z");

    private ReadParityFixtures() {
    }

    /**
     * Arma el roadmap completo en Postgres (sin copiarlo a Neo4j).
     *
     * @param editor servicios del editor real
     * @return los ids de las piezas que miran los tests
     */
    static FullRoadmap fullRoadmap(Editor editor) {
        GraphService graph = editor.graph();
        UUID cohort = UUID.randomUUID();
        UUID basics = graph.createSection(cohort, new SectionRequest("Fundamentos", 1, Biome.DESERT)).id();
        UUID structures = graph.createSection(cohort, new SectionRequest("Estructuras", 2, Biome.SNOW)).id();
        UUID hidden = graph.createSection(cohort, new SectionRequest("Extra", 3)).id();
        UUID removedUnit = graph.createSection(cohort, new SectionRequest("Vieja", 4)).id();
        UUID roadmapId = editor.roadmaps().findByCourseCohortIdAndPrimaryTrue(cohort).orElseThrow().getId();

        UUID variables = graph.createNode(basics, reading("Variables", 10, "https://utn.edu/variables.pdf")).id();
        UUID types = graph.createNode(basics, reading("Tipos", 11, null)).id();
        UUID loops = graph.createNode(basics, reading("Bucles", 12, null)).id();
        UUID removedTopic = graph.createNode(basics, reading("Borrado", 13, null)).id();
        UUID exam = graph.createNode(basics, reading("Parcial", 14, null)).id();
        UUID challengeId = UUID.randomUUID();
        UUID practice = graph.createNode(structures, challenge("Práctica", 10, challengeId), false).id();
        UUID offline = graph.createNode(structures, reading("Sin publicar", 11, null)).id();

        // Lista plana OR, y otra que exige un tema que después se borra.
        graph.updateRules(loops, new RulesRequest(PrerequisiteMode.OR, List.of(variables, types), null));
        graph.addPrerequisite(types, removedTopic);
        // Árbol guardado: Variables y (Bucles o Tipos), con XP mínimo.
        graph.updateRules(exam, new RulesRequest(null, null, new RuleDto(PrerequisiteMode.AND, 150L, List.of(
                leaf(variables),
                new RuleDto(PrerequisiteMode.OR, null, List.of(leaf(loops), leaf(types)), null)), null)));
        graph.updateSectionRules(structures,
                new SectionRulesRequest(PrerequisiteMode.AND, List.of(basics), null));
        // La ventana de la unidad y la configuración del desafío se guardan en la
        // fila: el editor todavía no las pide en sus pedidos, las agrega V59.
        SectionEntity basicsRow = editor.sections().findById(basics).orElseThrow();
        basicsRow.setAvailableFrom(AVAILABLE_FROM);
        basicsRow.setAvailableUntil(AVAILABLE_UNTIL);
        editor.sections().save(basicsRow);
        NodeEntity practiceRow = editor.nodes().findById(practice).orElseThrow();
        practiceRow.setAvailableFrom(AVAILABLE_FROM);
        practiceRow.setAvailableUntil(AVAILABLE_UNTIL);
        practiceRow.setAllowedRetries(3);
        practiceRow.setTimeLimitMinutes(45);
        practiceRow.setAllowedItemEffects("ABSORB_FAILURE,XP_MULTIPLIER");
        practiceRow.setUsesAi(true);
        editor.nodes().save(practiceRow);
        // Hoja mixta: la regla de la unidad exige una unidad y un nodo, cada una
        // con su tipo explícito, que es lo que guarda V59.
        editor.ruleTrees().replace(structures, RuleOwnerType.SECTION, cohort, RuleGroup.and(
                new RuleLeaf(basics, RuleElementType.SECTION), new RuleLeaf(variables, RuleElementType.NODE)));
        // Desde T-64.2 el editor no deja borrar un tema que otro exige: el
        // requisito colgado sólo queda en los datos viejos, y se arma así.
        NodeEntity removed = editor.nodes().findById(removedTopic).orElseThrow();
        removed.softDelete();
        editor.nodes().save(removed);
        graph.deleteSection(removedUnit);
        graph.updateAvailability(offline, false);
        graph.markChallengeUnavailable(challengeId, UUID.randomUUID());

        SectionEntity extra = editor.sections().findById(hidden).orElseThrow();
        extra.setVisible(false);
        editor.sections().save(extra);

        TypedRelationService relations = editor.relations();
        relations.create(roadmapId, new RelationRequest(variables, types, "related_to", "Ver también", null));
        relations.create(roadmapId, new RelationRequest(types, loops, "recommends", null, false));
        relations.create(roadmapId, new RelationRequest(loops, exam, "part_of", null, null));
        relations.create(roadmapId, new RelationRequest(basics, structures, "belongs_to", null, null));
        relations.replaceHiddenTypes(roadmapId, List.of("part_of", "recommends"));
        return new FullRoadmap(cohort, roadmapId, basics, structures, variables, types, loops, exam, practice);
    }

    private static RuleDto leaf(UUID elementId) {
        return new RuleDto(null, null, null, elementId);
    }

    private static NodeRequest reading(String name, int sortOrder, String url) {
        return new NodeRequest(NodeType.CONTENT,name,sortOrder,null,true,LivesPolicy.STANDARD,null,"Lectura de " + name,null,url,url == null ? null : ResourceType.PDF,sortOrder * 10,sortOrder * 5,null,null,null,null,null,null,null,null, null, null, null);
    }

    private static NodeRequest challenge(String name, int sortOrder, UUID challengeId) {
        return new NodeRequest(NodeType.PRACTICAL_CHALLENGE,name,sortOrder,challengeId,false,LivesPolicy.STANDARD,IconKey.GENERIC_SWORD,null,"easy",null,null,null,null,"lava",null,null,null,null,null,null,null, null, null, null);
    }

    /**
     * Servicios reales con los que se arma el roadmap.
     *
     * @param graph editor del grafo
     * @param relations relaciones con tipo
     * @param roadmaps roadmaps, para leer el principal
     * @param sections unidades, para ocultar una
     * @param nodes nodos, para la baja que el editor ya no permite
     */
    record Editor(GraphService graph, TypedRelationService relations, RoadmapRepository roadmaps,
                  SectionRepository sections, NodeRepository nodes, RuleTreeStore ruleTrees) {
    }

    /**
     * Piezas del roadmap que miran los tests.
     *
     * @param courseCohortId cohorte
     * @param roadmapId roadmap principal
     * @param basics unidad con los temas
     * @param structures unidad que exige a la primera
     * @param variables tema sin requisitos
     * @param types tema que exige uno borrado
     * @param loops tema con lista plana OR
     * @param exam tema con árbol guardado
     * @param practice desafío dado de baja por el Motor
     */
    @SuppressWarnings("PMD.CommentSize")
    record FullRoadmap(UUID courseCohortId, UUID roadmapId, UUID basics, UUID structures, UUID variables,
                       UUID types, UUID loops, UUID exam, UUID practice) {
    }
}
