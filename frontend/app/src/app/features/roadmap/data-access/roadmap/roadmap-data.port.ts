import type {
  RoadmapLayoutDocument,
  VersionedRoadmapLayout,
} from '../../domain/roadmap-layout.models';
import { Observable } from 'rxjs';

import {
  Activity,
  BoundaryText,
  CatalogRelationType,
  Student,
  Connection,
  CourseMaterials,
  CourseSummary,
  ItemEffect,
  MaterialSection,
  NewActivity,
  NodeAiMode,
  NewSection,
  NodeDetail,
  NodeEditLogEntry,
  NodeRules,
  RuleGroup,
  PrerequisiteMode,
  Progress,
  Roadmap,
  RoadmapRelation,
  Section,
  SectionMaterials,
  SectionReadingProgress,
  StudentLevel,
} from './roadmap.models';

/**
 * A typed relation to create (HU-65): two pieces of the roadmap and one of the five catalog
 * types. `requires` is not created from here — it lives in the node or unit rules.
 */
export interface NewTypedRelation {
  sourceId: string;
  targetId: string;
  relationType: CatalogRelationType;
  /** Own name of the edge; the type name is used when absent. */
  label?: string;
}

/** What the map can change of an existing typed relation; absent fields keep their value. */
export interface RelationPatch {
  relationType?: CatalogRelationType;
  /** Own name of the edge; null removes it and falls back to the translated type. */
  label?: string | null;
  /** Whether the student sees the edge. */
  visible?: boolean;
}

/**
 * Single data gateway of the front (01-arquitectura-y-stack.md §4). No component
 * calls `HttpClient` directly: everything goes through here. Two interchangeable implementations
 * with one line in `app.config.ts`:
 *   - `InMemoryRoadmapAdapter` (Phases 0-2): reads the seed, mutates in memory, persists in
 *     localStorage. Simulates the already consolidated JSON the BFF would return.
 *   - `HttpRoadmapAdapter` (Phase 3): hits the real BFF.
 */
/** How a roadmap read reports a failure (T-33.1 review). */
export interface RoadmapReadOptions {
  /**
   * The screen explains a failure itself (a student asked to pick a group sees the picker), so no
   * global error toast is shown for this read.
   */
  quiet?: boolean;
}

export abstract class RoadmapDataPort {
  /** Loads the shared layout, or null when none exists. */
  abstract loadLayout(roadmapId: string): Observable<VersionedRoadmapLayout | null>;
  /** Atomically replaces the document using its current strong ETag. */
  abstract saveLayout(
    roadmapId: string,
    document: RoadmapLayoutDocument,
    etag: string,
  ): Observable<VersionedRoadmapLayout>;
  /** Restores the automatic layout if the ETag is current. */
  abstract resetLayout(roadmapId: string, etag: string): Observable<void>;

  /** `groupId`: group the student chose, when the backend asks for one (HU-44, T-33.1). */
  abstract getRoadmap(
    courseCohortId: string,
    groupId?: string,
    options?: RoadmapReadOptions,
  ): Observable<Roadmap>;
  /**
   * Reconciles the units with the active sections of Courses (HU-37, T-37.2) and returns the
   * roadmap as it is left — mirrors POST /courses/{courseId}/sections/sync. Idempotent: nodes,
   * rules and student progress are kept. Fails with 503 when Courses does not answer (nothing is
   * changed), 409 when the course is archived and 404 when the sync is turned off.
   */
  abstract syncSections(courseCohortId: string): Observable<Roadmap>;
  abstract addSection(
    courseCohortId: string,
    dto: NewSection,
    sortOrder?: number,
  ): Observable<Section>;
  abstract updateSection(
    courseCohortId: string,
    sectionId: string,
    dto: NewSection,
  ): Observable<Section>;
  /** Changes student visibility of an OWN roadmap unit; COURSE units are controlled by Courses. */
  abstract updateSectionVisibility(
    courseCohortId: string,
    sectionId: string,
    isVisible: boolean,
  ): Observable<Section>;
  abstract removeSection(courseCohortId: string, sectionId: string): Observable<void>;
  /** Moves a section one position up/down (same pattern as moveActivity). */
  abstract moveSection(
    courseCohortId: string,
    sectionId: string,
    direction: 'up' | 'down',
  ): Observable<void>;
  /** Reorders all sections of the roadmap in one sequence (T-62.5). */
  abstract reorderSections(courseCohortId: string, orderedIds: string[]): Observable<void>;

