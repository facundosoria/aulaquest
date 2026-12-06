import {
  catchError,
  concatMap,
  filter,
  from,
  map,
  of,
  switchMap,
  toArray,
  type Observable,
} from 'rxjs';

import type {
  BackendRoadmapResponse,
  BackendSectionResponse,
} from '../../../roadmap/data-access/roadmap-http/backend-roadmap.dto';
import type { CourseContent } from '../course-content.models';
import type { CourseContentService } from '../course-content.service';
import { idempotencyKey } from './course-import.api.models';
import type {
  ImportMaterial,
  ImportMaterialType,
  CourseImportDocument,
} from './course-import.schema';
import type { ContentNodeCreateBody, CourseImportStepsClient } from './course-import.steps.client';

/** i18n keys of the failures of the resource nodes (`courses.import.run.resources.errors.*`). */
export const RESOURCE_MATERIAL_FAILED_KEY = 'courses.import.run.resources.errors.material';
export const RESOURCE_UNPLACED_KEY = 'courses.import.run.resources.errors.unplaced';
export const RESOURCE_NODE_FAILED_KEY = 'courses.import.run.resources.errors.node';
export const RESOURCE_LINK_FAILED_KEY = 'courses.import.run.resources.errors.link';
export const RESOURCE_ENABLE_FAILED_KEY = 'courses.import.run.resources.errors.enable';

/** Materials that get a roadmap node. GitHub repositories and quizzes do not. */
const NODE_MATERIAL_TYPES: readonly ImportMaterialType[] = ['LINK', 'VIDEO_EXTERNAL'];

/** A Courses material that gets a roadmap node, and the course section that holds it. */
export interface ResourceSource {
  readonly contentId: string;
  readonly title: string;
  readonly courseSectionId: string;
}

/** A resource that got no node, with the i18n key of the reason. */
export interface ResourceNodeFailure {
  readonly title: string;
  readonly messageKey: string;
}

/** Outcome of the resources: `total` of them, `created` with a node (or already with one). */
export interface ResourceNodesResult {
  readonly total: number;
  readonly created: number;
  readonly failed: readonly ResourceNodeFailure[];
}

/** What the import knows once it stopped. `files` are the uploaded files, with their sections. */
export interface ResourceNodesInput {
  readonly importId: string;
  readonly cohortId: string;
  readonly doc: CourseImportDocument | null;
  readonly sectionIds: Readonly<Partial<Record<string, string>>>;
  readonly materialIds: Readonly<Partial<Record<string, string>>>;
  readonly files: readonly ResourceSource[];
}

/** The part of the steps client the resource nodes use; a test can give a fake of it. */
export type ResourceNodesClient = Pick<
  CourseImportStepsClient,
  'readRoadmap' | 'createContentNode' | 'linkNodeContent' | 'setNodeAvailable'
>;

/** The part of the content service the unit materials use; a test can give a fake of it. */
export type ResourceMaterialService = Pick<
  CourseContentService,
  'publish' | 'readContentsBySection'
>;

interface RoadmapSectionRef {
  readonly id: string;
  readonly nodeCount: number;
}

/** The roadmap sections by course section, and the contents that already have a node. */
interface RoadmapIndex {
  readonly sections: ReadonlyMap<string, RoadmapSectionRef>;
  readonly linked: ReadonlySet<string>;
}

/** A resource ready to be placed, or one that failed before (its material was not published). */
type Prepared = { readonly source: ResourceSource } | { readonly failure: ResourceNodeFailure };

interface UnitMaterialPlan {
  readonly courseSectionId: string;
  readonly material: ImportMaterial;
}

/**
 * Post-import, best-effort: creates the unit materials (links and videos the document puts on the
 * unit itself), then places every link, video and file of the import as a CONTENT roadmap node in
 * the roadmap section of its course section (a unit or a subsection). A failure of one resource does
 * not stop the others. Nodes that already exist for a content are not created again, so running it
 * twice does not duplicate them.
 * @param steps the steps client (roadmap read, node create, content link)
 * @param materials the content service (unit materials)
 * @param input what the import holds once it stopped
 * @returns the outcome, emitted once every resource was tried
 */
export function createResourceNodes(
  steps: ResourceNodesClient,
  materials: ResourceMaterialService,
  input: ResourceNodesInput,
): Observable<ResourceNodesResult> {
  const unitPrepared$ = from(unitMaterialsOf(input.doc, input.sectionIds)).pipe(
    concatMap(plan =>
      publishUnitMaterial(materials, input.cohortId, plan).pipe(
        map((contentId): Prepared => ({
          source: { contentId, title: plan.material.title, courseSectionId: plan.courseSectionId },
        })),
        catchError(() =>
          of<Prepared>({
            failure: { title: plan.material.title, messageKey: RESOURCE_MATERIAL_FAILED_KEY },
          }),
        ),
      ),
    ),
    toArray(),
  );

  return unitPrepared$.pipe(
    switchMap(unitPrepared => {
      const prepared: Prepared[] = [
        ...unitPrepared,
        ...subsectionSourcesOf(input.doc, input.sectionIds, input.materialIds).map(
          (source): Prepared => ({ source }),
        ),
        ...input.files.map((source): Prepared => ({ source })),
      ];
      const materialFailures = prepared.flatMap(item => ('failure' in item ? [item.failure] : []));
      const sources = prepared.flatMap(item => ('source' in item ? [item.source] : []));
      return placeAll(steps, input, sources).pipe(
        map(nodeFailures => {
          const failed = [...materialFailures, ...nodeFailures];
          return {
            total: prepared.length,
            created: prepared.length - failed.length,
            failed,
          };
        }),
      );
    }),
  );
}

