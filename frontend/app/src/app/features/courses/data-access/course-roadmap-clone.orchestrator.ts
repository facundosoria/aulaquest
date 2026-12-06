import type { Observable } from 'rxjs';
import {
  catchError,
  concatMap,
  defer,
  from,
  map,
  of,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import {
  isEditableActivity,
  withSubsections,
  type Activity,
  type Connection,
  type NewActivity,
  type Roadmap,
  type Section,
} from '../../roadmap/data-access/roadmap/roadmap.models';

/** The Roadmap operations needed after Courses has created the destination cohort. */
export interface CourseRoadmapClonePort {
  getRoadmap(courseCohortId: string): Observable<Roadmap>;
  addActivity(
    courseCohortId: string,
    sectionId: string,
    activity: NewActivity,
    sortOrder?: number,
  ): Observable<Activity>;
  cloneChallengeActivity(
    destinationCohortId: string,
    sectionId: string,
    sourceCohortId: string,
    sourceNodeId: string,
    activity: NewActivity,
    sortOrder?: number,
  ): Observable<Activity>;
  addConnection(
    courseCohortId: string,
    nodeOriginId: string,
    nodeDestinationId: string,
  ): Observable<Connection>;
}

/** Exact identifiers produced by the Courses clone operation; labels and positions are never used. */
export interface CourseRoadmapCloneMaps {
  readonly sectionIds: ReadonlyMap<string, string>;
  readonly materialIds: ReadonlyMap<string, string>;
}

/** Creates a primary Courses-backed roadmap when the cloned cohort has none yet. */
export function prepareClonedRoadmap(
  port: Pick<CourseRoadmapClonePort, 'getRoadmap'> & {
    syncSections(courseCohortId: string): Observable<Roadmap>;
  },
  creator: {
    create(courseCohortId: string, name: string, sectionSource: 'COURSE'): Observable<unknown>;
  },
  courseCohortId: string,
  name: string,
): Observable<Roadmap> {
  return port.getRoadmap(courseCohortId).pipe(
    catchError((error: unknown) =>
      typeof error === 'object' && error !== null && 'status' in error && error.status === 404
        ? creator.create(courseCohortId, name, 'COURSE').pipe(map(() => null))
        : throwError(() => error),
    ),
    switchMap(() => port.syncSections(courseCohortId)),
  );
}

/** Resolves the new Roadmap section IDs from the Course section IDs returned by cloning. */
export function clonedRoadmapSectionIds(
  clonedCourseSectionIds: Readonly<Record<string, string>>,
  destinationRoadmap: Roadmap,
): ReadonlyMap<string, string> {
  const roadmapIdsByCourseId = new Map(
    withSubsections(destinationRoadmap.sections).map(
      section => [section.courseSectionId ?? section.id, section.id] as const,
    ),
  );
  return new Map(
    Object.entries(clonedCourseSectionIds).flatMap(([sourceId, destinationCourseId]) => {
      const roadmapId = roadmapIdsByCourseId.get(destinationCourseId);
      return roadmapId ? [[sourceId, roadmapId] as const] : [];
    }),
  );
}

export interface CourseRoadmapCloneRequest extends CourseRoadmapCloneMaps {
  readonly originCohortId: string;
  readonly destinationCohortId: string;
  /** When present, only these source section IDs are replayed. */
  readonly selectedSectionIds?: ReadonlySet<string>;
  /** When present, only linked content with these source material IDs is replayed. */
  readonly selectedMaterialIds?: ReadonlySet<string>;
  /** When present, only these source roadmap activity IDs are replayed. */
  readonly selectedActivityIds?: ReadonlySet<string>;
}

/** One source element that could not be recreated without guessing an identifier. */
export type CourseRoadmapCloneOmission =
  | {
      readonly kind: 'section';
      readonly sourceSectionId: string;
      readonly sourceNodeId: string;
    }
  | {
      readonly kind: 'material';
      readonly sourceSectionId: string;
      readonly sourceNodeId: string;
      readonly sourceMaterialId: string;
    }
  | {
      readonly kind: 'connection';
      readonly sourceConnectionId: string;
      readonly sourceOriginNodeId: string;
      readonly sourceDestinationNodeId: string;
    };

/** Result of replaying an origin roadmap in a cloned cohort. */
export interface CourseRoadmapCloneResult {
  /** Exact source-node to created destination-node identifiers. */
  readonly nodeIds: ReadonlyMap<string, string>;
  readonly omissions: readonly CourseRoadmapCloneOmission[];
}

interface SourceNode {
  readonly section: Section;
  readonly activity: Activity;
}

/**
 * Takes one immutable read of the origin roadmap and recreates its editable nodes in the destination.
 * It deliberately accepts only exact id maps: a missing section or linked material is reported and
 * skipped, rather than pairing similarly named or similarly ordered data.
 */
export function cloneCourseRoadmap(
  port: CourseRoadmapClonePort,
  request: CourseRoadmapCloneRequest,
  originSnapshot?: Roadmap,
): Observable<CourseRoadmapCloneResult> {
  return defer(() => {
    const nodeIds = new Map<string, string>();
    const omissions: CourseRoadmapCloneOmission[] = [];

    return (originSnapshot ? of(originSnapshot) : port.getRoadmap(request.originCohortId)).pipe(
      switchMap(origin =>
        from(sourceNodes(origin)).pipe(
          concatMap(source => createNode(port, request, source, nodeIds, omissions)),
          toArray(),
          switchMap(() =>
            recreateConnections(port, request, origin.connections, nodeIds, omissions),
          ),
          map(() => ({ nodeIds, omissions })),
        ),
      ),
    );
  });
}

function sourceNodes(roadmap: Roadmap): SourceNode[] {
  return withSubsections(roadmap.sections).flatMap(section =>
    section.activities.filter(isEditableActivity).map(activity => ({ section, activity })),
  );
}

/** Maps selected Roadmap section IDs to the Course section IDs used by the clone response. */
export function selectedCourseSectionIds(
  roadmap: Roadmap,
  selectedRoadmapSectionIds: ReadonlySet<string>,
): ReadonlySet<string> {
  return new Set(
    withSubsections(roadmap.sections)
      .filter(section => selectedRoadmapSectionIds.has(section.id))
      .map(section => section.courseSectionId ?? section.id),
  );
}

function isChallenge(activity: Activity): boolean {
  return (
    activity.type === 'theoretical-challenge' ||
    activity.type === 'practical-challenge' ||
    activity.type === 'boss'
  );
}

function createNode(
  port: CourseRoadmapClonePort,
  request: CourseRoadmapCloneRequest,
  source: SourceNode,
  nodeIds: Map<string, string>,
  omissions: CourseRoadmapCloneOmission[],
): Observable<Activity | null> {
  const sourceSectionId = source.section.courseSectionId ?? source.section.id;
  if (request.selectedSectionIds && !request.selectedSectionIds.has(sourceSectionId)) {
    return from([null]);
  }
  if (
    isChallenge(source.activity) &&
    request.selectedActivityIds &&
    !request.selectedActivityIds.has(source.activity.id)
  ) {
    return from([null]);
  }
  const destinationSectionId = request.sectionIds.get(sourceSectionId);
  if (!destinationSectionId) {
    omissions.push({
      kind: 'section',
      sourceSectionId,
      sourceNodeId: source.activity.id,
    });
    return from([null]);
  }

  const destinationMaterialId = source.activity.contentId
    ? request.materialIds.get(source.activity.contentId)
    : undefined;
  if (
    source.activity.contentId &&
    request.selectedMaterialIds &&
    !request.selectedMaterialIds.has(source.activity.contentId)
  ) {
    return from([null]);
  }
  if (source.activity.contentId && !destinationMaterialId) {
    omissions.push({
      kind: 'material',
      sourceSectionId,
      sourceNodeId: source.activity.id,
      sourceMaterialId: source.activity.contentId,
    });
    return from([null]);
  }

  const activity = cloneActivity(source.activity, destinationMaterialId);
  const created = isChallenge(source.activity)
    ? port.cloneChallengeActivity(
        request.destinationCohortId,
        destinationSectionId,
        request.originCohortId,
        source.activity.id,
        activity,
        source.activity.sortOrder,
      )
    : port.addActivity(
        request.destinationCohortId,
        destinationSectionId,
        activity,
        source.activity.sortOrder,
      );
  return created.pipe(tap(node => nodeIds.set(source.activity.id, node.id)));
}

function recreateConnections(
  port: CourseRoadmapClonePort,
  request: CourseRoadmapCloneRequest,
  connections: readonly Connection[],
  nodeIds: ReadonlyMap<string, string>,
  omissions: CourseRoadmapCloneOmission[],
): Observable<unknown[]> {
  return from(connections).pipe(
    concatMap(connection => {
      const originId = nodeIds.get(connection.nodeOriginId);
      const destinationId = nodeIds.get(connection.nodeDestinationId);
      if (!originId || !destinationId) {
        omissions.push({
          kind: 'connection',
          sourceConnectionId: connection.id,
          sourceOriginNodeId: connection.nodeOriginId,
          sourceDestinationNodeId: connection.nodeDestinationId,
        });
        return from([null]);
      }
      return port.addConnection(request.destinationCohortId, originId, destinationId);
    }),
    toArray(),
  );
}

function cloneActivity(activity: Activity, contentId: string | undefined): NewActivity {
  if (!isEditableActivity(activity)) {
    throw new Error('Only editable roadmap activities can be cloned.');
  }
  return {
    name: activity.name,
    type: activity.type,
    isMandatory: activity.isMandatory,
    ...(activity.allowedItemEffects
      ? { allowedItemEffects: [...activity.allowedItemEffects] }
      : {}),
    ...(activity.allowedRetries !== undefined ? { allowedRetries: activity.allowedRetries } : {}),
    ...(activity.description !== undefined ? { description: activity.description } : {}),
    ...(activity.difficulty !== undefined ? { difficulty: activity.difficulty } : {}),
    ...(activity.resourceUrl !== undefined ? { resourceUrl: activity.resourceUrl } : {}),
    ...(activity.resourceType !== undefined ? { resourceType: activity.resourceType } : {}),
    ...(activity.challengeId !== undefined ? { challengeId: activity.challengeId } : {}),
    ...(activity.livesPolicy !== undefined ? { livesPolicy: activity.livesPolicy } : {}),
    ...(activity.available !== undefined ? { available: activity.available } : {}),
    ...(activity.iconKey !== undefined ? { iconKey: activity.iconKey } : {}),
    positionX: activity.positionX,
    positionY: activity.positionY,
    ...(activity.biome !== undefined ? { biome: activity.biome } : {}),
    ...(activity.availableFrom !== undefined ? { availableFrom: activity.availableFrom } : {}),
    ...(activity.availableUntil !== undefined ? { availableUntil: activity.availableUntil } : {}),
    ...(activity.timeLimitMinutes !== undefined
      ? { timeLimitMinutes: activity.timeLimitMinutes }
      : {}),
    ...(activity.usesAi !== undefined ? { usesAi: activity.usesAi } : {}),
    ...(activity.aiMode ? { aiMode: activity.aiMode } : {}),
    ...(activity.agentLevel ? { agentLevel: activity.agentLevel } : {}),
    ...(contentId !== undefined ? { contentId } : {}),
  };
}
