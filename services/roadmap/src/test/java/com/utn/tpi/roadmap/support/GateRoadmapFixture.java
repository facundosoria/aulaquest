package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;

/**
 * Roadmap de 150 nodos (10 unidades de 15 temas) con reglas combinadas, para medir el gate (T-20.4).
 * Es determinista: mismas reglas y mismos alumnos en cada corrida. Unidades: cada una exige la
 * anterior; la 4 y la 8 piden además XP mínimo ({@link #UNIT_4_MIN_XP}, {@link #UNIT_8_MIN_XP}) y la 10
 * es {@code U9 y (U7 o U8)}. Temas: el primero no exige nada, los múltiplos de 5 son
 * {@code A y (B o C)} y el resto exige el anterior.
 */
public class GateRoadmapFixture {

    public static final int UNITS = 10;

    public static final int TOPICS_PER_UNIT = 15;

    public static final long UNIT_4_MIN_XP = 500L;

    public static final long UNIT_8_MIN_XP = 1500L;

    /** Alumnos del fixture: quién completó qué y con cuánto XP, a prueba de mezclas por orden. */
    public enum Profile {
        /** Completó las 10 unidades. */
        ALL_DONE("30000000-0000-4000-8000-000000000001", 20_000L, UNITS),
        /** No completó nada. */
        NEWBIE("30000000-0000-4000-8000-000000000002", 0L, 0),
        /** Completó las unidades 1 a 5. */
        HALFWAY("30000000-0000-4000-8000-000000000003", 2_000L, 5),
        /** Completó 1 a 3 pero le faltan 400 XP para la unidad 4. */
        LOW_XP("30000000-0000-4000-8000-000000000004", UNIT_4_MIN_XP - 400L, 3),
        /** Completó 1 a 3 y tiene justo el XP de la unidad 4. */
        ENOUGH_XP("30000000-0000-4000-8000-000000000005", UNIT_4_MIN_XP, 3),
        /** Completó las unidades 1 a 9: la 10 le queda abierta. */
        NEARLY_DONE("30000000-0000-4000-8000-000000000006", 20_000L, UNITS - 1);

        private final UUID studentId;

        private final long xp;

        private final int completedUnits;

        Profile(String id, long totalXp, int unitsDone) {
            studentId = UUID.fromString(id);
            xp = totalXp;
            completedUnits = unitsDone;
        }

        public UUID studentId() {
            return studentId;
        }

        public long xp() {
            return xp;
        }

        public int completedUnits() {
            return completedUnits;
        }
    }

    /**
     * Roadmap armado.
     *
     * @param courseCohortId cohorte dueña
     * @param roadmapId roadmap principal
     * @param unitIds unidades, de la 1 a la 10
     * @param topicIds temas de cada unidad, de la 1 a la 15
     */
    public record Built(UUID courseCohortId, UUID roadmapId, List<UUID> unitIds, List<List<UUID>> topicIds) {

        /** @return cada nodo del roadmap, unidad por unidad */
        public List<UUID> allNodeIds() {
            return topicIds.stream().flatMap(List::stream).toList();
        }

        /**
         * Nodo por posición.
         *
         * @param unit unidad, desde 1
         * @param topic tema, desde 1
         * @return id del nodo
         */
        public UUID node(int unit, int topic) {
            return topicIds.get(unit - 1).get(topic - 1);
        }

        /**
         * Unidad por posición.
         *
         * @param unit unidad, desde 1
         * @return id de la unidad
         */
        public UUID unit(int unit) {
            return unitIds.get(unit - 1);
        }
    }

    private final RoadmapRepository roadmaps;

    private final SectionRepository sections;

    private final NodeRepository nodes;

    private final StudentCourseRepository studentCourses;

    private final CompletedNodeRepository completedNodes;

    private final RuleTreeStore rules;

    private final TransactionTemplate transaction;

    public GateRoadmapFixture(RoadmapRepository roadmaps, SectionRepository sections, NodeRepository nodes,
                              StudentCourseRepository studentCourses, CompletedNodeRepository completedNodes,
                              RuleTreeStore rules, PlatformTransactionManager transactions) {
        this.roadmaps = roadmaps;
        this.sections = sections;
        this.nodes = nodes;
        this.studentCourses = studentCourses;
        this.completedNodes = completedNodes;
        this.rules = rules;
        this.transaction = new TransactionTemplate(transactions);
    }