/** Links and videos of the units themselves (not of a subsection), with the section that holds them. */
function unitMaterialsOf(
  doc: CourseImportDocument | null,
  sectionIds: Readonly<Partial<Record<string, string>>>,
): UnitMaterialPlan[] {
  return (doc?.units ?? []).flatMap(unit => {
    const courseSectionId = sectionIds[unit.ref];
    if (!courseSectionId) return [];
    return unit.materials.filter(isNodeMaterial).map(material => ({ courseSectionId, material }));
  });
}

/** Links and videos of the subsections, when Courses created them (it returns their content ids). */
function subsectionSourcesOf(
  doc: CourseImportDocument | null,
  sectionIds: Readonly<Partial<Record<string, string>>>,
  materialIds: Readonly<Partial<Record<string, string>>>,
): ResourceSource[] {
  return (doc?.units ?? []).flatMap(unit =>
    unit.sections.flatMap(section => {
      const courseSectionId = sectionIds[section.ref];
      if (!courseSectionId) return [];
      return section.materials.filter(isNodeMaterial).flatMap(material => {
        const contentId = materialIds[material.ref];
        return contentId ? [{ contentId, title: material.title, courseSectionId }] : [];
      });
    }),
  );
}

function isNodeMaterial(material: ImportMaterial): boolean {
  return NODE_MATERIAL_TYPES.includes(material.type);
}

/**
 * Publishes a unit material, unless its section already has a material of the same type and title
 * (an earlier run published it): then that content is used and nothing is created again.
 */
function publishUnitMaterial(
  materials: ResourceMaterialService,
  cohortId: string,
  plan: UnitMaterialPlan,
): Observable<string> {
  const { material, courseSectionId } = plan;
  return materials.readContentsBySection(cohortId, [courseSectionId]).pipe(
    catchError(() => of({} as Record<string, CourseContent[]>)),
    switchMap(existing => {
      const present = (existing[courseSectionId] ?? []).find(
        content => content.type === material.type && sameTitle(content.title, material.title),
      );
      if (present) return of(present.id);
      return materials
        .publish(
          cohortId,
          { type: material.type, title: material.title, url: material.url },
          courseSectionId,
        )
        .pipe(map(content => content.id));
    }),
  );
}

function sameTitle(a: string, b: string): boolean {
  return a.trim().toLowerCase() === b.trim().toLowerCase();
}

/** Places the sources in order and returns the failures; a null outcome is a placed resource. */
function placeAll(
  steps: ResourceNodesClient,
  input: ResourceNodesInput,
  sources: readonly ResourceSource[],
): Observable<ResourceNodeFailure[]> {
  if (sources.length === 0) return of([]);
  return steps.readRoadmap(input.cohortId).pipe(
    map((roadmap): RoadmapIndex | null => indexRoadmap(roadmap)),
    catchError((): Observable<RoadmapIndex | null> => of(null)),
    switchMap(index => {
      // The next sort order of each roadmap section: after its nodes, one more per resource placed.
      const nextOrder = new Map<string, number>();
      return from(sources).pipe(
        concatMap(source => placeOne(steps, input.importId, index, nextOrder, source)),
        filter((failure): failure is ResourceNodeFailure => failure !== null),
        toArray(),
      );
    }),
  );
}

/**
 * Creates the node of one resource and links its content. A content that already has a node is
 * placed already. The node is keyed by its content, so a retried create answers with the same node.
 */
function placeOne(
  steps: ResourceNodesClient,
  importId: string,
  index: RoadmapIndex | null,
  nextOrder: Map<string, number>,
  source: ResourceSource,
): Observable<ResourceNodeFailure | null> {
  const failure = (messageKey: string): Observable<ResourceNodeFailure | null> =>
    of({ title: source.title, messageKey });
  const section = index?.sections.get(source.courseSectionId);
  if (!index || !section) return failure(RESOURCE_UNPLACED_KEY);
  if (index.linked.has(source.contentId)) return of(null);

  const sortOrder = nextOrder.get(section.id) ?? section.nodeCount + 1;
  nextOrder.set(section.id, sortOrder + 1);
  const body: ContentNodeCreateBody = {
    type: 'CONTENT',
    name: source.title,
    sortOrder,
    mandatory: true,
    // The roadmap refuses an available CONTENT node with no material yet: it is enabled once linked.
    available: false,
  };
  return steps
    .createContentNode(section.id, body, idempotencyKey(importId, `${source.contentId}-cn`))
    .pipe(
      catchError(() => of(null)),
      switchMap(envelope => {
        if (!envelope) return failure(RESOURCE_NODE_FAILED_KEY);
        const nodeId = envelope.data.id;
        return steps.linkNodeContent(nodeId, source.contentId).pipe(
          switchMap(() =>
            steps.setNodeAvailable(nodeId).pipe(
              map((): ResourceNodeFailure | null => null),
              catchError(() => failure(RESOURCE_ENABLE_FAILED_KEY)),
            ),
          ),
          catchError(() => failure(RESOURCE_LINK_FAILED_KEY)),
        );
      }),
    );
}

function indexRoadmap(roadmap: BackendRoadmapResponse): RoadmapIndex {
  const sections = new Map<string, RoadmapSectionRef>();
  const linked = new Set<string>();
  for (const section of flattenSections(roadmap.sections)) {
    for (const node of section.nodes ?? []) {
      if (node.contentId) linked.add(node.contentId);
    }
    if (section.courseSectionId) {
      sections.set(section.courseSectionId, {
        id: section.id,
        nodeCount: section.nodes?.length ?? 0,
      });
    }
  }
  return { sections, linked };
}

function flattenSections(sections: readonly BackendSectionResponse[]): BackendSectionResponse[] {
  return sections.flatMap(section => [section, ...flattenSections(section.subsections ?? [])]);
}
