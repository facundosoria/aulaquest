package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoadmapLayoutStoreTest {
    private final UUID id = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final RoadmapRef ref = new RoadmapRef(UUID.randomUUID(), id, true);
    private final RoadmapRepository roadmaps = mock(RoadmapRepository.class);
    private final RoadmapLayoutRepository layouts = mock(RoadmapLayoutRepository.class);
    private final RoadmapLayoutStore store = new RoadmapLayoutStore(roadmaps, layouts);

    @BeforeEach
    void setUp() {
        when(roadmaps.findByIdForUpdate(id)).thenReturn(Optional.of(new RoadmapEntity()));
    }

    @Test
    void initialReadAndFirstWrite() {
        RoadmapLayoutStore.Snapshot initial = store.read(ref);
        assertEquals(RoadmapLayoutStore.EMPTY_DOCUMENT, initial.document());
        RoadmapLayoutStore.Snapshot updated = store.replace(ref, initial.etag(), "{}", actor);
        assertNotEquals(initial.etag(), updated.etag());
        verify(layouts).save(any(RoadmapLayoutEntity.class));
    }

    @Test
    void rejectsMissingAndStaleRevision() {
        ApiException missing = assertThrows(ApiException.class, () -> store.replace(ref, null, "{}", actor));
        assertEquals(428, missing.getStatusCode().value());
        ApiException stale = assertThrows(ApiException.class, () -> store.replace(ref, "\"old\"", "{}", actor));
        assertEquals(412, stale.getStatusCode().value());
    }

    @Test
    void rejectsWildcardAndAcceptsWeakAndCommaSeparatedTags() {
        RoadmapLayoutEntity entity = new RoadmapLayoutEntity();
        entity.setRoadmapId(id);
        when(layouts.findById(id)).thenReturn(Optional.of(entity));

        RoadmapLayoutStore.Snapshot initial = store.read(ref);
        ApiException wildcard = assertThrows(ApiException.class, () -> store.replace(ref, "*", "{}", actor));
        assertEquals(412, wildcard.getStatusCode().value());
        assertEquals("layout.precondition-failed", wildcard.getMessageKey());

        RoadmapLayoutStore.Snapshot s1 = store.replace(ref, initial.etag(), "{}", actor);
        assertNotEquals(initial.etag(), s1.etag());
        RoadmapLayoutStore.Snapshot s2 = store.replace(ref, "W/" + s1.etag(), "{}", actor);
        assertNotEquals(s1.etag(), s2.etag());
        RoadmapLayoutStore.Snapshot s3 = store.replace(ref, "\"stale\", " + s2.etag(), "{}", actor);
        assertNotEquals(s2.etag(), s3.etag());
        ApiException blank = assertThrows(ApiException.class, () -> store.replace(ref, "   ", "{}", actor));
        assertEquals(428, blank.getStatusCode().value());
    }

    @Test
    void resetAdvancesVersionRatherThanReusingInitialTag() {
        RoadmapLayoutEntity current = new RoadmapLayoutEntity();
        current.setRoadmapId(id);
        current.setVersion(1);
        current.setDocument("{}");
        when(layouts.findById(id)).thenReturn(Optional.of(current));
        String oldTag = store.read(ref).etag();
        store.reset(ref, oldTag, actor);
        assertEquals(2, current.getVersion());
        assertEquals(RoadmapLayoutStore.EMPTY_DOCUMENT, current.getDocument());
        assertNotEquals(oldTag, store.read(ref).etag());
    }
}
