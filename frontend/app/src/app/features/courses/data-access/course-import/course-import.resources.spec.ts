import { lastValueFrom, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import type { CourseContent } from '../course-content.models';
import type {
  BackendRoadmapResponse,
  BackendSectionResponse,
} from '../../../roadmap/data-access/roadmap-http/backend-roadmap.dto';
import {
  RESOURCE_ENABLE_FAILED_KEY,
  RESOURCE_LINK_FAILED_KEY,
  RESOURCE_MATERIAL_FAILED_KEY,
  RESOURCE_NODE_FAILED_KEY,
  RESOURCE_UNPLACED_KEY,
  createResourceNodes,
  type ResourceMaterialService,
  type ResourceNodesClient,
  type ResourceNodesInput,
} from './course-import.resources';
import type { CourseImportDocument, ImportMaterial, ImportUnit } from './course-import.schema';
import type { ContentNodeCreateBody, CourseImportNodeEnvelope } from './course-import.steps.client';

const IMPORT_ID = '11111111-2222-3333-4444-555555555555';
const COHORT_ID = 'cohort-1';

function material(ref: string, type: ImportMaterial['type'], title: string): ImportMaterial {
  return { ref, type, title, url: `https://example.test/${ref}` };
}

function unit(
  ref: string,
  materials: ImportMaterial[],
  sections: ImportUnit['sections'],
): ImportUnit {
  return {
    ref,
    name: ref,
    isVisible: true,
    materials,
    pendingFiles: [],
    sections,
    challenges: [],
  };
}

function subsection(ref: string, materials: ImportMaterial[]): ImportUnit['sections'][number] {
  return { ref, name: ref, isVisible: true, materials, quizzes: [], pendingFiles: [] };
}

function docWith(units: ImportUnit[]): CourseImportDocument {
  return { units } as unknown as CourseImportDocument;
}

function roadmapSection(
  id: string,
  courseSectionId: string | null,
  nodes: { id: string; contentId?: string | null }[] = [],
  subsections: BackendSectionResponse[] = [],
): BackendSectionResponse {
  return {
    id,
    name: id,
    sortOrder: 1,
    courseSectionId,
    subsections,
    nodes: nodes.map(node => ({ ...node, type: 'CONTENT', name: node.id })),
  } as unknown as BackendSectionResponse;
}

function roadmap(sections: BackendSectionResponse[]): BackendRoadmapResponse {
  return {
    id: 'r',
    courseId: COHORT_ID,
    archived: false,
    sections,
  };
}

function fakeSteps(sections: BackendSectionResponse[] = []): ResourceNodesClient & {
  readRoadmap: ReturnType<typeof vi.fn>;
  createContentNode: ReturnType<typeof vi.fn>;
  linkNodeContent: ReturnType<typeof vi.fn>;
  setNodeAvailable: ReturnType<typeof vi.fn>;
} {
  let counter = 0;
  return {
    readRoadmap: vi.fn(() => of(roadmap(sections))),
    createContentNode: vi.fn(() => {
      counter += 1;
      return of({ data: { id: `node-${counter}` } } as unknown as CourseImportNodeEnvelope);
    }),
    linkNodeContent: vi.fn(() => of({})),
    setNodeAvailable: vi.fn(() => of({})),
  };
}

function fakeMaterials(
  existing: Record<string, CourseContent[]> = {},
): ResourceMaterialService & { publish: ReturnType<typeof vi.fn> } {
  let counter = 0;
  return {
    readContentsBySection: vi.fn(() => of(existing)),
    publish: vi.fn((_cohort: string, draft: { title: string }) => {
      counter += 1;
      return of({ id: `new-content-${counter}`, title: draft.title } as unknown as CourseContent);
    }),
  };
}

function input(overrides: Partial<ResourceNodesInput>): ResourceNodesInput {
  return {
    importId: IMPORT_ID,
    cohortId: COHORT_ID,
    doc: null,
    sectionIds: {},
    materialIds: {},
    files: [],
    ...overrides,
  };
}

describe('createResourceNodes', () => {
  it('places a subsection link as a CONTENT node of its subsection, after the nodes already there', async () => {
    const steps = fakeSteps([
      roadmapSection(
        'unit-r',
        'unit-c',
        [{ id: 'challenge-1' }],
        [roadmapSection('sub-r', 'sub-c', [])],
      ),
    ]);
    const doc = docWith([unit('u1', [], [subsection('s1', [material('m1', 'LINK', 'Guia')])])]);

    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({
          doc,
          sectionIds: { u1: 'unit-c', s1: 'sub-c' },
          materialIds: { m1: 'content-m1' },
        }),
      ),
    );

    expect(steps.createContentNode).toHaveBeenCalledTimes(1);
    const [roadmapSectionId, body, key] = steps.createContentNode.mock.calls[0] as [
      string,
      ContentNodeCreateBody,
      string,
    ];
    expect(roadmapSectionId).toBe('sub-r');
    expect(body).toEqual({
      type: 'CONTENT',
      name: 'Guia',
      sortOrder: 1,
      mandatory: true,
      available: false,
    });
    expect(key).toBe(`imp-${IMPORT_ID}-content-m1-cn`);
    expect(steps.linkNodeContent).toHaveBeenCalledWith('node-1', 'content-m1');
    // Enabled only after its material is linked: the roadmap refuses an available node without one.
    expect(steps.setNodeAvailable).toHaveBeenCalledWith('node-1');
    expect(steps.linkNodeContent.mock.invocationCallOrder[0]).toBeLessThan(
      steps.setNodeAvailable.mock.invocationCallOrder[0],
    );
    expect(result).toEqual({ total: 1, created: 1, failed: [] });
  });

  it('publishes a unit material in the unit section and places it in the unit roadmap section', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c', [{ id: 'c1' }, { id: 'c2' }])]);
    const materials = fakeMaterials();
    const doc = docWith([unit('u1', [material('um1', 'VIDEO_EXTERNAL', 'Clase')], [])]);

    const result = await lastValueFrom(
      createResourceNodes(steps, materials, input({ doc, sectionIds: { u1: 'unit-c' } })),
    );

    expect(materials.publish).toHaveBeenCalledWith(
      COHORT_ID,
      { type: 'VIDEO_EXTERNAL', title: 'Clase', url: 'https://example.test/um1' },
      'unit-c',
    );
    expect(steps.linkNodeContent).toHaveBeenCalledWith('node-1', 'new-content-1');
    // Two challenge nodes are already there, so the material goes after them.
    expect(steps.createContentNode.mock.calls[0][1]).toMatchObject({ sortOrder: 3 });
    expect(result).toEqual({ total: 1, created: 1, failed: [] });
  });

  it('reuses a unit material that an earlier run already published, instead of creating it again', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    const existing = {
      'unit-c': [{ id: 'already', type: 'LINK', title: '  guia  ' } as unknown as CourseContent],
    };
    const materials = fakeMaterials(existing);
    const doc = docWith([unit('u1', [material('um1', 'LINK', 'Guia')], [])]);

    await lastValueFrom(
      createResourceNodes(steps, materials, input({ doc, sectionIds: { u1: 'unit-c' } })),
    );

    expect(materials.publish).not.toHaveBeenCalled();
    expect(steps.linkNodeContent).toHaveBeenCalledWith('node-1', 'already');
  });

  it('does not create a node for a content that already has one, so a second run does not duplicate it', async () => {
    const steps = fakeSteps([
      roadmapSection('unit-r', 'unit-c', [{ id: 'n1', contentId: 'content-m1' }]),
    ]);
    const doc = docWith([unit('u1', [], [subsection('s1', [material('m1', 'LINK', 'Guia')])])]);

    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({
          doc,
          sectionIds: { u1: 'unit-c', s1: 'unit-c' },
          materialIds: { m1: 'content-m1' },
        }),
      ),
    );

    expect(steps.createContentNode).not.toHaveBeenCalled();
    expect(steps.linkNodeContent).not.toHaveBeenCalled();
    expect(result).toEqual({ total: 1, created: 1, failed: [] });
  });

  it('places the uploaded files in their section and continues when one resource fails', async () => {
    const steps = fakeSteps([
      roadmapSection('unit-r', 'unit-c'),
      roadmapSection('other-r', 'other-c'),
    ]);
    steps.createContentNode
      .mockImplementationOnce(() => throwError(() => new Error('down')))
      .mockImplementationOnce(() => of({ data: { id: 'node-ok' } }));
    const doc = docWith([unit('u1', [material('um1', 'LINK', 'Clase')], [])]);

    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({
          doc,
          sectionIds: { u1: 'unit-c' },
          files: [{ contentId: 'file-1', title: 'Apunte', courseSectionId: 'unit-c' }],
        }),
      ),
    );

    expect(steps.createContentNode).toHaveBeenCalledTimes(2);
    expect(result.total).toBe(2);
    expect(result.created).toBe(1);
    expect(result.failed).toEqual([{ title: 'Clase', messageKey: RESOURCE_NODE_FAILED_KEY }]);
  });

  it('reports a node that was created but whose content could not be linked', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    steps.linkNodeContent.mockImplementationOnce(() => throwError(() => new Error('400')));
    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({
          sectionIds: {},
          files: [{ contentId: 'f1', title: 'Apunte', courseSectionId: 'unit-c' }],
        }),
      ),
    );

    expect(result.failed).toEqual([{ title: 'Apunte', messageKey: RESOURCE_LINK_FAILED_KEY }]);
    expect(result.created).toBe(0);
  });

  it('does not enable a node whose content could not be linked', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    steps.linkNodeContent.mockImplementationOnce(() => throwError(() => new Error('400')));
    await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({ files: [{ contentId: 'f1', title: 'Apunte', courseSectionId: 'unit-c' }] }),
      ),
    );

    expect(steps.setNodeAvailable).not.toHaveBeenCalled();
  });

  it('reports a linked node that could not be enabled', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    steps.setNodeAvailable.mockImplementationOnce(() => throwError(() => new Error('409')));
    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({ files: [{ contentId: 'f1', title: 'Apunte', courseSectionId: 'unit-c' }] }),
      ),
    );

    expect(result.failed).toEqual([{ title: 'Apunte', messageKey: RESOURCE_ENABLE_FAILED_KEY }]);
    expect(result.created).toBe(0);
  });

  it('reports a resource whose course section has no roadmap section as unplaced', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({ files: [{ contentId: 'f1', title: 'Apunte', courseSectionId: 'missing-c' }] }),
      ),
    );

    expect(steps.createContentNode).not.toHaveBeenCalled();
    expect(result).toEqual({
      total: 1,
      created: 0,
      failed: [{ title: 'Apunte', messageKey: RESOURCE_UNPLACED_KEY }],
    });
  });

  it('reports every resource as unplaced when the roadmap cannot be read', async () => {
    const steps = fakeSteps();
    steps.readRoadmap.mockImplementationOnce(() => throwError(() => new Error('500')));
    const result = await lastValueFrom(
      createResourceNodes(
        steps,
        fakeMaterials(),
        input({ files: [{ contentId: 'f1', title: 'Apunte', courseSectionId: 'unit-c' }] }),
      ),
    );

    expect(result.failed).toEqual([{ title: 'Apunte', messageKey: RESOURCE_UNPLACED_KEY }]);
  });

  it('counts a unit material that could not be published as failed, and still places the others', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    const materials = fakeMaterials();
    materials.publish.mockImplementationOnce(() => throwError(() => new Error('refused')));
    const doc = docWith([
      unit('u1', [material('um1', 'LINK', 'Mala'), material('um2', 'LINK', 'Buena')], []),
    ]);

    const result = await lastValueFrom(
      createResourceNodes(steps, materials, input({ doc, sectionIds: { u1: 'unit-c' } })),
    );

    expect(result.total).toBe(2);
    expect(result.created).toBe(1);
    expect(result.failed).toEqual([{ title: 'Mala', messageKey: RESOURCE_MATERIAL_FAILED_KEY }]);
  });

  it('leaves out GitHub repositories and sections without a course id', async () => {
    const steps = fakeSteps([roadmapSection('unit-r', 'unit-c')]);
    const doc = docWith([
      unit(
        'u1',
        [material('gh', 'GITHUB_REPO', 'Repo')],
        [subsection('s1', [material('m1', 'LINK', 'L')])],
      ),
    ]);

    const result = await lastValueFrom(
      createResourceNodes(steps, fakeMaterials(), input({ doc, sectionIds: { u1: 'unit-c' } })),
    );

    expect(result).toEqual({ total: 0, created: 0, failed: [] });
    expect(steps.createContentNode).not.toHaveBeenCalled();
  });
});
