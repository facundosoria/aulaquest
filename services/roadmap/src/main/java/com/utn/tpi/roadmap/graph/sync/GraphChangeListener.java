package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.entities.TypedRelationEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleGroupEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleOperandEntity;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.event.spi.EventSource;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;

import java.nio.ByteBuffer;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Detecta los cambios de estructura en Postgres y marca su roadmap en
 * {@code graph_sync_pending} dentro de la misma transacción (T-18.3, DEC-021).
 */
@Slf4j
public final class GraphChangeListener
        implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    // Hibernate avisa cada alta, cambio o baja durante el flush. Acá solo se
    // anotan los ids; antes del commit (ya con todo escrito) se resuelve con
    // SQL a qué roadmap pertenece cada uno y se escribe la marca en la misma
    // conexión: o se confirman el cambio y la marca, o ninguno. Después de un
    // commit exitoso se avisa para copiar enseguida.
    //
    // No ve los UPDATE nativos (por ejemplo restaurar una arista dada de
    // baja): esos los encuentra la reconciliación.

    /** Cambios anotados por sesión, hasta que la transacción termina. */
    private final Map<SharedSessionContractImplementor, PendingChanges> bySession = new ConcurrentHashMap<>();

    /** Alta de la marca para el motor de la base ({@link GraphSyncMarks#insertSql()}). */
    private final String insertSql;

    /** Recibe los roadmaps marcados cuando la transacción se confirmó. */
    private final Consumer<Set<UUID>> afterCommit;

    /**
     * Listener con la sentencia de alta y su aviso posterior al commit.
     *
     * @param markInsertSql alta de la marca para el motor de la base
     * @param onCommitted recibe los roadmaps cambiados en cada commit exitoso
     */
    public GraphChangeListener(String markInsertSql, Consumer<Set<UUID>> onCommitted) {
        this.insertSql = markInsertSql;
        this.afterCommit = onCommitted;
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        record(event.getSession(), event.getEntity(), event.getId());
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        record(event.getSession(), event.getEntity(), event.getId());
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        record(event.getSession(), event.getEntity(), event.getId());
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private void record(EventSource session, Object entity, Object id) {
        PendingChanges probe = new PendingChanges();
        if (!probe.add(entity, id)) {
            return;
        }
        bySession.computeIfAbsent(session, this::register).merge(probe);
    }

    // Una sola pareja de procesos por transacción: el primero escribe la
    // marca antes del commit y el segundo avisa después.
    private PendingChanges register(SharedSessionContractImplementor session) {
        PendingChanges changes = new PendingChanges();
        EventSource source = (EventSource) session;
        source.getActionQueue().registerProcess(this::markBeforeCommit);
        source.getActionQueue().registerProcess(this::notifyAfterCompletion);
        return changes;
    }

    private void markBeforeCommit(SessionImplementor session) {
        PendingChanges changes = bySession.get(session);
        if (changes == null) {
            return;
        }
        Set<UUID> roadmapIds = changes.resolve(session);
        changes.markedRoadmaps().addAll(roadmapIds);
        Timestamp markedAt = Timestamp.from(GraphSyncMarks.now());
        roadmapIds.forEach(roadmapId -> {
            session.createNativeMutationQuery(insertSql)
                    .setParameter("roadmapId", roadmapId)
                    .setParameter("markedAt", markedAt)
                    .executeUpdate();
            session.createNativeMutationQuery(GraphSyncMarks.TOUCH_SQL)
                    .setParameter("roadmapId", roadmapId)
                    .setParameter("markedAt", markedAt)
                    .executeUpdate();
        });
    }

    private void notifyAfterCompletion(boolean success, SharedSessionContractImplementor session) {
        PendingChanges changes = bySession.remove(session);
        if (!success || changes == null || changes.markedRoadmaps().isEmpty()) {
            return;
        }
        try {
            afterCommit.accept(Set.copyOf(changes.markedRoadmaps()));
        } catch (RuntimeException failure) {
            // La marca ya quedó guardada: el respaldo programado la va a copiar.
            log.warn("No se pudo avisar la copia inmediata a Neo4j de {}", changes.markedRoadmaps(), failure);
        }
    }

    /**
     * Ids cambiados en una transacción, agrupados por cómo se llega a su roadmap.
     */
    static final class PendingChanges {

        /** Roadmaps que se conocen directo (roadmap, relaciones, tipos ocultos). */
        private final Set<UUID> roadmaps = ConcurrentHashMap.newKeySet();

        /** Unidades cambiadas o dueñas de una regla o un requisito cambiado. */
        private final Set<UUID> sections = ConcurrentHashMap.newKeySet();

        /** Nodos cambiados o dueños de una regla o un prerrequisito cambiado. */
        private final Set<UUID> nodes = ConcurrentHashMap.newKeySet();

        /** Grupos de regla de un operando cambiado. */
        private final Set<UUID> ruleGroups = ConcurrentHashMap.newKeySet();

        /** Roadmaps ya marcados, para el aviso posterior al commit. */
        private final Set<UUID> marked = ConcurrentHashMap.newKeySet();

        /**
         * Anota el cambio si es de una tabla de estructura.
         *
         * @param entity entidad escrita
         * @param id id de la entidad
         * @return false si la entidad no es parte de la estructura
         */
        @SuppressWarnings("PMD.CognitiveComplexity")
        boolean add(Object entity, Object id) {
            switch (entity) {
                case RoadmapEntity ignored -> roadmaps.add((UUID) id);
                case SectionEntity ignored -> sections.add((UUID) id);
                case NodeEntity ignored -> nodes.add((UUID) id);
                case NodePrerequisiteEntity edge -> nodes.add(edge.getNodeId());
                case SectionPrerequisiteEntity edge -> sections.add(edge.getSectionId());
                case UnlockRuleGroupEntity group -> addOwner(group.getOwnerType(), group.getOwnerId());
                case UnlockRuleOperandEntity operand -> ruleGroups.add(operand.getGroupId());
                case TypedRelationEntity relation -> roadmaps.add(relation.getRoadmapId());
                case HiddenRelationTypeEntity hidden -> roadmaps.add(hidden.getRoadmapId());
                default -> {
                    return false;
                }
            }
            return true;
        }

        /**
         * Suma los cambios de otra anotación.
         *
         * @param other cambios a sumar
         */
        void merge(PendingChanges other) {
            roadmaps.addAll(other.roadmaps);
            sections.addAll(other.sections);
            nodes.addAll(other.nodes);
            ruleGroups.addAll(other.ruleGroups);
        }

        /** @return roadmaps marcados en esta transacción */
        Set<UUID> markedRoadmaps() {
            return marked;
        }

        private void addOwner(RuleOwnerType ownerType, UUID ownerId) {
            if (ownerType == RuleOwnerType.SECTION) {
                sections.add(ownerId);
            } else {
                nodes.add(ownerId);
            }
        }

        // Corre antes del commit, con todo ya escrito: las consultas ven las
        // filas nuevas y las dadas de baja de esta misma transacción.
        Set<UUID> resolve(SessionImplementor session) {
            Set<UUID> result = new HashSet<>(roadmaps);
            Set<UUID> sectionIds = new HashSet<>(sections);
            Set<UUID> nodeIds = new HashSet<>(nodes);
            if (!ruleGroups.isEmpty()) {
                List<Object[]> owners = session.createNativeQuery(
                                "SELECT owner_id, owner_type FROM unlock_rule_group WHERE id IN (:ids)", Object[].class)
                        .setParameterList("ids", ruleGroups)
                        .getResultList();
                owners.forEach(owner -> (RuleOwnerType.SECTION.name().equals(String.valueOf(owner[1]))
                        ? sectionIds : nodeIds).add(asUuid(owner[0])));
            }
            if (!sectionIds.isEmpty()) {
                result.addAll(uuids(session, "SELECT roadmap_id FROM section WHERE id IN (:ids)", sectionIds));
            }
            if (!nodeIds.isEmpty()) {
                result.addAll(uuids(session, "SELECT s.roadmap_id FROM node n JOIN section s ON s.id = n.section_id "
                        + "WHERE n.id IN (:ids)", nodeIds));
            }
            return result;
        }

        private static List<UUID> uuids(SessionImplementor session, String sql, Collection<UUID> ids) {
            List<Object> rows = session.createNativeQuery(sql, Object.class)
                    .setParameterList("ids", ids)
                    .getResultList();
            return rows.stream().map(PendingChanges::asUuid).toList();
        }

        // Postgres devuelve la columna uuid como UUID; H2, como sus 16 bytes.
        static UUID asUuid(Object value) {
            if (value instanceof UUID uuid) {
                return uuid;
            }
            if (value instanceof byte[] bytes) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                return new UUID(buffer.getLong(), buffer.getLong());
            }
            return UUID.fromString(String.valueOf(value));
        }
    }
}
