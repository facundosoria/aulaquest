import { firstValueFrom, of, throwError } from 'rxjs';
import { expect } from 'vitest';

import type {
  Activity,
  NewActivity,
  Roadmap,
} from '../../roadmap/data-access/roadmap/roadmap.models';

import {
  cloneCourseRoadmap,
  clonedRoadmapSectionIds,
  prepareClonedRoadmap,
  selectedCourseSectionIds,
  type CourseRoadmapClonePort,
} from './course-roadmap-clone.orchestrator';

const originRoadmap: Roadmap = {
  courseCohortId: 'origin',
  name: 'Origin',
  sections: [
    {
      id: 'section-origin',
      name: 'Unit 1',
      xpThreshold: 0,
      order: 1,
      activities: [
        {
          id: 'theory-origin',
          name: 'Read first',
          type: 'theory',
          isMandatory: true,
          contentId: 'material-origin',
          positionX: 10,
          positionY: 20,
          sortOrder: 3,
        },
        {
          id: 'challenge-origin',
          name: 'Challenge',
          type: 'practical-challenge',
          isMandatory: true,
          challengeId: 'challenge-kept',
          positionX: 30,
          positionY: 40,
          sortOrder: 7,
        },
      ],
    },
  ],
  connections: [
    {
      id: 'connection-origin',
      nodeOriginId: 'theory-origin',
      nodeDestinationId: 'challenge-origin',
    },
  ],
};

class RoadmapPortStub implements CourseRoadmapClonePort {
  getRoadmapCalls = 0;
  readonly created: {
    cohortId: string;
    sectionId: string;
    activity: NewActivity;
    sortOrder?: number;
    sourceCohortId?: string;
    sourceNodeId?: string;
  }[] = [];
  readonly connections: { cohortId: string; originId: string; destinationId: string }[] = [];

  getRoadmap(): ReturnType<CourseRoadmapClonePort['getRoadmap']> {
    this.getRoadmapCalls += 1;
    return of(originRoadmap);
  }

  addActivity(
    cohortId: string,
    sectionId: string,
    activity: NewActivity,
    sortOrder?: number,
  ): ReturnType<CourseRoadmapClonePort['addActivity']> {
    this.created.push({ cohortId, sectionId, activity, sortOrder });
    return of({
      ...activity,
      id: `created-${this.created.length}`,
      positionX: 0,
      positionY: 0,
    } as Activity);
  }

  cloneChallengeActivity(
    cohortId: string,
    sectionId: string,
    sourceCohortId: string,
    sourceNodeId: string,
    activity: NewActivity,
    sortOrder?: number,
  ): ReturnType<CourseRoadmapClonePort['cloneChallengeActivity']> {
    const created = this.addActivity(cohortId, sectionId, activity, sortOrder);
    const entry = this.created.at(-1);
    if (entry) {
      entry.sourceCohortId = sourceCohortId;
      entry.sourceNodeId = sourceNodeId;
    }
    return created;
  }

  addConnection(
    cohortId: string,
    originId: string,
    destinationId: string,
  ): ReturnType<CourseRoadmapClonePort['addConnection']> {
    this.connections.push({ cohortId, originId, destinationId });
    return of({
      id: `connection-${this.connections.length}`,
      nodeOriginId: originId,
      nodeDestinationId: destinationId,
    });
  }
}