  // Activities within a section (Phase 2 — Moodle-style editor).
  abstract addActivity(
    courseCohortId: string,
    sectionId: string,
    dto: NewActivity,
    /** 1-based position inside the unit; the backend shifts the following nodes. Absent appends. */
    sortOrder?: number,
    rule?: RuleGroup,
  ): Observable<Activity>;
  /** Recreates a challenge from an authorized source node while cloning a course roadmap. */
  cloneChallengeActivity(
    destinationCohortId: string,
    sectionId: string,
    sourceCohortId: string,
    sourceNodeId: string,
    dto: NewActivity,
    sortOrder?: number,
  ): Observable<Activity> {
    void sourceCohortId;
    void sourceNodeId;
    return this.addActivity(destinationCohortId, sectionId, dto, sortOrder);
  }
  abstract updateActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    dto: NewActivity,
  ): Observable<Activity>;
  /**
   * Renames the start or end node of a unit (HU-64) and replaces its text. Only those two fields
   * are the teacher's on a boundary: the backend refuses any other change to it.
   */
  abstract updateBoundaryText(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    text: BoundaryText,
  ): Observable<Activity>;
  /**
   * Creates again the start and the end the teacher deleted from a unit (HU-64), with their
   * default name and no text. Returns the nodes created; none when the unit had both.
   */
  abstract restoreBoundaries(courseCohortId: string, sectionId: string): Observable<Activity[]>;
  abstract removeActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
  ): Observable<void>;
  /** Moves an activity one position up/down (linear movement, 05 §5). */
  abstract moveActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    direction: 'up' | 'down',
  ): Observable<void>;

  /**
   * Moves an activity next to another one in its unit, before or after it (mirrors PATCH
   * /nodes/{id} with `sort_order`). The backend shifts the siblings; the target node's own order is
   * used, so it works even when `sort_order` has gaps after a delete.
   */
  abstract reorderActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    targetActivityId: string,
    before: boolean,
  ): Observable<void>;

  /**
   * Exchanges the order of two nodes of the same unit, keeping every other sibling where it is —
   * mirrors two PATCH /nodes/{id} with the `sort_order` of the other one. A node dropped on a
   * sibling of its unit takes its place and its rules.
   */
  abstract swapActivityOrder(
    courseCohortId: string,
    sectionId: string,
    firstActivityId: string,
    secondActivityId: string,
  ): Observable<void>;

  /**
   * Moves a node to another unit of the same roadmap, as the drag and drop of the map does —
   * mirrors PATCH /nodes/{id}/section with `section_id`. The node is appended at the end of the
   * destination unit. The backend may not expose it yet: the caller must be able to say so.
   */
  abstract moveActivityToSection(
    courseCohortId: string,
    activityId: string,
    sectionId: string,
  ): Observable<void>;

  /**
   * Marks a node available or not (T-41.3) — mirrors PATCH /nodes/{nodeId}/availability.
   * Visible but not startable while false.
   */
  abstract updateAvailability(
    courseCohortId: string,
    nodeId: string,
    available: boolean,
  ): Observable<Activity>;

  /**
   * Turns the platform AI on or off for one node — mirrors PATCH /nodes/{nodeId}/ai with
   * `{ uses_ai }`. The backend may not offer the endpoint yet (404/405); the caller decides how to
   * report that, the port does not hide it.
   */
  abstract updateAiUsage(
    courseCohortId: string,
    nodeId: string,
    usesAi: boolean | null,
    mode?: NodeAiMode,
  ): Observable<Activity>;

  /** Effects of the items the challenge allows; empty means none. */
  abstract updateItemEffects(
    courseCohortId: string,
    nodeId: string,
    effects: readonly ItemEffect[] | null,
  ): Observable<Activity>;

  /**
   * All linkable materials of Courses can be attached to a roadmap unit's content nodes (HU-04,
   * T-04.3), keyed by roadmap section id. Courses owns these materials; every unit in every
   * roadmap for the course sees the same course-wide collection.
   */
  abstract listSectionMaterials(
    courseCohortId: string,
    sections: MaterialSection[],
  ): Observable<Record<string, SectionMaterials>>;

  /** Relocates a node in the graphic editor (posicion_x/posicion_y, 05 §5/§6). */
  abstract moveNode(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    x: number,
    y: number,
  ): Observable<void>;

  // Connections (prerequisites) between nodes — mirrors POST/DELETE /conexiones.
  abstract addConnection(
    courseCohortId: string,
    nodeOriginId: string,
    nodeDestinationId: string,
  ): Observable<Connection>;
  abstract removeConnection(courseCohortId: string, connectionId: string): Observable<void>;

  /**
   * Creates an informative relation between two nodes or two units (HU-65) — mirrors
   * POST /roadmaps/{roadmapId}/relations. Only the four informative types are accepted: `requires`
   * is saved by the node or unit rules ({@link addConnection}) and the backend answers 400
   * `relation.requires-uses-rules`. Fails with 400 for a type outside the catalog, a self loop or
   * endpoints of another roadmap, and with 409 for a duplicate or an archived course.
   */
  abstract addRelation(
    courseCohortId: string,
    relation: NewTypedRelation,
  ): Observable<RoadmapRelation>;

  /**
   * Changes the type, the own label or the visibility of a typed relation — mirrors
   * PATCH /roadmaps/{roadmapId}/relations/{relationId}. `requires` is not edited here: it is a
   * node rule, so the backend refuses it and the front never offers it.
   */
  abstract updateRelation(
    courseCohortId: string,
    relationId: string,
    patch: RelationPatch,
  ): Observable<RoadmapRelation>;

  /**
   * Removes a typed relation — mirrors DELETE /roadmaps/{roadmapId}/relations/{relationId}. The
   * backend deletes it logically; `requires` is removed through the rules, not here.
   */
  abstract removeRelation(courseCohortId: string, relationId: string): Observable<void>;

  /**
   * Replaces the relation types the student does not see — mirrors PUT
   * /roadmaps/{roadmapId}/hidden-relation-types (HU-65 CA3). Hiding `REQUIRES` only changes the
   * drawing, not the unlock.
   */
  abstract setHiddenRelationTypes(
    courseCohortId: string,
    types: readonly CatalogRelationType[],
  ): Observable<void>;

  /**
   * Replaces the rules of a unit — mirrors PATCH /sections/{sectionId}/rules: saves the mode and
   * leaves exactly `prerequisiteSectionIds` as the units to complete (every mandatory node passed)
   * before entering it. Fails with 400 if a unit is not in the same roadmap and with 409 if it
   * would close a cycle.
   */
  abstract updateSectionRules(
    courseCohortId: string,
    sectionId: string,
    mode: PrerequisiteMode,
    prerequisiteSectionIds: string[],
  ): Observable<void>;

  /**
   * Replaces the rules of a unit with a rule tree (HU-58) — mirrors PATCH /sections/{sectionId}/rules
   * with `{ rule }`: units combined with AND / OR plus an optional `minXp` the student also needs.
   * Only for rules a flat one cannot say; a flat rule keeps using {@link updateSectionRules}. An
   * empty root without `minXp` clears the rules. Fails with 400 for an invalid `minXp`, a repeated
   * unit or one of another roadmap, and with 409 if it would close a cycle. The backend refuses
   * `minXp` with 400 `rule.min-xp-not-enforced` until the gate evaluates it (roadmap PR 268).
   */
  abstract updateSectionRuleTree(
    courseCohortId: string,
    sectionId: string,
    rule: RuleGroup,
  ): Observable<void>;

  /**
   * Replaces the unlock rules of a node (HU-13) — mirrors PATCH /nodes/{nodeId}/rules: saves the
   * mode and leaves exactly `prerequisiteNodeIds` as the node's prerequisites. Fails with 400 if a
   * prerequisite is not in the same roadmap and with 409 if it would close a cycle.
   */
  abstract updateRules(
    courseCohortId: string,
    nodeId: string,
    mode: PrerequisiteMode,
    prerequisiteNodeIds: string[],
  ): Observable<NodeRules>;

  /**
   * Replaces the rules of a node with a rule tree (HU-59) — mirrors PATCH /nodes/{nodeId}/rules
   * with `{ rule }`: groups of nodes combined with AND / OR. Only for nested rules; a flat rule
   * keeps using {@link updateRules}. An empty root clears the rules. Fails with 400 for an empty
   * nested group, a node repeated in one group, too much nesting or a node of another roadmap,
   * and with 409 if it would close a cycle.
   */
  abstract updateRuleTree(
    courseCohortId: string,
    nodeId: string,
    rule: RuleGroup,
  ): Observable<NodeRules>;

  /** Course-cohorts that have a roadmap. In production they come from Courses (Topic 02). */
  abstract listCourses(): Observable<CourseSummary[]>;

  /**
   * Creates a course-cohort with an empty roadmap. Only the mock does it: in production the courses
   * come from Courses (Topic 02) and Roadmap never creates them.
   */
  abstract createCourse(name: string): Observable<CourseSummary>;

  /** Removes a course-cohort and its roadmap. Only the mock does it, same as `createCourse`. */
  abstract removeCourse(courseCohortId: string): Observable<void>;

  abstract getProgress(
    studentId: string,
    courseCohortId: string,
    groupId?: string,
  ): Observable<Progress>;
  /** Level of the logged-in student in the course (HU-38). Resolved by the backend, never computed here. */
  abstract getMyLevel(courseCohortId: string): Observable<StudentLevel>;

  abstract getSectionReadingProgress(
    studentId: string,
    courseCohortId: string,
    sectionId: string,
  ): Observable<SectionReadingProgress>;
  abstract registerProgress(
    studentId: string,
    courseCohortId: string,
    earnedXp: number,
    nodeId?: string,
    lives?: number,
  ): Observable<Progress>;
  /**
   * Detail of a content node for the student (HU-05) — mirrors GET /courses/{courseId}/nodes/{nodeId}.
   * The student comes from the session, never from a parameter. A locked unit answers
   * `status: 'locked'` with no title nor material; a node of another course fails with 403.
   */
  abstract getNodeEditLog(nodeId: string): Observable<NodeEditLogEntry[]>;

  abstract getNodeDetail(courseCohortId: string, nodeId: string): Observable<NodeDetail>;
  /**
   * Real theory material of the course grouped by unit (T-46.2) — mirrors
   * GET /courses/{courseId}/materials (STUDENT only). The student comes from the session. Fails with
   * 403 `student.not-enrolled` if the student is not enrolled in the course.
   */
  abstract getUnitMaterials(courseCohortId: string): Observable<CourseMaterials>;
  abstract markContentRead(
    studentId: string,
    courseCohortId: string,
    nodeId: string,
  ): Observable<Progress>;
  abstract getStudents(courseCohortId: string): Observable<Student[]>;
}
