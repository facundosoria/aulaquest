import type {
  RoadmapLayoutDocument,
  VersionedRoadmapLayout,
} from '../../domain/roadmap-layout.models';
import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable, catchError, map, of, throwError } from 'rxjs';
import { RoadmapDataPort, type NewTypedRelation, type RelationPatch } from './roadmap-data.port';
import { needsRuleTree, ruleLeaves, validateRule, withoutElement } from '../../domain/rule-tree';
import { missingRuleOf } from '../../domain/missing-rule';
import { blockReasonOf } from '../../domain/unlock-rules';
import {
  Activity,
  type BoundaryText,
  type NodeBoundary,
  Student,
  Connection,
  CourseMaterials,
  CourseSummary,
  MaterialSection,
  NewActivity,
  NodeAiMode,
  NewSection,
  NodeDetail,
  NodeMaterial,
  UnlockedNodeDetail,
  NodeRules,
  CatalogRelationType,
  NodeEditLogEntry,
  PrerequisiteMode,
  RuleGroup,
  Progress,
  Roadmap,
  RoadmapRelation,
  Section,
  SectionMaterials,
  SectionReadingProgress,
  StudentLevel,
  type ItemEffect,
  sortOrderOf,
  isCountableStudentActivity,
  withSubsections,
} from './roadmap.models';
import { CATALOG_TO_WIRE_RELATION } from './generic-graph.models';
import { levelFromCurve } from '../mocks/level-curve';
import {
  COURSE_SEED_ID,
  DEMO_STUDENT_ID,
  studentsSeed,
  seedProgress,
  roadmapSeed,
} from '../mocks/seed';

// Storage keys frozen (phase 5): the seed course keeps this exact key, and any
// other course is stored under `${LS_KEY}:${courseCohortId}`.
const LS_KEY = 'roadmap-mock-v3';
const PROGRESS_LS_KEY = 'progress-mock-v3';

// Default position grid for nodes without posicion_x/y (new creations, or old localStorage
// data from before this editor) — non-overlapping, in columns of 4 (same width
// the serpentine of `section-map.ts` used before the editor exposed the position).
const GRID_COLS = 4;
const GRID_CW = 170;
const GRID_CH = 150;
const GRID_X0 = 100;
const GRID_Y0 = 100;

function positionDefault(index: number): { positionX: number; positionY: number } {
  return {
    positionX: GRID_X0 + (index % GRID_COLS) * GRID_CW,
    positionY: GRID_Y0 + Math.floor(index / GRID_COLS) * GRID_CH,
  };
}

