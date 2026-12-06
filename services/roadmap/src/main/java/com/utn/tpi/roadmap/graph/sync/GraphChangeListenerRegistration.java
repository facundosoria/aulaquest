package com.utn.tpi.roadmap.graph.sync;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Registra {@link GraphChangeListener} en Hibernate al arrancar (T-18.3): así
 * cualquier escritura de estructura deja su marca sin tocar los servicios.
 */
@Component
@RequiredArgsConstructor
public class GraphChangeListenerRegistration {

    /** Fábrica de JPA de Postgres, de la que sale el registro de eventos. */
    private final EntityManagerFactory entityManagerFactory;

    /** Publica {@link GraphStructureChanged} después de cada commit. */
    private final ApplicationEventPublisher events;

    /** Sentencia de alta de la marca para el motor de la base. */
    private final GraphSyncMarks marks;

    /** Agrega el listener a los eventos de alta, cambio y baja. */
    @PostConstruct
    void register() {
        GraphChangeListener listener = new GraphChangeListener(marks.insertSql(),
                roadmapIds -> events.publishEvent(new GraphStructureChanged(roadmapIds)));
        EventListenerRegistry registry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry()
                .getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, listener);
        registry.appendListeners(EventType.POST_UPDATE, listener);
        registry.appendListeners(EventType.POST_DELETE, listener);
    }
}
