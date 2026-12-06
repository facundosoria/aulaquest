package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Structural rules for nested units ("zones"): at most {@link SubsectionGuard#MAX_DEPTH}
 * levels, a zone cannot change parent, a unit with live zones cannot be removed, and a
 * unit cannot require its own ancestors or descendants (it would deadlock).
 */
class SubsectionGuardTest {

    private SectionRepository sections;

    private SubsectionGuard guard;

    private RoadmapEntity roadmap;

    @BeforeEach
    void setUp() {
        sections = mock(SectionRepository.class);
        guard = new SubsectionGuard(sections);
        roadmap = entity(new RoadmapEntity());
    }

    private static <T> T entity(T value) {
        ReflectionTestUtils.setField(value, "id", UUID.randomUUID());
        return value;
    }

    private SectionEntity section(RoadmapEntity owner, SectionEntity parent) {
        SectionEntity section = entity(new SectionEntity());
        section.setRoadmap(owner);
        section.setParentSection(parent);
        if (parent != null) {
            parent.getSubsections().add(section);
        }
        return section;
    }

    /** Builds a chain of {@code levels} sections, each the child of the previous, and returns the deepest. */
    private SectionEntity chain(int levels) {
        SectionEntity current = section(roadmap, null);
        for (int i = 1; i < levels; i++) {
            current = section(roadmap, current);
        }
        return current;
    }

    private static String keyOf(Runnable action) {
        return assertThrows(ApiException.class, action::run).getMessageKey();
    }

    @Test
    @DisplayName("an existing parent of the same roadmap is returned")
    void acceptsValidParent() {
        SectionEntity parent = section(roadmap, null);
        when(sections.findById(parent.getId())).thenReturn(Optional.of(parent));

        assertSame(parent, guard.requireParent(roadmap, parent.getId()));
    }

    @Test
    @DisplayName("an unknown parent is rejected as invalid")
    void rejectsUnknownParent() {
        UUID missing = UUID.randomUUID();
        when(sections.findById(missing)).thenReturn(Optional.empty());

        ApiException failure = assertThrows(ApiException.class, () -> guard.requireParent(roadmap, missing));

        assertEquals("section.parent-invalid", failure.getMessageKey());
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
    }

    @Test
    @DisplayName("a parent that belongs to another roadmap is indistinguishable from a missing one")
    void rejectsParentFromAnotherRoadmap() {
        SectionEntity foreign = section(entity(new RoadmapEntity()), null);
        when(sections.findById(foreign.getId())).thenReturn(Optional.of(foreign));

        assertEquals("section.parent-invalid", keyOf(() -> guard.requireParent(roadmap, foreign.getId())));
    }

    @Test
    @DisplayName("nesting is allowed up to MAX_DEPTH levels below a root and rejected beyond it")
    void depthLimit() {
        // A section at depth d already has d ancestors; a new child would sit at depth d + 1.
        SectionEntity allowed = chain(SubsectionGuard.MAX_DEPTH);
        assertEquals(SubsectionGuard.MAX_DEPTH - 1, allowed.depth());
        when(sections.findById(allowed.getId())).thenReturn(Optional.of(allowed));
        assertSame(allowed, guard.requireParent(roadmap, allowed.getId()));

        SectionEntity tooDeep = section(roadmap, allowed);
        assertEquals(SubsectionGuard.MAX_DEPTH, tooDeep.depth());
        when(sections.findById(tooDeep.getId())).thenReturn(Optional.of(tooDeep));
        ApiException failure = assertThrows(ApiException.class, () -> guard.requireParent(roadmap, tooDeep.getId()));
        assertEquals("section.too-deep", failure.getMessageKey());
    }

    @Test
    @DisplayName("the parent of an existing zone can only be restated, never changed")
    void parentIsImmutable() {
        SectionEntity parent = section(roadmap, null);
        SectionEntity zone = section(roadmap, parent);

        assertDoesNotThrow(() -> guard.requireSameParent(zone, null));
        assertDoesNotThrow(() -> guard.requireSameParent(zone, parent.getId()));
        assertEquals("section.parent-immutable", keyOf(() -> guard.requireSameParent(zone, UUID.randomUUID())));
    }

    @Test
    @DisplayName("a root unit cannot be given a parent after creation")
    void rootCannotAdoptParent() {
        SectionEntity root = section(roadmap, null);

        assertEquals("section.parent-immutable", keyOf(() -> guard.requireSameParent(root, UUID.randomUUID())));
    }

    @Test
    @DisplayName("removing a unit with live zones is a conflict that reports how many")
    void blocksRemovalWithSubsections() {
        SectionEntity parent = section(roadmap, null);
        section(roadmap, parent);
        section(roadmap, parent);

        ApiException failure = assertThrows(ApiException.class, () -> guard.requireNoSubsections(parent));

        assertEquals("section.has-subsections", failure.getMessageKey());
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(List.of(parent.getId(), 2L), List.of(failure.getArgs()[0], failure.getArgs()[1]));
    }

    @Test
    @DisplayName("a unit without zones can be removed")
    void allowsRemovalWithoutSubsections() {
        assertDoesNotThrow(() -> guard.requireNoSubsections(section(roadmap, null)));
    }

    @Test
    @DisplayName("a unit cannot require an ancestor or any descendant, at any depth")
    void containmentIsRejected() {
        SectionEntity root = section(roadmap, null);
        SectionEntity middle = section(roadmap, root);
        SectionEntity leaf = section(roadmap, middle);
        SectionEntity sibling = section(roadmap, null);

        assertEquals("section.prerequisite-containment",
                keyOf(() -> guard.requireNoContainment(leaf, List.of(root.getId()))));
        assertEquals("section.prerequisite-containment",
                keyOf(() -> guard.requireNoContainment(root, List.of(sibling.getId(), leaf.getId()))));
        assertDoesNotThrow(() -> guard.requireNoContainment(root, List.of(sibling.getId())));
        assertDoesNotThrow(() -> guard.requireNoContainment(leaf, List.of()));
    }
}