/** Id for a course created in the mock (a UUID, like the courseCohortId of Courses). */
function newCourseId(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `curso-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}

function storageKey(courseCohortId: string): string {
  return courseCohortId === COURSE_SEED_ID ? LS_KEY : `${LS_KEY}:${courseCohortId}`;
}

/** Business error simulating the backend's ProblemDetail (400/409, see openapi). */
class RoadmapApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
  }
}

/**
 * Implementation of {@link RoadmapDataPort} for Phases 0-2. Starts from the seed, mutates in
 * memory and persists each course's graph in localStorage — survives a refresh without a backend.
 * Returns copies (`structuredClone`) so no component mutates the internal state.
 *
 * One roadmap per course-cohort, like the backend: reading a course without a roadmap fails with
 * 404, and adding the first section creates it. The seed course always exists.
 */
@Injectable()
export class InMemoryRoadmapAdapter extends RoadmapDataPort {
  private readonly layouts = new Map<
    string,
    { document: RoadmapLayoutDocument | null; version: number }
  >();

  loadLayout(id: string): Observable<VersionedRoadmapLayout | null> {
    const entry = this.layouts.get(id);
    return of(
      entry?.document
        ? { document: structuredClone(entry.document), etag: `"${entry.version}"` }
        : null,
    );
  }

  saveLayout(
    id: string,
    document: RoadmapLayoutDocument,
    etag: string,
  ): Observable<VersionedRoadmapLayout> {
    const current = this.layouts.get(id);
    if (!etag) return throwError(() => new RoadmapApiError('If-Match required', 428));
    if (current ? etag !== `"${current.version}"` : etag !== '*')
      return throwError(() => new RoadmapApiError('Stale layout', 412));
    const entry = { document: structuredClone(document), version: (current?.version ?? 0) + 1 };
    this.layouts.set(id, entry);
    return of({ document: structuredClone(entry.document), etag: `"${entry.version}"` });
  }

  resetLayout(id: string, etag: string): Observable<void> {
    const current = this.layouts.get(id);
    if (!etag) return throwError(() => new RoadmapApiError('If-Match required', 428));
    if (!current || etag !== `"${current.version}"`)
      return throwError(() => new RoadmapApiError('Stale layout', 412));
    this.layouts.set(id, { document: null, version: current.version + 1 });
    return of(undefined);
  }

  private readonly roadmaps = new Map<string, Roadmap>([
    [COURSE_SEED_ID, this.load(COURSE_SEED_ID)!],
  ]);
  private readonly students: Student[] = studentsSeed();

  getRoadmap(courseCohortId: string): Observable<Roadmap> {
    // Always re-read: another tab may have rewritten the course in localStorage.
    const roadmap = this.load(courseCohortId);
    if (roadmap?.courseCohortId !== courseCohortId) {
      return throwError(
        () => new RoadmapApiError(`No hay roadmap mock para ${courseCohortId}`, 404),
      );
    }
    this.roadmaps.set(courseCohortId, roadmap);
    return of(structuredClone(roadmap));
  }

  syncSections(courseCohortId: string): Observable<Roadmap> {
    // The mock has no Courses to reconcile with: the units are left as they are.
    return this.getRoadmap(courseCohortId);
  }

  listCourses(): Observable<CourseSummary[]> {
    const ids = [COURSE_SEED_ID, ...this.storedCourseIds().filter(id => id !== COURSE_SEED_ID)];
    const courses = ids
      .map(id => this.roadmapOf(id))
      .filter((rm): rm is Roadmap => rm !== undefined)
      .map(rm => ({ courseCohortId: rm.courseCohortId, name: rm.name }));
    return of(courses);
  }

  createCourse(name: string): Observable<CourseSummary> {
    const roadmap = this.create(newCourseId(), name.trim());
    this.save(roadmap);
    return of({ courseCohortId: roadmap.courseCohortId, name: roadmap.name });
  }

  removeCourse(courseCohortId: string): Observable<void> {
    // The seed course would come back from the seed on the next read: refuse it instead.
    if (courseCohortId === COURSE_SEED_ID) {
      return throwError(() => new RoadmapApiError('El curso de ejemplo no se puede eliminar', 409));
    }
    this.roadmaps.delete(courseCohortId);
    try {
      localStorage.removeItem(storageKey(courseCohortId));
    } catch {
      /* localStorage unavailable — it only lived in memory */
    }
    return of(void 0);
  }

  addSection(courseCohortId: string, dto: NewSection): Observable<Section> {
    // Like the backend, the first section creates the course's roadmap.
    const roadmap = this.roadmapOf(courseCohortId) ?? this.create(courseCohortId);
    // A zone goes inside its section (HU-58), like the backend's parent_section_id: a unit or
    // another zone
    const parent = dto.parentSectionId ? this.section(roadmap, dto.parentSectionId) : undefined;
    if (dto.parentSectionId && !parent) {
      return throwError(
        () => new RoadmapApiError(`No existe la unidad ${dto.parentSectionId}`, 404),
      );
    }
    const siblings = parent ? (parent.subsections ?? []) : roadmap.sections;
    const order = siblings.length + 1;
    const section: Section = {
      // A zone carries the id of the section that holds it, like a node does: two zones with the
      // same order in different sections, made in the same millisecond, never share an id
      id: `${parent ? `${parent.id}-z` : 'u'}${order}-${Date.now().toString(36)}`,
      name: dto.name,
      xpThreshold: dto.xpThreshold,
      order,
      activities: [],
      biome: dto.biome,
      ...(parent ? { parentSectionId: parent.id } : {}),
    };
    if (parent) parent.subsections = [...siblings, section];
    else roadmap.sections.push(section);
    this.save(roadmap);
    return of(structuredClone(section));
  }

  updateSection(courseCohortId: string, sectionId: string, dto: NewSection): Observable<Section> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section)
      return throwError(() => new RoadmapApiError(`No existe la unidad ${sectionId}`, 404));
    section.name = dto.name.trim();
    section.xpThreshold = Math.max(0, Math.trunc(dto.xpThreshold));
    section.biome = dto.biome;
    this.save(roadmap);
    return of(structuredClone(section));
  }

  updateSectionVisibility(
    courseCohortId: string,
    sectionId: string,
    isVisible: boolean,
  ): Observable<Section> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section)
      return throwError(() => new RoadmapApiError(`No existe la unidad ${sectionId}`, 404));
    section.visible = isVisible;
    this.save(roadmap);
    return of(structuredClone(section));
  }

  removeSection(courseCohortId: string, sectionId: string): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return of(void 0);
    // Cascading removal: also the connections touching its nodes (RF-NFR-01, 400/404 of the
    // openapi for sections — here it is reflected as graph cleanup in the mock).
    const removed = this.section(roadmap, sectionId);
    const nodeIds = new Set(
      withSubsections(removed ? [removed] : []).flatMap(section =>
        section.activities.map(activity => activity.id),
      ),
    );
    // A zone (HU-58) leaves the section that holds it, at any depth; a unit leaves the roadmap
    const parent = removed?.parentSectionId
      ? this.section(roadmap, removed.parentSectionId)
      : undefined;
    if (parent) parent.subsections = (parent.subsections ?? []).filter(z => z.id !== sectionId);
    else roadmap.sections = roadmap.sections.filter(u => u.id !== sectionId);
    roadmap.connections = roadmap.connections.filter(
      c => !nodeIds.has(c.nodeOriginId) && !nodeIds.has(c.nodeDestinationId),
    );
    this.save(roadmap);
    return of(void 0);
  }

  moveSection(
    courseCohortId: string,
    sectionId: string,
    direction: 'up' | 'down',
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return of(void 0);
    const section = this.section(roadmap, sectionId);
    const arr = section?.parentSectionId
      ? (this.section(roadmap, section.parentSectionId)?.subsections ?? [])
      : roadmap.sections;
    const i = arr.findIndex(u => u.id === sectionId);
    const j = direction === 'up' ? i - 1 : i + 1;
    if (i < 0 || j < 0 || j >= arr.length) return of(void 0);
    [arr[i], arr[j]] = [arr[j], arr[i]];
    arr.forEach((u, idx) => (u.order = idx + 1));
    this.save(roadmap);
    return of(void 0);
  }

  reorderSections(courseCohortId: string, orderedIds: string[]): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return of(void 0);
    const first = this.section(roadmap, orderedIds[0]);
    const siblings = first?.parentSectionId
      ? (this.section(roadmap, first.parentSectionId)?.subsections ?? [])
      : roadmap.sections;
    if (
      first?.parentSectionId &&
      (orderedIds.length !== siblings.length ||
        new Set(orderedIds).size !== orderedIds.length ||
        orderedIds.some(id => !siblings.some(section => section.id === id)))
    ) {
      return throwError(() => new RoadmapApiError('Invalid siblings', 400));
    }
    const idMap = new Map(orderedIds.map((id, index) => [id, index + 1]));
    for (const section of siblings) {
      const order = idMap.get(section.id);
      if (order !== undefined) {
        section.order = order;
      }
    }
    siblings.sort((a, b) => a.order - b.order);
    this.save(roadmap);
    return of(void 0);
  }

  addActivity(
    courseCohortId: string,
    sectionId: string,
    dto: NewActivity,
    sortOrder?: number,
    rule?: RuleGroup,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section)
      return throwError(() => new RoadmapApiError(`No existe la unidad ${sectionId}`, 404));
    const orders = section.activities.map((a, i) => sortOrderOf(a, i));
    const order = sortOrder ?? (orders.length ? Math.max(...orders) + 1 : 1);
    const index = section.activities.findIndex((a, i) => sortOrderOf(a, i) >= order);
    const at = index < 0 ? section.activities.length : index;
    const activity: Activity = {
      // The random suffix keeps two nodes created in the same millisecond apart: the mock must not
      // reuse ids the way a real backend never would.
      id: `${sectionId}-a${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`,
      ...this.normalize(dto),
      ...positionDefault(at),
      sortOrder: order,
      ...(rule ? { prerequisiteMode: rule.op } : {}),
    };
    section.activities.splice(at, 0, activity);
    // Keep the mock's order contiguous, like a renumbered backend.
    section.activities.forEach((a, i) => (a.sortOrder = i + 1));
    this.save(roadmap);
    if (!rule || (rule.operands.length === 0 && rule.minXp === undefined)) {
      return of({ ...structuredClone(activity), sectionId });
    }
    // Like the backend, the rule of the create is saved with the node: refused, no node either.
    return this.updateRuleTree(courseCohortId, activity.id, rule).pipe(
      map(() => {
        const saved = this.node(this.roadmapOf(courseCohortId) ?? roadmap, activity.id) ?? activity;
        return { ...structuredClone(saved), sectionId };
      }),
      catchError((error: unknown) => {
        const current = this.roadmapOf(courseCohortId);
        const unit = current && this.section(current, sectionId);
        if (current && unit) {
          unit.activities = unit.activities.filter(a => a.id !== activity.id);
          this.save(current);
        }
        return throwError(() => error);
      }),
    );
  }

  updateActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    dto: NewActivity,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    const activity = section?.activities.find(a => a.id === activityId);
    if (!roadmap || !section || !activity)
      return throwError(() => new RoadmapApiError(`No existe la actividad ${activityId}`, 404));
    Object.assign(activity, { id: activity.id, ...this.normalize(dto, activity) });
    this.save(roadmap);
    return of(structuredClone(activity));
  }

  updateBoundaryText(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    text: BoundaryText,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    const activity = section?.activities.find(a => a.id === activityId && a.boundary);
    if (!roadmap || !activity)
      return throwError(() => new RoadmapApiError(`Node ${activityId} not found`, 404));
    activity.name = text.name;
    activity.description = text.description || undefined;
    this.save(roadmap);
    return of(structuredClone(activity));
  }

  restoreBoundaries(courseCohortId: string, sectionId: string): Observable<Activity[]> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section)
      return throwError(() => new RoadmapApiError(`Section ${sectionId} not found`, 404));
    // The same default names the backend gives a restored start and end (BoundaryNodeService): they
    // are data of the course, not copy of the screen, so they are not translated.
    const defaults: Record<NodeBoundary, string> = { start: 'Bienvenidos', end: 'Felicitaciones' };
    const created = (['start', 'end'] as const)
      .filter(boundary => !section.activities.some(activity => activity.boundary === boundary))
      .map((boundary): Activity => ({
        id: `${sectionId}-${boundary}-${Date.now().toString(36)}`,
        name: defaults[boundary],
        boundary,
        isMandatory: false,
        positionX: 0,
        positionY: 0,
        sortOrder: 0,
      }));
    const start = created.find(activity => activity.boundary === 'start');
    const end = created.find(activity => activity.boundary === 'end');
    section.activities = [...(start ? [start] : []), ...section.activities, ...(end ? [end] : [])];
    this.save(roadmap);
    return of(structuredClone(created));
  }

  removeActivity(courseCohortId: string, sectionId: string, activityId: string): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (roadmap && section) {
      section.activities = section.activities.filter(a => a.id !== activityId);
      // Logical removal of the node → also the connections touching it (mirrors DELETE /nodos/{id}).
      roadmap.connections = roadmap.connections.filter(
        c => c.nodeOriginId !== activityId && c.nodeDestinationId !== activityId,
      );
      // The nodes whose combined rule required it lose that leaf (and the groups it empties).
      for (const other of withSubsections(roadmap.sections).flatMap(s => s.activities)) {
        if (!other.rule || !ruleLeaves(other.rule).includes(activityId)) continue;
        const pruned = withoutElement(other.rule, activityId);
        if (needsRuleTree(pruned)) other.rule = pruned;
        else delete other.rule;
      }
      this.save(roadmap);
    }
    return of(void 0);
  }

  moveActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    direction: 'up' | 'down',
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section) return of(void 0);
    const i = section.activities.findIndex(a => a.id === activityId);
    const j = direction === 'up' ? i - 1 : i + 1;
    if (i < 0 || j < 0 || j >= section.activities.length) return of(void 0);
    const arr = section.activities;
    [arr[i], arr[j]] = [arr[j], arr[i]];
    arr.forEach((activity, index) => (activity.sortOrder = index + 1));
    this.save(roadmap);
    return of(void 0);
  }

  /**
   * Marks a node available or not (T-41.3, mirror of PATCH /nodes/{nodeId}/availability).
   */
  override updateAvailability(
    courseCohortId: string,
    nodeId: string,
    available: boolean,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const activity = roadmap && this.node(roadmap, nodeId);
    if (!roadmap || !activity)
      return throwError(() => new RoadmapApiError(`No existe la actividad ${nodeId}`, 404));
    activity.available = available;
    this.save(roadmap);
    return of(structuredClone(activity));
  }

  /** Turns the platform AI on or off for one node (mirror of PATCH /nodes/{nodeId}/ai). */
  override updateAiUsage(
    courseCohortId: string,
    nodeId: string,
    usesAi: boolean | null,
    mode?: NodeAiMode,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const activity = roadmap && this.node(roadmap, nodeId);
    if (!roadmap || !activity)
      return throwError(() => new RoadmapApiError(`No existe la actividad ${nodeId}`, 404));
    // `null` gives the decision back to the challenge: the node keeps no override at all.
    if (usesAi === null) delete activity.usesAi;
    else activity.usesAi = usesAi;
    delete activity.aiMode;
    delete activity.agentLevel;
    if (usesAi && mode?.aiMode) {
      activity.aiMode = mode.aiMode;
      if (mode.aiMode === 'AGENT' && mode.agentLevel) activity.agentLevel = mode.agentLevel;
    }
    this.save(roadmap);
    return of(structuredClone(activity));
  }

  override updateItemEffects(
    courseCohortId: string,
    nodeId: string,
    effects: readonly ItemEffect[] | null,
  ): Observable<Activity> {
    const roadmap = this.roadmapOf(courseCohortId);
    const activity = roadmap && this.node(roadmap, nodeId);
    if (!roadmap || !activity)
      return throwError(() => new RoadmapApiError(`No existe la actividad ${nodeId}`, 404));
    if (effects === null) delete activity.allowedItemEffects;
    else activity.allowedItemEffects = [...effects];
    this.save(roadmap);
    return of(structuredClone(activity));
  }

  /**
   * Mock of the Courses material (HU-04, T-04.3): every unit offers two sample files, with ids
   * derived from the unit so a linked node keeps pointing at the same one after a refresh.
   */
  override listSectionMaterials(
    _courseCohortId: string,
    sections: MaterialSection[],
  ): Observable<Record<string, SectionMaterials>> {
    const bySection: Record<string, SectionMaterials> = {};
    for (const section of sections) {
      bySection[section.id] = {
        matched: true,
        materials: [
          { contentId: `mat-${section.id}-1`, title: `Guía de lectura — ${section.name}` },
          { contentId: `mat-${section.id}-2`, title: `Apunte teórico — ${section.name}` },
        ],
      };
    }
    return of(bySection);
  }

  reorderActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    targetActivityId: string,
    before: boolean,
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section) return of(void 0);
    const from = section.activities.findIndex(a => a.id === activityId);
    if (from < 0) return of(void 0);
    const [activity] = section.activities.splice(from, 1);
    const targetIndex = section.activities.findIndex(a => a.id === targetActivityId);
    if (targetIndex < 0) {
      section.activities.splice(from, 0, activity);
      return of(void 0);
    }
    section.activities.splice(before ? targetIndex : targetIndex + 1, 0, activity);
    section.activities.forEach((a, index) => (a.sortOrder = index + 1));
    this.save(roadmap);
    return of(void 0);
  }

  /** Exchanges the place of two siblings, keeping the rest of the unit where it is. */
  swapActivityOrder(
    courseCohortId: string,
    sectionId: string,
    firstActivityId: string,
    secondActivityId: string,
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section) return of(void 0);
    const first = section.activities.findIndex(a => a.id === firstActivityId);
    const second = section.activities.findIndex(a => a.id === secondActivityId);
    if (first < 0 || second < 0 || first === second) return of(void 0);
    // The two slots trade their node: the rest of the unit keeps its place.
    const swapped = section.activities[first];
    section.activities[first] = section.activities[second];
    section.activities[second] = swapped;
    section.activities.forEach((a, index) => (a.sortOrder = index + 1));
    this.save(roadmap);
    return of(void 0);
  }

  /**
   * Moves a node to another unit of the same roadmap — mirror of PATCH /nodes/{id}/section. The
   * node is appended at the end of the destination unit, as the backend does.
   */
  moveActivityToSection(
    courseCohortId: string,
    activityId: string,
    sectionId: string,
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) {
      return throwError(() => new RoadmapApiError(`El roadmap ${courseCohortId} no existe`, 404));
    }
    const target = this.section(roadmap, sectionId);
    if (!target) {
      return throwError(
        () => new RoadmapApiError(`La unidad ${sectionId} no existe en este roadmap`, 404),
      );
    }
    const origin = withSubsections(roadmap.sections).find(section =>
      section.activities.some(activity => activity.id === activityId),
    );
    if (!origin) {
      return throwError(() => new RoadmapApiError(`El nodo ${activityId} no existe`, 404));
    }
    if (origin.id === sectionId) return of(void 0);
    const index = origin.activities.findIndex(activity => activity.id === activityId);
    const [moved] = origin.activities.splice(index, 1);
    origin.activities.forEach((a, position) => (a.sortOrder = position + 1));
    target.activities.push(moved);
    target.activities.forEach((a, position) => (a.sortOrder = position + 1));
    this.save(roadmap);
    return of(void 0);
  }

  moveNode(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    x: number,
    y: number,
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const activity =
      roadmap && this.section(roadmap, sectionId)?.activities.find(a => a.id === activityId);
    if (!roadmap || !activity)
      return throwError(() => new RoadmapApiError(`Node ${activityId} not found`, 404));
    activity.positionX = x;
    activity.positionY = y;
    this.save(roadmap);
    return of(void 0);
  }

  addConnection(
    courseCohortId: string,
    nodeOriginId: string,
    nodeDestinationId: string,
  ): Observable<Connection> {
    if (nodeOriginId === nodeDestinationId) {
      return throwError(
        () => new RoadmapApiError('Un nodo no puede ser prerequisito de sí mismo', 400),
      );
    }
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap || !this.node(roadmap, nodeOriginId) || !this.node(roadmap, nodeDestinationId)) {
      return throwError(() => new RoadmapApiError('El nodo no existe en este roadmap', 404));
    }
    if (this.hasCombinedRule(roadmap, nodeDestinationId)) {
      return throwError(
        () =>
          new RoadmapApiError(
            'El nodo tiene reglas combinadas: editalas desde el editor de reglas',
            409,
          ),
      );
    }
    const alreadyExists = roadmap.connections.some(
      c => c.nodeOriginId === nodeOriginId && c.nodeDestinationId === nodeDestinationId,
    );
    if (alreadyExists) {
      return throwError(() => new RoadmapApiError('Ya existe esa conexión', 409));
    }
    if (this.reaches(roadmap.connections, nodeDestinationId, nodeOriginId)) {
      return throwError(
        () => new RoadmapApiError('Esa conexión cerraría un ciclo de prerequisitos', 400),
      );
    }
    const connection: Connection = {
      id: `cx-${Date.now().toString(36)}`,
      nodeOriginId,
      nodeDestinationId,
    };
    roadmap.connections.push(connection);
    this.save(roadmap);
    return of(structuredClone(connection));
  }

  removeConnection(courseCohortId: string, connectionId: string): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return of(void 0);
    const removed = roadmap.connections.find(c => c.id === connectionId);
    if (removed && this.hasCombinedRule(roadmap, removed.nodeDestinationId)) {
      return throwError(
        () =>
          new RoadmapApiError(
            'El nodo tiene reglas combinadas: editalas desde el editor de reglas',
            409,
          ),
      );
    }
    roadmap.connections = roadmap.connections.filter(c => c.id !== connectionId);
    this.save(roadmap);
    return of(void 0);
  }

  /**
   * Typed relation between two nodes or two units (HU-65) — mirror of
   * POST /roadmaps/{roadmapId}/relations: only the four informative types, the two endpoints must
   * belong to the roadmap and be of the same level, and the same typed relation is not repeated.
   * `requires` is not created here: it is a node or unit rule.
   */
  addRelation(courseCohortId: string, relation: NewTypedRelation): Observable<RoadmapRelation> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) {
      return throwError(() => new RoadmapApiError(`El roadmap ${courseCohortId} no existe`, 404));
    }
    if (!CATALOG_TO_WIRE_RELATION[relation.relationType]) {
      return throwError(
        () =>
          new RoadmapApiError(`Tipo de relación fuera del catálogo: ${relation.relationType}`, 400),
      );
    }
    if (relation.relationType === 'REQUIRES') {
      return throwError(
        () =>
          new RoadmapApiError(
            'Los requires se editan desde las reglas del nodo o de la unidad',
            400,
          ),
      );
    }
    if (relation.sourceId === relation.targetId) {
      return throwError(
        () => new RoadmapApiError('Una relación no puede unir una pieza consigo misma', 400),
      );
    }
    const source = this.pieceOf(roadmap, relation.sourceId);
    const target = this.pieceOf(roadmap, relation.targetId);
    if (!source || !target || source !== target) {
      return throwError(
        () => new RoadmapApiError('Los extremos de la relación no son válidos', 400),
      );
    }
    const relations = roadmap.relations ?? [];
    const duplicate = relations.some(
      existing =>
        existing.sourceId === relation.sourceId &&
        existing.targetId === relation.targetId &&
        existing.relationType === relation.relationType,
    );
    if (duplicate) {
      return throwError(() => new RoadmapApiError('Ya existe esa relación', 409));
    }
    const created: RoadmapRelation = {
      id: `rel-${Date.now().toString(36)}`,
      sourceId: relation.sourceId,
      targetId: relation.targetId,
      relationType: relation.relationType,
      label: relation.label ?? null,
      visible: true,
      affectsUnlock: false,
    };
    roadmap.relations = [...relations, created];
    this.save(roadmap);
    return of(structuredClone(created));
  }

  /**
   * Changes the type, own label or visibility of a typed relation — mirror of
   * PATCH /roadmaps/{id}/relations/{relationId}. `requires` is a rule, so it is never edited here.
   */
  updateRelation(
    courseCohortId: string,
    relationId: string,
    patch: RelationPatch,
  ): Observable<RoadmapRelation> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) {
      return throwError(() => new RoadmapApiError(`El roadmap ${courseCohortId} no existe`, 404));
    }
    const relations = roadmap.relations ?? [];
    const current = relations.find(relation => relation.id === relationId);
    if (!current) {
      return throwError(() => new RoadmapApiError(`La relación ${relationId} no existe`, 404));
    }
    if (patch.relationType === 'REQUIRES') {
      return throwError(
        () =>
          new RoadmapApiError(
            'Los requires se editan desde las reglas del nodo o de la unidad',
            400,
          ),
      );
    }
    const updated: RoadmapRelation = {
      ...current,
      ...(patch.relationType ? { relationType: patch.relationType } : {}),
      ...(patch.label === undefined ? {} : { label: patch.label }),
      ...(patch.visible === undefined ? {} : { visible: patch.visible }),
    };
    roadmap.relations = relations.map(relation =>
      relation.id === relationId ? updated : relation,
    );
    this.save(roadmap);
    return of(structuredClone(updated));
  }

  /** Logical removal of a typed relation — mirror of DELETE /roadmaps/{id}/relations/{relationId}. */
  removeRelation(courseCohortId: string, relationId: string): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return of(void 0);
    const known = (roadmap.relations ?? []).some(relation => relation.id === relationId);
    if (!known) {
      return throwError(() => new RoadmapApiError(`La relación ${relationId} no existe`, 404));
    }
    roadmap.relations = (roadmap.relations ?? []).filter(relation => relation.id !== relationId);
    this.save(roadmap);
    return of(void 0);
  }

  /** The in-memory roadmap keeps no edit log. */
  getNodeEditLog(_nodeId: string): Observable<NodeEditLogEntry[]> {
    return of([]);
  }

  /** The in-memory roadmap keeps no hidden types: the call is accepted and changes nothing. */
  setHiddenRelationTypes(
    _courseCohortId: string,
    _types: readonly CatalogRelationType[],
  ): Observable<void> {
    return of(void 0);
  }

  /**
   * Mirrors the backend's `GraphService.updateRules`: validates every prerequisite first (same
   * roadmap → 400 `node.prerequisite-invalid`; no cycle → 409 `node.prerequisite-cycle`) and only
   * then saves the mode and leaves exactly the requested prerequisites. Kept edges keep their id.
   */
  updateRules(
    courseCohortId: string,
    nodeId: string,
    mode: PrerequisiteMode,
    prerequisiteNodeIds: string[],
  ): Observable<NodeRules> {
    return this.applyRules(courseCohortId, nodeId, mode, prerequisiteNodeIds);
  }

  /**
   * Mirrors `PATCH /nodes/{nodeId}/rules` with `{ rule }` (HU-59): the same checks as the flat
   * form on every leaf, plus the tree ones (400 `empty group`, a node twice in one group, too
   * deep). The tree is kept on the node; the edges of the graph are its leaves.
   */
  updateRuleTree(courseCohortId: string, nodeId: string, rule: RuleGroup): Observable<NodeRules> {
    const issue = validateRule(rule)[0];
    if (issue) {
      return throwError(
        () => new RoadmapApiError(`La regla del nodo ${nodeId} no es válida: ${issue.code}.`, 400),
      );
    }
    return this.applyRules(courseCohortId, nodeId, rule.op, ruleLeaves(rule), rule);
  }

  /** Shared by the flat and the tree form: validates every leaf, then replaces the rules. */
  private applyRules(
    courseCohortId: string,
    nodeId: string,
    mode: PrerequisiteMode,
    prerequisiteNodeIds: string[],
    rule?: RuleGroup,
  ): Observable<NodeRules> {
    const roadmap = this.roadmapOf(courseCohortId);
    const node = roadmap && this.node(roadmap, nodeId);
    if (!roadmap || !node) {
      return throwError(() => new RoadmapApiError(`No existe el nodo ${nodeId}`, 404));
    }
    const wanted = [...new Set(prerequisiteNodeIds)];
    const invalid = wanted.find(id => !this.node(roadmap, id));
    if (invalid) {
      return throwError(
        () =>
          new RoadmapApiError(
            `El nodo ${invalid} no existe en el curso del nodo ${nodeId}, por lo que no puede ser su prerrequisito.`,
            400,
          ),
      );
    }
    // Edges that stay untouched: every one that does not point to this node.
    const others = roadmap.connections.filter(c => c.nodeDestinationId !== nodeId);
    const cyclic = wanted.find(id => id === nodeId || this.reaches(others, nodeId, id));
    if (cyclic) {
      return throwError(
        () =>
          new RoadmapApiError(
            `El nodo ${cyclic} no puede ser prerrequisito del nodo ${nodeId}: cerraría un ciclo en el grafo.`,
            409,
          ),
      );
    }
    const current = new Map(
      roadmap.connections
        .filter(c => c.nodeDestinationId === nodeId)
        .map(c => [c.nodeOriginId, c] as const),
    );
    const stamp = Date.now().toString(36);
    roadmap.connections = [
      ...others,
      ...wanted.map(
        (id, i) =>
          current.get(id) ?? {
            id: `cx-${stamp}-${i}`,
            nodeOriginId: id,
            nodeDestinationId: nodeId,
          },
      ),
    ];
    node.prerequisiteMode = mode;
    // Only a nested rule is kept as a tree: a flat one is already the mode + the edges.
    if (rule && needsRuleTree(rule)) node.rule = structuredClone(rule);
    else delete node.rule;
    this.save(roadmap);
    return of({
      nodeId,
      mode,
      prerequisiteNodeIds: wanted,
      ...(node.rule ? { rule: structuredClone(node.rule) } : {}),
    });
  }

  /** Whether the node has a rule with groups, which a flat edge edit would flatten. */
  private hasCombinedRule(roadmap: Roadmap, nodeId: string): boolean {
    const rule = this.node(roadmap, nodeId)?.rule;
    return !!rule && needsRuleTree(rule);
  }

  /**
   * Mirrors the agreed `PATCH /sections/{sectionId}/rules`: every required unit must be another
   * unit of the same roadmap (400) and the rule cannot close a cycle between units (409).
   */
  updateSectionRules(
    courseCohortId: string,
    sectionId: string,
    mode: PrerequisiteMode,
    prerequisiteSectionIds: string[],
  ): Observable<void> {
    return this.applySectionRules(courseCohortId, sectionId, mode, prerequisiteSectionIds);
  }

  /**
   * Mirrors `PATCH /sections/{sectionId}/rules` with `{ rule }` (HU-58): the same checks as the
   * flat form on every unit, plus 400 for a `minXp` that is not a whole number of zero or more.
   * The tree is kept on the unit only when it says more than mode + units (a minimum XP).
   */
  updateSectionRuleTree(
    courseCohortId: string,
    sectionId: string,
    rule: RuleGroup,
  ): Observable<void> {
    const issue = validateRule(rule)[0];
    if (issue) {
      return throwError(
        () =>
          new RoadmapApiError(
            `La regla de la unidad ${sectionId} no es válida: ${issue.code}.`,
            400,
          ),
      );
    }
    return this.applySectionRules(courseCohortId, sectionId, rule.op, ruleLeaves(rule), rule);
  }

  /** Shared by the flat and the tree form: validates every unit, then replaces the rules. */
  private applySectionRules(
    courseCohortId: string,
    sectionId: string,
    mode: PrerequisiteMode,
    prerequisiteSectionIds: string[],
    rule?: RuleGroup,
  ): Observable<void> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section) {
      return throwError(() => new RoadmapApiError(`No existe la unidad ${sectionId}`, 404));
    }
    const wanted = [...new Set(prerequisiteSectionIds)];
    const invalid = wanted.find(id => id === sectionId || !this.section(roadmap, id));
    if (invalid) {
      return throwError(
        () =>
          new RoadmapApiError(
            `La unidad ${invalid} no puede ser requisito de la unidad ${sectionId}.`,
            400,
          ),
      );
    }
    const requires = (from: string, target: string, seen = new Set<string>()): boolean => {
      if (from === target) return true;
      if (seen.has(from)) return false;
      seen.add(from);
      const unit = this.section(roadmap, from);
      return (unit?.prerequisiteSectionIds ?? []).some(next => requires(next, target, seen));
    };
    const cyclic = wanted.find(id => requires(id, sectionId));
    if (cyclic) {
      return throwError(
        () =>
          new RoadmapApiError(
            `La unidad ${cyclic} no puede ser requisito de la unidad ${sectionId}: cerraría un ciclo.`,
            409,
          ),
      );
    }
    section.prerequisiteMode = mode;
    section.prerequisiteSectionIds = wanted;
    if (rule && needsRuleTree(rule)) section.rule = structuredClone(rule);
    else delete section.rule;
    this.save(roadmap);
    return of(void 0);
  }

  private readonly subjectProgress = new BehaviorSubject<Progress>(this.loadProgress('stu-01'));

  getProgress(studentId: string, courseCohortId: string): Observable<Progress> {
    if (studentId === 'stu-01') {
      return this.subjectProgress.pipe(map(p => this.withBlockReasons(courseCohortId, p)));
    }
    return of(this.withBlockReasons(courseCohortId, structuredClone(this.loadProgress(studentId))));
  }

  // 'stu-01' is the logged-in student in this adapter (the one whose progress is live).
  getMyLevel(courseCohortId: string): Observable<StudentLevel> {
    return this.getProgress('stu-01', courseCohortId).pipe(
      map(progress => levelFromCurve(progress.xpTotal)),
    );
  }

  /**
   * Adds the HU-14 `blockReason` to every locked node, like the backend does on the fly, and what is
   * left of the node's rule when that is the reason (T-59.5). It is not persisted: it depends on the
   * roadmap's current rules, so it is derived on each read.
   */
  private withBlockReasons(courseCohortId: string, progress: Progress): Progress {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) return progress;
    const completed = new Set(
      progress.nodes.filter(node => node.status === 'completed').map(node => node.nodeId),
    );
    const nodes = progress.nodes.map(node => {
      const section = withSubsections(roadmap.sections).find(s =>
        s.activities.some(a => a.id === node.nodeId),
      );
      const activity = section?.activities.find(a => a.id === node.nodeId);
      if (!section || !activity) return node;
      // The mock has no Accounting projection: no lives left stands for a pending recovery.
      const completionCountable = isCountableStudentActivity(
        activity,
        progress.recoveryPending ?? progress.currentLives === 0,
      );
      if (node.status !== 'locked') return { ...node, completionCountable };
      const blockReason = blockReasonOf(roadmap, activity, progress);
      const missing =
        blockReason === 'prerequisite_pending' && activity.rule
          ? missingRuleOf(activity.rule, id => completed.has(id), progress.xpTotal)
          : null;
      return { ...node, completionCountable, blockReason, ...(missing ? { missing } : {}) };
    });
    return { ...progress, nodes };
  }

  registerProgress(
    studentId: string,
    _courseCohortId: string,
    earnedXp: number,
    nodeId?: string,
    lives?: number,
  ): Observable<Progress> {
    const p = this.loadProgress(studentId);
    p.xpTotal += Math.max(0, earnedXp);
    if (typeof lives === 'number' && Number.isFinite(lives)) {
      // This is an authoritative balance, not a place to enforce an invented course maximum.
      p.currentLives = Math.max(0, Math.trunc(lives));
    }
    if (nodeId) {
      const n = p.nodes.find(item => item.nodeId === nodeId);
      if (n) {
        n.status = 'completed';
      } else {
        p.nodes.push({ nodeId, status: 'completed' });
      }
    }
    this.saveProgress(studentId, p);
    if (studentId === 'stu-01') {
      this.subjectProgress.next(structuredClone(p));
    }
    return of(structuredClone(p));
  }

  /**
   * HU-05 over the mock. The backend takes the student from the token; here the session student
   * is `DEMO_STUDENT_ID`, the same one `RoadmapStore.markContentRead` writes readings for.
   * Same visibility rule as the backend: a node the teacher disabled or that is still locked
   * for the student only reveals that it exists.
   */
  getNodeDetail(courseCohortId: string, nodeId: string): Observable<NodeDetail> {
    const roadmap = this.roadmapOf(courseCohortId);
    const activity = roadmap ? this.node(roadmap, nodeId) : undefined;
    if (!activity) {
      // Like the backend: a node of another course is a permission error, not a missing one.
      const inOtherCourse = [COURSE_SEED_ID, ...this.storedCourseIds()]
        .filter(id => id !== courseCohortId)
        .some(id => {
          const other = this.roadmapOf(id);
          return other !== undefined && this.node(other, nodeId) !== undefined;
        });
      return inOtherCourse
        ? throwError(() => new RoadmapApiError('El nodo no pertenece al curso', 403))
        : throwError(() => new RoadmapApiError('No existe el nodo', 404));
    }
    if (activity.type !== 'theory') {
      return throwError(() => new RoadmapApiError('El nodo no es contenido teórico', 409));
    }
    const p = this.loadProgress(DEMO_STUDENT_ID);
    const status = p.nodes.find(item => item.nodeId === nodeId)?.status;
    if (activity.available === false || status === 'locked') {
      return of({ id: nodeId, status: 'locked' });
    }
    const detail: UnlockedNodeDetail = {
      id: nodeId,
      status: 'unlocked',
      title: activity.name,
      type: activity.type,
      isMandatory: activity.isMandatory,
      readByMe: (p.readingsContent ?? []).some(reading => reading.nodeId === nodeId),
    };
    // Like the backend, the material is optional: only a node with an example link has one.
    const material = this.exampleMaterialOf(activity);
    if (material) detail.material = material;
    return of(detail);
  }

  /**
   * Mock of the `material` block (T-42.3): the example link of the seed, served as a published
   * material that never expires. A video link reads as `LINK`; any other as `FILE`.
   */
  private exampleMaterialOf(activity: Activity): NodeMaterial | undefined {
    if (!activity.resourceUrl) return undefined;
    return {
      contentId: `mock-content-${activity.id}`,
      status: 'published',
      title: activity.name,
      type: activity.resourceType === 'video' ? 'LINK' : 'FILE',
      accessUrl: activity.resourceUrl,
      accessUrlExpiresAt: '2099-12-31T23:59:59Z',
    };
  }

  getUnitMaterials(courseCohortId: string): Observable<CourseMaterials> {
    if (!this.roadmapOf(courseCohortId)) {
      return throwError(
        () => new RoadmapApiError(`No hay roadmap mock para ${courseCohortId}`, 404),
      );
    }
    // Fixed example that covers the four statuses, so any view of the unit material can be developed without a backend.
    const expires = '2099-12-31T23:59:59Z';
    return of({
      courseCohortId,
      units: [
        {
          sectionId: 'mock-unit-1',
          name: 'Unidad 1',
          materials: [
            {
              nodeId: 'mock-node-1',
              contentId: 'mock-content-1',
              status: 'published',
              title: 'Guía de la unidad',
              type: 'FILE',
              accessUrl: '/mock/materials/mock-content-1',
              accessUrlExpiresAt: expires,
            },
            {
              nodeId: 'mock-node-2',
              contentId: 'mock-content-2',
              status: 'published',
              title: 'Repositorio de práctica',
              type: 'GITHUB_REPO',
              accessUrl: '/mock/materials/mock-content-2',
              accessUrlExpiresAt: expires,
            },
            {
              nodeId: 'mock-node-3',
              contentId: 'mock-content-3',
              status: 'draft',
              title: 'Apunte de repaso',
              type: 'LINK',
            },
          ],
        },
        {
          sectionId: 'mock-unit-2',
          name: 'Unidad 2',
          materials: [
            { nodeId: 'mock-node-4', contentId: 'mock-content-4', status: 'not-available' },
            { nodeId: 'mock-node-5', contentId: 'mock-content-5', status: 'locked' },
          ],
        },
      ],
    } satisfies CourseMaterials);
  }

  markContentRead(studentId: string, courseCohortId: string, nodeId: string): Observable<Progress> {
    const roadmap = this.roadmapOf(courseCohortId);
    if (!roadmap) {
      return throwError(() => new RoadmapApiError('No existe el curso', 404));
    }
    const activity = this.node(roadmap, nodeId);
    if (activity?.type !== 'theory') {
      return throwError(() => new RoadmapApiError('El nodo no es contenido teórico', 400));
    }
    const p = this.loadProgress(studentId);
    const status = p.nodes.find(item => item.nodeId === nodeId)?.status;
    if (status === 'locked') {
      return throwError(() => new RoadmapApiError('La unidad todavía no está desbloqueada', 403));
    }
    p.readingsContent ??= [];
    if (!p.readingsContent.some(reading => reading.nodeId === nodeId)) {
      p.readingsContent.push({ nodeId, registeredIn: new Date().toISOString() });
    }
    const nodeProgress = p.nodes.find(item => item.nodeId === nodeId);
    if (nodeProgress) nodeProgress.status = 'completed';
    else p.nodes.push({ nodeId, status: 'completed' });
    this.saveProgress(studentId, p);
    if (studentId === 'stu-01') this.subjectProgress.next(structuredClone(p));
    return of(structuredClone(p));
  }

  getSectionReadingProgress(
    studentId: string,
    courseCohortId: string,
    sectionId: string,
  ): Observable<SectionReadingProgress> {
    const roadmap = this.roadmapOf(courseCohortId);
    const section = roadmap && this.section(roadmap, sectionId);
    if (!roadmap || !section) {
      return throwError(() => new RoadmapApiError(`No existe la unidad ${sectionId}`, 404));
    }
    const mandatoryIds = section.activities
      .filter(a => a.type === 'theory' && a.isMandatory)
      .map(a => a.id);
    if (mandatoryIds.length === 0) {
      return of({ sectionId, mandatoryTotal: 0, readCount: 0, complete: true });
    }
    const readings = this.loadProgress(studentId).readingsContent ?? [];
    const readCount = mandatoryIds.filter(id =>
      readings.some(reading => reading.nodeId === id),
    ).length;
    return of({
      sectionId,
      mandatoryTotal: mandatoryIds.length,
      readCount,
      complete: readCount >= mandatoryIds.length,
    });
  }

  getStudents(_courseCohortId: string): Observable<Student[]> {
    return of(structuredClone(this.students));
  }

  /** Roadmap of a course from memory, or from localStorage the first time; undefined if none. */
  private roadmapOf(courseCohortId: string): Roadmap | undefined {
    const cached = this.roadmaps.get(courseCohortId);
    if (cached) return cached;
    const loaded = this.load(courseCohortId);
    if (loaded) this.roadmaps.set(courseCohortId, loaded);
    return loaded;
  }

  private create(courseCohortId: string, name?: string): Roadmap {
    // Placeholder name when none is given: in production the name comes from Courses (Topic 02).
    const roadmap: Roadmap = {
      courseCohortId,
      name: name?.trim() ? name.trim() : `Curso ${courseCohortId}`,
      sections: [],
      connections: [],
    };
    this.roadmaps.set(courseCohortId, roadmap);
    return roadmap;
  }

  /** A unit or one of its subsections (HU-58), like the backend's /sections/{id} routes. */
  private section(roadmap: Roadmap, sectionId: string): Section | undefined {
    return withSubsections(roadmap.sections).find(u => u.id === sectionId);
  }

  /** Level of a piece of the roadmap — node or unit — or null when it belongs to another roadmap. */
  private pieceOf(roadmap: Roadmap, pieceId: string): 'node' | 'section' | null {
    if (this.section(roadmap, pieceId)) return 'section';
    if (this.node(roadmap, pieceId)) return 'node';
    return null;
  }

  /**
   * Keeps only the fields that correspond to the type: any challenge (theoretical, practical or
   * boss) carries difficulty and a `challengeId` (stub — in production the Challenge
   * Engine references it, T03); 'milestone' and 'theory' do not, because they are not evaluated. 'theory' instead carries
   * `resourceUrl`/`resourceType` (external link to the material). The description is free for
   * any type — if the teacher leaves it empty, the student's map uses
   * `defaultDescription()`.
   */
  private normalize(
    dto: NewActivity,
    previous?: Activity,
  ): Omit<Activity, 'id' | 'positionX' | 'positionY'> {
    const isTheory = dto.type === 'theory';
    const isChallenge = dto.type !== 'milestone' && !isTheory;
    // The full PUT replaces the node: a side the edit does not carry is cleared. A PATCH keeps
    // whatever the edit does not mention, like the HTTP adapter.
    const replace = dto.replaceBoundaries === true;
    const creating = previous === undefined;
    const kept = <T>(next: T | undefined, current: T | undefined): T | undefined =>
      next ?? (replace ? undefined : current);
    return {
      name: dto.name.trim(),
      type: dto.type,
      isMandatory: dto.isMandatory,
      allowedRetries: isChallenge
        ? kept(dto.allowedRetries ?? undefined, previous?.allowedRetries)
        : undefined,
      challengeId: isChallenge
        ? (dto.challengeId ??
          (creating
            ? `desafio-ext-${Date.now().toString(36)}`
            : replace
              ? undefined
              : previous?.challengeId))
        : undefined,
      description:
        dto.description !== undefined
          ? dto.description.trim() || undefined
          : replace
            ? undefined
            : previous?.description,
      difficulty: isChallenge
        ? (dto.difficulty ?? (replace ? undefined : creating ? 'easy' : previous?.difficulty))
        : undefined,
      resourceUrl: isTheory
        ? dto.resourceUrl !== undefined
          ? dto.resourceUrl.trim()
            ? dto.resourceUrl.trim()
            : undefined
          : kept(undefined, previous?.resourceUrl)
        : undefined,
      resourceType: isTheory
        ? (dto.resourceType ?? (replace ? undefined : creating ? 'pdf' : previous?.resourceType))
        : undefined,
      livesPolicy: isChallenge ? (dto.livesPolicy ?? previous?.livesPolicy) : undefined,
      available: dto.available ?? previous?.available ?? true,
      iconKey: kept(dto.iconKey, previous?.iconKey),
      biome: dto.biome ?? previous?.biome,
      availableFrom: kept(dto.availableFrom, previous?.availableFrom),
      availableUntil: kept(dto.availableUntil, previous?.availableUntil),
      timeLimitMinutes: isChallenge
        ? kept(dto.timeLimitMinutes ?? undefined, previous?.timeLimitMinutes ?? undefined)
        : undefined,
      // These three travel on their own endpoints or are kept when absent, never cleared by the
      // full PUT: only their own update clears the override.
      usesAi: dto.usesAi !== undefined ? (dto.usesAi ?? undefined) : previous?.usesAi,
      aiMode: dto.usesAi !== undefined ? (dto.aiMode ?? undefined) : previous?.aiMode,
      agentLevel: dto.usesAi !== undefined ? (dto.agentLevel ?? undefined) : previous?.agentLevel,
      aiRoles:
        dto.aiRoles !== undefined
          ? (dto.aiRoles ?? undefined)
          : replace
            ? undefined
            : previous?.aiRoles,
      allowedItemEffects:
        dto.allowedItemEffects !== undefined
          ? dto.allowedItemEffects === null
            ? undefined
            : [...dto.allowedItemEffects]
          : previous?.allowedItemEffects,
      contentId: isTheory ? this.contentIdOf(dto, previous) : undefined,
    };
  }

  /** Linked material after an edit (HU-04): null unlinks, absent keeps the previous one. */
  private contentIdOf(dto: NewActivity, previous?: Activity): string | undefined {
    if (dto.contentId === undefined) return previous?.contentId;
    return dto.contentId ?? undefined;
  }

  private node(roadmap: Roadmap, activityId: string): Activity | undefined {
    for (const u of withSubsections(roadmap.sections)) {
      const a = u.activities.find(x => x.id === activityId);
      if (a) return a;
    }
    return undefined;
  }

  /**
   * Can `toId` be reached from `fromId` following `connections` (DFS)? Connecting origin→destination
   * closes a cycle exactly when destination already reaches origin — preventive feedback in the
   * front before the backend's rejection (`DetectorCiclos`), see the graphic editor prompt.
   */
  private reaches(connections: Connection[], fromId: string, toId: string): boolean {
    const visited = new Set<string>();
    const stack = [fromId];
    while (stack.length > 0) {
      const current = stack.pop()!;
      if (current === toId) return true;
      if (visited.has(current)) continue;
      visited.add(current);
      for (const c of connections) {
        if (c.nodeOriginId === current) stack.push(c.nodeDestinationId);
      }
    }
    return false;
  }

  /** Ids of the non-seed courses saved in localStorage (`${LS_KEY}:${courseCohortId}`). */
  private storedCourseIds(): string[] {
    const ids: string[] = [];
    try {
      for (let i = 0; i < localStorage.length; i++) {
        const key = localStorage.key(i);
        if (key?.startsWith(`${LS_KEY}:`)) ids.push(key.slice(LS_KEY.length + 1));
      }
    } catch {
      /* localStorage unavailable — only the courses in memory are known */
    }
    return [...new Set([...ids, ...this.roadmaps.keys()])];
  }

  /**
   * Reads a course's roadmap from localStorage. The seed course falls back to the seed (and
   * persists it); any other course without saved data has no roadmap yet (undefined).
   */
  private load(courseCohortId: string): Roadmap | undefined {
    try {
      const raw = localStorage.getItem(storageKey(courseCohortId));
      if (raw) return this.migrate(JSON.parse(raw) as Roadmap);
    } catch {
      /* localStorage unavailable or corrupt — fall back to the seed */
    }
    if (courseCohortId !== COURSE_SEED_ID) return this.roadmaps.get(courseCohortId);
    const seed = roadmapSeed();
    this.persist(seed);
    return seed;
  }

  /**
   * Compatibility with roadmaps saved before this editor: without `connections` and with
   * nodes without `positionX`/`positionY`. Assigns them the default grid and persists, so the
   * migration runs only once (checklist: "old nodes → non-overlapping default position").
   */
  private migrate(rm: Roadmap): Roadmap {
    rm.connections ??= [];
    // Typed relations (HU-65) arrived after this storage key: old roadmaps have none.
    rm.relations ??= [];
    let change = false;
    for (const u of withSubsections(rm.sections)) {
      u.activities.forEach((a, i) => {
        if (typeof a.positionX !== 'number' || typeof a.positionY !== 'number') {
          Object.assign(a, positionDefault(i));
          change = true;
        }
      });
    }
    if (change) this.persist(rm);
    return rm;
  }

  private loadProgress(studentId: string): Progress {
    try {
      const raw = localStorage.getItem(`${PROGRESS_LS_KEY}-${studentId}`);
      if (raw) {
        const progress = JSON.parse(raw) as Progress;
        progress.readingsContent ??= [];
        return progress;
      }
    } catch {
      /* ignore */
    }
    const progress = seedProgress(studentId);
    progress.readingsContent ??= [];
    return progress;
  }

  private saveProgress(studentId: string, p: Progress): void {
    try {
      localStorage.setItem(`${PROGRESS_LS_KEY}-${studentId}`, JSON.stringify(p));
    } catch {
      /* incognito mode / storage full */
    }
  }

  private save(roadmap: Roadmap): void {
    this.persist(roadmap);
  }

  private persist(rm: Roadmap): void {
    try {
      localStorage.setItem(storageKey(rm.courseCohortId), JSON.stringify(rm));
    } catch {
      /* incognito mode / storage full — the mock keeps working in memory */
    }
  }
}