    /**
     * Crea el roadmap principal de la cohorte con sus reglas y matricula a los seis alumnos.
     *
     * @param courseCohortId cohorte nueva
     * @return los ids del roadmap
     */
    public Built build(UUID courseCohortId) {
        return transaction.execute(status -> {
            RoadmapEntity roadmap = new RoadmapEntity();
            roadmap.setCourseCohortId(courseCohortId);
            roadmap.setPrimary(true);
            roadmaps.save(roadmap);
            List<UUID> unitIds = new ArrayList<>();
            List<List<UUID>> topicIds = new ArrayList<>();
            for (int unit = 1; unit <= UNITS; unit++) {
                SectionEntity section = new SectionEntity();
                section.setRoadmap(roadmap);
                section.setName(String.format("U%02d", unit));
                section.setSortOrder(unit);
                sections.save(section);
                unitIds.add(section.getId());
                topicIds.add(saveTopics(section, unit));
            }
            Built built = new Built(courseCohortId, roadmap.getId(), unitIds, topicIds);
            writeRules(built);
            Profile[] profiles = Profile.values();
            for (Profile profile : profiles) {
                enroll(built, profile);
            }
            return built;
        });
    }

    private List<UUID> saveTopics(SectionEntity section, int unit) {
        List<NodeEntity> topics = IntStream.rangeClosed(1, TOPICS_PER_UNIT).mapToObj(topic -> {
            NodeEntity node = new NodeEntity();
            node.setSection(section);
            node.setType(NodeType.PRACTICAL_CHALLENGE);
            node.setName(String.format("U%02dT%02d", unit, topic));
            node.setSortOrder(topic);
            node.setChallengeId(UUID.nameUUIDFromBytes(node.getName().getBytes(StandardCharsets.UTF_8)));
            node.setMandatory(true);
            node.setLivesPolicy(LivesPolicy.STANDARD);
            return node;
        }).toList();
        return nodes.saveAll(topics).stream().map(NodeEntity::getId).toList();
    }

    private void writeRules(Built built) {
        for (int unit = 1; unit <= UNITS; unit++) {
            RuleGroup unitRule = unitRule(built, unit);
            if (unitRule != null) {
                rules.replace(built.unit(unit), RuleOwnerType.SECTION, built.courseCohortId(), unitRule);
            }
            for (int topic = 2; topic <= TOPICS_PER_UNIT; topic++) {
                rules.replace(built.node(unit, topic), RuleOwnerType.NODE, built.courseCohortId(),
                        topicRule(built, unit, topic));
            }
        }
    }

    private static RuleGroup unitRule(Built built, int unit) {
        return switch (unit) {
            case 1 -> null;
            case 4 -> and(leaf(built.unit(3))).withMinXp(UNIT_4_MIN_XP);
            case 8 -> and(leaf(built.unit(7))).withMinXp(UNIT_8_MIN_XP);
            case UNITS -> and(leaf(built.unit(9)), or(leaf(built.unit(7)), leaf(built.unit(8))));
            default -> and(leaf(built.unit(unit - 1)));
        };
    }

    private static RuleGroup topicRule(Built built, int unit, int topic) {
        if (topic % 5 == 0) {
            return and(leaf(built.node(unit, topic - 1)),
                    or(leaf(built.node(unit, topic - 2)), leaf(built.node(unit, topic - 3))));
        }
        return and(leaf(built.node(unit, topic - 1)));
    }

    private void enroll(Built built, Profile profile) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(built.courseCohortId());
        state.setStudentId(profile.studentId());
        state.setActive(true);
        state.setTotalXp(profile.xp());
        studentCourses.save(state);
        completedNodes.saveAll(built.topicIds().subList(0, profile.completedUnits()).stream()
                .flatMap(List::stream)
                .map(nodeId -> CompletedNodeEntity.builder().studentId(profile.studentId()).nodeId(nodeId).build())
                .toList());
    }
}