describe('cloneCourseRoadmap', () => {
  const request = {
    originCohortId: 'origin',
    destinationCohortId: 'destination',
    sectionIds: new Map([['section-origin', 'section-destination']]),
    materialIds: new Map([['material-origin', 'material-destination']]),
  };

  it('creates the missing roadmap before syncing and resolves its section IDs', async () => {
    const synced: Roadmap = {
      ...originRoadmap,
      courseCohortId: 'destination',
      sections: [
        {
          ...originRoadmap.sections[0],
          id: 'roadmap-destination',
          courseSectionId: 'course-destination',
        },
      ],
    };
    const calls: string[] = [];
    const prepared = await firstValueFrom(
      prepareClonedRoadmap(
        {
          getRoadmap: () => throwError(() => ({ status: 404, code: 'ROADMAP_NOT_FOUND' })),
          syncSections: () => {
            calls.push('sync');
            return of(synced);
          },
        },
        {
          create: () => {
            calls.push('create');
            return of({});
          },
        },
        'destination',
        'Origin',
      ),
    );

    expect(calls).toEqual(['create', 'sync']);
    expect(clonedRoadmapSectionIds({ 'section-origin': 'course-destination' }, prepared)).toEqual(
      new Map([['section-origin', 'roadmap-destination']]),
    );
  });

  it('uses only exact section and material ids while preserving source node order', async () => {
    const port = new RoadmapPortStub();

    const result = await firstValueFrom(
      cloneCourseRoadmap(port, {
        originCohortId: 'origin',
        destinationCohortId: 'destination',
        sectionIds: new Map([['section-origin', 'section-destination']]),
        materialIds: new Map([['material-origin', 'material-destination']]),
      }),
    );

    expect(port.created[0]?.cohortId).toBe('destination');
    expect(port.created[0]?.sectionId).toBe('section-destination');
    expect(port.created[0]?.sortOrder).toBe(3);
    expect(port.created[0]?.activity.contentId).toBe('material-destination');
    expect(port.created[1]?.sortOrder).toBe(7);
    expect(result.nodeIds).toEqual(
      new Map([
        ['theory-origin', 'created-1'],
        ['challenge-origin', 'created-2'],
      ]),
    );
  });

  it('reuses challenge ids and recreates dependencies with destination node ids', async () => {
    const port = new RoadmapPortStub();

    await firstValueFrom(
      cloneCourseRoadmap(port, {
        originCohortId: 'origin',
        destinationCohortId: 'destination',
        sectionIds: new Map([['section-origin', 'section-destination']]),
        materialIds: new Map([['material-origin', 'material-destination']]),
      }),
    );

    expect(port.created[1]?.activity.challengeId).toBe('challenge-kept');
    expect(port.created[1]?.sourceCohortId).toBe('origin');
    expect(port.created[1]?.sourceNodeId).toBe('challenge-origin');
    expect(port.connections).toEqual([
      { cohortId: 'destination', originId: 'created-1', destinationId: 'created-2' },
    ]);
  });

  it('replays only the selected activity IDs and leaves unselected materials out', async () => {
    const port = new RoadmapPortStub();

    await firstValueFrom(
      cloneCourseRoadmap(
        port,
        {
          ...request,
          selectedSectionIds: new Set(['section-origin']),
          selectedMaterialIds: new Set(),
          selectedActivityIds: new Set(['challenge-origin']),
        },
        originRoadmap,
      ),
    );

    expect(port.created.map(created => created.activity.name)).toEqual(['Challenge']);
    expect(port.created[0]?.activity.contentId).toBeUndefined();
  });

  it('uses the linked Courses section ID for selection and destination mapping', async () => {
    const port = new RoadmapPortStub();
    const roadmapWithCourseSection: Roadmap = {
      ...originRoadmap,
      sections: [
        {
          ...originRoadmap.sections[0],
          id: 'roadmap-section',
          courseSectionId: 'section-origin',
        },
      ],
    };
    const selected = selectedCourseSectionIds(
      roadmapWithCourseSection,
      new Set(['roadmap-section']),
    );

    expect(selected).toEqual(new Set(['section-origin']));
    await firstValueFrom(
      cloneCourseRoadmap(
        port,
        {
          ...request,
          selectedSectionIds: selected,
        },
        roadmapWithCourseSection,
      ),
    );

    expect(port.created).toHaveLength(2);
    expect(port.created.every(created => created.sectionId === 'section-destination')).toBe(true);
  });

  it('skips a node with an unmapped material and its dependency', async () => {
    const port = new RoadmapPortStub();

    const result = await firstValueFrom(
      cloneCourseRoadmap(port, {
        originCohortId: 'origin',
        destinationCohortId: 'destination',
        sectionIds: new Map([['section-origin', 'section-destination']]),
        materialIds: new Map(),
      }),
    );

    expect(port.created.map(created => created.activity.name)).toEqual(['Challenge']);
    expect(port.connections).toEqual([]);
    expect(result.omissions).toEqual([
      {
        kind: 'material',
        sourceSectionId: 'section-origin',
        sourceNodeId: 'theory-origin',
        sourceMaterialId: 'material-origin',
      },
      {
        kind: 'connection',
        sourceConnectionId: 'connection-origin',
        sourceOriginNodeId: 'theory-origin',
        sourceDestinationNodeId: 'challenge-origin',
      },
    ]);
  });

  it('does not infer destination ids when the maps are empty', async () => {
    const port = new RoadmapPortStub();

    const result = await firstValueFrom(
      cloneCourseRoadmap(port, {
        originCohortId: 'origin',
        destinationCohortId: 'destination',
        sectionIds: new Map(),
        materialIds: new Map(),
      }),
    );

    expect(port.created).toEqual([]);
    expect(port.connections).toEqual([]);
    expect(result.omissions).toEqual([
      { kind: 'section', sourceSectionId: 'section-origin', sourceNodeId: 'theory-origin' },
      { kind: 'section', sourceSectionId: 'section-origin', sourceNodeId: 'challenge-origin' },
      {
        kind: 'connection',
        sourceConnectionId: 'connection-origin',
        sourceOriginNodeId: 'theory-origin',
        sourceDestinationNodeId: 'challenge-origin',
      },
    ]);
  });

  it('replays the snapshot captured before the course clone without reading the origin again', async () => {
    const port = new RoadmapPortStub();

    await firstValueFrom(
      cloneCourseRoadmap(
        port,
        {
          originCohortId: 'origin',
          destinationCohortId: 'destination',
          sectionIds: new Map([['section-origin', 'section-destination']]),
          materialIds: new Map([['material-origin', 'material-destination']]),
        },
        originRoadmap,
      ),
    );

    expect(port.getRoadmapCalls).toBe(0);
  });

  it('clones editable activities in nested subsections and keeps optional activity settings', async () => {
    const port = new RoadmapPortStub();
    const snapshot: Roadmap = {
      ...originRoadmap,
      sections: [
        {
          ...originRoadmap.sections[0],
          activities: [],
          subsections: [
            {
              id: 'subsection-origin',
              name: 'Subsection',
              xpThreshold: 10,
              order: 1,
              activities: [
                {
                  id: 'activity-origin',
                  name: 'Activity with settings',
                  type: 'practical-challenge',
                  isMandatory: false,
                  challengeId: 'challenge-1',
                  positionX: 12,
                  positionY: 34,
                  allowedItemEffects: ['ABSORB_FAILURE'],
                  allowedRetries: 3,
                  description: 'Description',
                  difficulty: 'MEDIUM',
                  livesPolicy: 'STANDARD',
                  available: false,
                  iconKey: 'generic_star',
                  biome: 'Forest',
                  availableFrom: '2026-01-01T00:00:00Z',
                  availableUntil: '2026-12-31T00:00:00Z',
                  timeLimitMinutes: 20,
                  usesAi: true,
                  sortOrder: 5,
                },
              ],
            },
          ],
        },
      ],
      connections: [],
    };

    await firstValueFrom(
      cloneCourseRoadmap(
        port,
        {
          ...request,
          sectionIds: new Map([['subsection-origin', 'subsection-destination']]),
          materialIds: new Map(),
        },
        snapshot,
      ),
    );

    expect(port.created[0]).toEqual({
      cohortId: 'destination',
      sectionId: 'subsection-destination',
      sortOrder: 5,
      sourceCohortId: 'origin',
      sourceNodeId: 'activity-origin',
      activity: {
        name: 'Activity with settings',
        type: 'practical-challenge',
        isMandatory: false,
        allowedItemEffects: ['ABSORB_FAILURE'],
        allowedRetries: 3,
        description: 'Description',
        difficulty: 'MEDIUM',
        challengeId: 'challenge-1',
        livesPolicy: 'STANDARD',
        available: false,
        iconKey: 'generic_star',
        positionX: 12,
        positionY: 34,
        biome: 'Forest',
        availableFrom: '2026-01-01T00:00:00Z',
        availableUntil: '2026-12-31T00:00:00Z',
        timeLimitMinutes: 20,
        usesAi: true,
      },
    });
  });

  it('ignores read-only boundary and untyped nodes', async () => {
    const port = new RoadmapPortStub();
    const snapshot: Roadmap = {
      ...originRoadmap,
      sections: [
        {
          ...originRoadmap.sections[0],
          activities: [
            {
              id: 'start',
              name: 'Start',
              isMandatory: true,
              boundary: 'start',
              positionX: 0,
              positionY: 0,
            },
            {
              id: 'untyped',
              name: 'Untyped',
              isMandatory: true,
              positionX: 0,
              positionY: 0,
            },
          ],
        },
      ],
      connections: [],
    };

    const result = await firstValueFrom(cloneCourseRoadmap(port, request, snapshot));

    expect(port.created).toEqual([]);
    expect(result.nodeIds.size).toBe(0);
    expect(result.omissions).toEqual([]);
  });

  it('reports missing section mappings for each editable node and omits their connections', async () => {
    const port = new RoadmapPortStub();
    const result = await firstValueFrom(
      cloneCourseRoadmap(port, { ...request, sectionIds: new Map() }, originRoadmap),
    );

    expect(result.omissions).toEqual([
      { kind: 'section', sourceSectionId: 'section-origin', sourceNodeId: 'theory-origin' },
      { kind: 'section', sourceSectionId: 'section-origin', sourceNodeId: 'challenge-origin' },
      {
        kind: 'connection',
        sourceConnectionId: 'connection-origin',
        sourceOriginNodeId: 'theory-origin',
        sourceDestinationNodeId: 'challenge-origin',
      },
    ]);
  });

  it('propagates roadmap read and activity creation failures', async () => {
    const readFailure = new Error('roadmap read failed');
    const readPort = new RoadmapPortStub();
    readPort.getRoadmap = (): ReturnType<CourseRoadmapClonePort['getRoadmap']> =>
      throwError(() => readFailure);

    await expect(firstValueFrom(cloneCourseRoadmap(readPort, request))).rejects.toBe(readFailure);

    const createFailure = new Error('activity creation failed');
    const createPort = new RoadmapPortStub();
    createPort.addActivity = (): ReturnType<CourseRoadmapClonePort['addActivity']> =>
      throwError(() => createFailure);

    await expect(
      firstValueFrom(cloneCourseRoadmap(createPort, request, originRoadmap)),
    ).rejects.toBe(createFailure);
  });
});
