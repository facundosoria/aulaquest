import { describe, expect, it } from 'vitest';

import { ChallengeType } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import type { CourseBaseResponse } from '../course-base.models';
import type { CreateCourseCohortRequest } from '../course-cohort.models';

import { idempotencyKey, IDEMPOTENCY_KEY_MAX_LENGTH } from './course-import.api.models';
import {
  buildCourseImportRequest,
  buildExpectedSteps,
  documentCounts,
  documentOfPayload,
  mapChallengeToMotor,
  mapDocumentToForm,
  mapPracticalRequest,
  mapRoadmapNode,
  mapTheoryQuestion,
  splitTheoryPoints,
  type CourseImportProfessorOption,
} from './course-import.mapper';
import {
  COURSE_IMPORT_FORMAT,
  type CourseImportDocument,
  type ImportPracticalChallenge,
  type ImportTheoryQuestion,
} from './course-import.schema';

const IMPORT_ID = '3f2b8d6e-6c1a-4f5e-9d0a-1b2c3d4e5f60';

const DOC: CourseImportDocument = {
  format: COURSE_IMPORT_FORMAT,
  subject: { name: 'Programación IV', shortName: 'Prog IV', shortDescription: 'Desarrollo web.' },
  cohort: {
    displayName: 'Cohorte 2027',
    shortDescription: 'Corta',
    longDescription: 'Larga',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    modality: 'PRESENTIAL',
    startTime: '19:00',
    endTime: '22:00',
    classroom: 'A-101',
    maxStudents: 30,
    enrollmentStartDate: '2027-02-01',
    enrollmentDeadline: '2027-02-20',
    color: '#1E88E5',
    tags: ['web', 'angular'],
    visibility: 'PRIVATE',
    gitOrganization: 'org-tpi',
    aiEnabled: true,
    professors: ['docente@example.edu', 'nadie@example.edu'],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [
            { ref: 'm1', type: 'LINK', title: 'Guia', url: 'https://angular.dev' },
            { ref: 'g1', type: 'GITHUB_REPO', title: 'Repo', url: 'https://github.com/a/b' },
          ],
          quizzes: [],
          pendingFiles: [{ name: 'guia.pdf' }],
        },
      ],
      challenges: [
        {
          ref: 'd1',
          type: 'THEORETICAL',
          title: 'Teorico',
          difficulty: 'BASIC',
          retries: 2,
          approvalThreshold: 60,
          questions: [
            {
              ref: 'tq1',
              type: 'MULTIPLE_CHOICE',
              statement: 'Cual decorador?',
              options: [
                { text: ' Component ', correct: true },
                { text: 'Injectable', correct: false },
                { text: 'Pipe', correct: false },
              ],
            },
            { ref: 'tq2', type: 'TRUE_FALSE', statement: 'Angular es un framework', answer: true },
            { ref: 'tq3', type: 'SHORT_ANSWER', statement: 'Lenguaje?', answer: 'TypeScript' },
            { ref: 'tq4', type: 'NUMERIC', statement: 'Pi', answer: 3.14, tolerance: 0.01 },
            {
              ref: 'tq5',
              type: 'OPEN_ANSWER',
              statement: 'Explique la inyeccion',
              rubric: 'Menciona el contenedor de dependencias.',
            },
          ],
        },
        {
          ref: 'p1',
          type: 'PRACTICAL',
          title: 'Practico',
          description: 'Descripcion',
          difficulty: 'MEDIUM',
          retries: 3,
          approvalThreshold: 70,
          statement: 'Implemente un CRUD.',
          language: 'JAVA',
          technologies: ['java'],
          stack: 'spring-boot',
          frontend: 'angular',
          persistence: 'h2',
        },
      ],
    },
  ],
};

const COURSE_BASES: CourseBaseResponse[] = [
  {
    id: 'base-prog',
    institutionId: 'inst',
    name: 'Programacion IV',
    shortName: 'Prog IV',
    createdAt: '',
  },
  { id: 'base-bd', institutionId: 'inst', name: 'Bases de datos', createdAt: '' },
];

const PROFESSORS: CourseImportProfessorOption[] = [
  { id: 'prof-1', name: 'Ana', email: 'Docente@Example.edu' },
  { id: 'prof-2', name: 'Luis', email: 'otro@example.edu' },
];

describe('mapDocumentToForm', () => {
  it('matches the subject by name or short name, ignoring accents and case', () => {
    const byAccentedName = mapDocumentToForm(DOC, { courseBases: COURSE_BASES, professors: [] });
    expect(byAccentedName.subject).toEqual({ kind: 'single', id: 'base-prog' });
    expect(byAccentedName.patch.courseBaseId).toBe('base-prog');

    const docShortName = mapDocumentToForm(
      { ...DOC, subject: { name: 'Otro nombre', shortName: 'programacion iv' } },
      { courseBases: [COURSE_BASES[0]], professors: [] },
    );
    expect(docShortName.subject).toEqual({ kind: 'single', id: 'base-prog' });

    const baseShortName = mapDocumentToForm(DOC, {
      courseBases: [{ ...COURSE_BASES[1], shortName: 'PROG IV' }],
      professors: [],
    });
    expect(baseShortName.subject).toEqual({ kind: 'single', id: 'base-bd' });
  });

  it('reports no subject when none matches, and leaves the course base empty', () => {
    const result = mapDocumentToForm(DOC, { courseBases: [COURSE_BASES[1]], professors: [] });
    expect(result.subject).toEqual({ kind: 'none' });
    expect(result.patch.courseBaseId).toBe('');
  });

  it('reports every candidate when more than one subject matches', () => {
    const result = mapDocumentToForm(DOC, {
      courseBases: [
        { id: 'a', institutionId: 'i', name: 'Programación IV', createdAt: '' },
        { id: 'b', institutionId: 'i', name: 'programacion iv', createdAt: '' },
      ],
      professors: [],
    });
    expect(result.subject).toEqual({ kind: 'multiple', candidateIds: ['a', 'b'] });
    expect(result.patch.courseBaseId).toBe('');
  });

  it('finds professors by email, ignoring case, and lists the emails it cannot find', () => {
    const result = mapDocumentToForm(DOC, { courseBases: COURSE_BASES, professors: PROFESSORS });
    expect(result.professors.map(professor => professor.id)).toEqual(['prof-1']);
    expect(result.unresolvedProfessorEmails).toEqual(['nadie@example.edu']);
    expect(result.patch.assignedProfessorEmails).toEqual([
      'docente@example.edu',
      'nadie@example.edu',
    ]);
  });

  it('maps the cohort fields to the modal formats', () => {
    const { patch, filledFieldCount } = mapDocumentToForm(DOC, {
      courseBases: COURSE_BASES,
      professors: PROFESSORS,
    });
    expect(patch).toEqual({
      courseBaseId: 'base-prog',
      assignedProfessorEmails: ['docente@example.edu', 'nadie@example.edu'],
      displayName: 'Cohorte 2027',
      description: 'Corta',
      longDescription: 'Larga',
      color: '#1E88E5',
      tags: 'web, angular',
      visibility: 'PRIVATE',
      gitOrganization: 'org-tpi',
      startDate: '2027-03-01',
      endDate: '2027-07-15',
      modality: 'PRESENTIAL',
      startTime: '19:00',
      endTime: '22:00',
      classroom: 'A-101',
      enrollmentStartDate: '2027-02-01',
      maxStudents: '30',
      enrollmentDeadline: '2027-02-20',
      aiEnabled: true,
    });
    expect(filledFieldCount).toBe(19);
  });

  it('leaves the optional fields empty and the professor list empty when none are given', () => {
    const minimal: CourseImportDocument = {
      ...DOC,
      cohort: {
        displayName: 'C',
        startDate: '2027-03-01',
        endDate: '2027-07-15',
        modality: 'VIRTUAL',
        tags: [],
        visibility: 'PUBLIC',
        aiEnabled: false,
        professors: [],
      },
    };
    const { patch, filledFieldCount } = mapDocumentToForm(minimal, {
      courseBases: [],
      professors: [],
    });
    expect(patch.maxStudents).toBe('');
    expect(patch.tags).toBe('');
    expect(patch.endTime).toBe('');
    expect(filledFieldCount).toBe(6);
  });
});

describe('buildCourseImportRequest', () => {
  /** The cohort the modal builds for an import, after the teacher reviewed the form. */
  const form: CreateCourseCohortRequest = {
    courseBaseId: 'base-prog',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    professorIds: ['prof-1'],
    organization: 'org-tpi',
    settings: {
      modality: 'VIRTUAL',
      displayName: 'Cohorte revisada',
      tags: ['web'],
      professors: [{ id: 'prof-1', name: 'Ana', email: 'docente@example.edu', role: 'PROFESSOR' }],
    },
    aiEnabled: false,
  };

  it('sends the import id and the document as payload, with the reviewed cohort and the subject', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    expect(request.importId).toBe(IMPORT_ID);
    expect(request.payload.format).toBe(COURSE_IMPORT_FORMAT);
    expect(request.payload.subject).toEqual({ id: 'base-prog' });
    expect(request.payload.cohort).toMatchObject({
      displayName: 'Cohorte revisada',
      startDate: '2027-03-01',
      endDate: '2027-07-15',
      modality: 'VIRTUAL',
      tags: ['web'],
      visibility: 'PRIVATE',
      gitOrganization: 'org-tpi',
      aiEnabled: false,
      professors: ['docente@example.edu'],
      professorIds: ['prof-1'],
    });
  });

  it('leaves out a cohort field the teacher emptied, instead of the document value', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    expect(request.payload.cohort).not.toHaveProperty('shortDescription');
    expect(request.payload.cohort).not.toHaveProperty('longDescription');
  });

  it('keeps the challenges and the materials, GitHub ones included, in their sections', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    const unit = request.payload.units[0];
    expect(unit.challenges.map(challenge => challenge.ref)).toEqual(['d1', 'p1']);
    expect(unit.sections[0].materials).toEqual([
      { ref: 'm1', type: 'LINK', title: 'Guia', url: 'https://angular.dev' },
      { ref: 'g1', type: 'GITHUB_REPO', title: 'Repo', url: 'https://github.com/a/b' },
    ]);
  });

  it("leaves the unit's own materials and pending files out of the payload", () => {
    const withUnitContent = {
      ...DOC,
      units: [
        {
          ...DOC.units[0],
          materials: [
            { ref: 'mu1', type: 'LINK' as const, title: 'Programa', url: 'https://angular.dev' },
          ],
          pendingFiles: [{ name: 'programa.pdf' }],
        },
        ...DOC.units.slice(1),
      ],
    } as CourseImportDocument;

    const request = buildCourseImportRequest(withUnitContent, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    const unit = request.payload.units[0];

    expect(unit).not.toHaveProperty('materials');
    expect(unit).not.toHaveProperty('pendingFiles');
    expect(unit.sections[0].materials.map(material => material.ref)).toEqual(['m1', 'g1']);
  });

  it('sends nothing that is not part of the payload: no plan, no expected steps', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    expect(request).not.toHaveProperty('plan');
    expect(request).not.toHaveProperty('expectedSteps');
  });

  it('sends the subject to create without a course base id', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { create: { name: 'Programación IV' } },
      cohort: { ...form, courseBaseId: '' },
    });
    expect(request.payload.subject).toEqual({ create: { name: 'Programación IV' } });
    expect(request.payload).not.toHaveProperty('courseBaseId');
    expect(request.payload.cohort).not.toHaveProperty('courseBaseId');
  });

  it('sends the biomes of the document, and nothing at all when it has none', () => {
    const args = { importId: IMPORT_ID, subject: { id: 'base-prog' }, cohort: form };
    const withBiomes = buildCourseImportRequest(
      { ...DOC, cohort: { ...DOC.cohort, biomes: ['DESERT', 'PIRATE_ISLAND'] } },
      args,
    );
    expect(withBiomes.payload.cohort.biomes).toEqual(['DESERT', 'PIRATE_ISLAND']);
    expect(buildCourseImportRequest(DOC, args).payload.cohort).not.toHaveProperty('biomes');
  });

  it('sends no AI block: the import only carries the cohort aiEnabled switch', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    expect(request.payload).not.toHaveProperty('ai');
  });

  it('reads back a stored payload as the same plan', () => {
    const request = buildCourseImportRequest(DOC, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: form,
    });
    expect(buildExpectedSteps(documentOfPayload(request.payload))).toEqual(buildExpectedSteps(DOC));
  });
});

describe('buildExpectedSteps', () => {
  it('lists the steps Courses expects, in execution order, without the roadmap sync', () => {
    expect(buildExpectedSteps(DOC)).toEqual([
      'material:m1',
      'github:g1',
      'challenge:d1',
      'theory-item:tq1',
      'theory-item:tq2',
      'theory-item:tq3',
      'theory-item:tq4',
      'theory-item:tq5',
      'theory-content:d1',
      'roadmap-node:d1',
      'publish:d1',
      'challenge:p1',
      'practical:p1',
      'roadmap-node:p1',
      'publish:p1',
    ]);
  });

  it('ends with the publication of the last challenge: there are no AI steps', () => {
    expect(buildExpectedSteps(DOC).at(-1)).toBe('publish:p1');
  });

  it('plans the publication of every challenge right after its roadmap node', () => {
    const keys = buildExpectedSteps(DOC);
    for (const ref of ['d1', 'p1']) {
      expect(keys.indexOf(`publish:${ref}`)).toBe(keys.indexOf(`roadmap-node:${ref}`) + 1);
    }
  });

  it('sends the lives policy to the node only when the challenge has one', () => {
    const challenge = DOC.units[0].challenges[0];
    expect(mapRoadmapNode(challenge, 'ch-1', 1)).not.toHaveProperty('livesPolicy');
    expect(mapRoadmapNode({ ...challenge, livesPolicy: 'RECOVERY' }, 'ch-1', 1)).toMatchObject({
      livesPolicy: 'RECOVERY',
    });
  });

  it('keeps the lives policy of a challenge in the import payload', () => {
    const doc: CourseImportDocument = {
      ...DOC,
      units: [
        {
          ...DOC.units[0],
          challenges: [{ ...DOC.units[0].challenges[0], livesPolicy: 'RECOVERY' }],
        },
      ],
    };
    const request = buildCourseImportRequest(doc, {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: { courseBaseId: 'base-prog', startDate: '2027-03-01', endDate: '2027-07-15' },
    });
    expect(request.payload.units[0].challenges[0].livesPolicy).toBe('RECOVERY');
    expect(documentOfPayload(request.payload).units[0].challenges[0].livesPolicy).toBe('RECOVERY');
  });

  it('creates the roadmap node on: it waits for the publication of its challenge', () => {
    expect(mapRoadmapNode(DOC.units[0].challenges[0], 'ch-1', 1)).toMatchObject({
      challengeId: 'ch-1',
      mandatory: true,
      available: true,
    });
  });

  it('lists the quizzes of a section as quiz steps', () => {
    const withQuiz: CourseImportDocument = {
      ...DOC,
      units: [
        {
          ...DOC.units[0],
          sections: [
            {
              ...DOC.units[0].sections[0],
              quizzes: [
                {
                  ref: 'q1',
                  title: 'Repaso',
                  questions: [{ ref: 'qq1', text: '¿?', options: [{ text: 'Sí', correct: true }] }],
                },
              ],
            },
          ],
        },
      ],
    };
    expect(buildExpectedSteps(withQuiz)).toContain('quiz:q1');
  });
});

describe('mapTheoryQuestion', () => {
  const question = (
    q: Partial<ImportTheoryQuestion> & Pick<ImportTheoryQuestion, 'type'>,
  ): ImportTheoryQuestion => ({ ref: 'x', statement: 'Enunciado', ...q });

  it('maps a single-answer MULTIPLE_CHOICE to correctIndex', () => {
    const body = mapTheoryQuestion(
      question({
        type: 'MULTIPLE_CHOICE',
        options: [
          { text: ' a ', correct: false },
          { text: 'b', correct: true },
        ],
      }),
    );
    expect(body).toEqual({
      statement: 'Enunciado',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['a', 'b'] },
      criterion: { correctIndex: 1 },
    });
  });

  it('maps a multi-answer MULTIPLE_CHOICE with all-or-nothing scoring, as the editor does', () => {
    const body = mapTheoryQuestion(
      question({
        type: 'MULTIPLE_CHOICE',
        options: [
          { text: 'a', correct: true },
          { text: 'b', correct: false },
          { text: 'c', correct: true },
        ],
      }),
    );
    expect(body.payload).toEqual({ options: ['a', 'b', 'c'], multipleAnswers: true });
    expect(body.criterion).toEqual({
      correctIndex: 0,
      correctIndexes: [0, 2],
      scoring: { mode: 'ALL_OR_NOTHING', floor: 0 },
    });
  });

  it('maps TRUE_FALSE to correctValue', () => {
    expect(mapTheoryQuestion(question({ type: 'TRUE_FALSE', answer: false }))).toEqual({
      statement: 'Enunciado',
      type: 'TRUE_FALSE',
      payload: {},
      criterion: { correctValue: false },
    });
  });

  it('maps SHORT_ANSWER to the list of accepted answers', () => {
    expect(
      mapTheoryQuestion(question({ type: 'SHORT_ANSWER', answer: ' TypeScript ' })).criterion,
    ).toEqual({ answers: ['TypeScript'] });
    expect(mapTheoryQuestion(question({ type: 'SHORT_ANSWER', answer: '  ' })).criterion).toEqual({
      answers: [],
    });
  });

  it('maps NUMERIC to expected_value and tolerance, as the editor sends them', () => {
    expect(
      mapTheoryQuestion(question({ type: 'NUMERIC', answer: 3.14, tolerance: 0.01 })),
    ).toMatchObject({
      type: 'NUMERIC',
      payload: {},
      criterion: { expected_value: 3.14, tolerance: 0.01 },
    });
    expect(mapTheoryQuestion(question({ type: 'NUMERIC', answer: 2 })).criterion).toEqual({
      expected_value: 2,
      tolerance: 0,
    });
  });

  it('maps OPEN_ANSWER to the rubric, and sends the AI switch only when given', () => {
    const withRubric = mapTheoryQuestion(question({ type: 'OPEN_ANSWER', rubric: 'Criterio' }), {
      aiCorrection: true,
    });
    expect(withRubric).toEqual({
      statement: 'Enunciado',
      type: 'OPEN_ANSWER',
      payload: {},
      criterion: { rubric: 'Criterio' },
      aiCorrection: true,
    });

    const bare = mapTheoryQuestion(question({ type: 'OPEN_ANSWER' }));
    expect(bare).not.toHaveProperty('criterion');
    expect(bare).not.toHaveProperty('aiCorrection');
  });
});

describe('mapChallengeToMotor', () => {
  it('always asks the Motor not to publish, in the cohort', () => {
    expect(mapChallengeToMotor(DOC.units[0].challenges[0], 'cohort-1')).toEqual({
      title: 'Teorico',
      description: '',
      type: 'THEORETICAL',
      difficulty: 'BASIC',
      retries: 2,
      approvalThreshold: 60,
      autoPublish: false,
      courseCohortId: 'cohort-1',
    });
  });

  it('uses the statement as the description of a practical challenge without one', () => {
    const practical = DOC.units[0].challenges[1];
    expect(mapChallengeToMotor(practical, 'cohort-1').description).toBe('Descripcion');
    expect(
      mapChallengeToMotor({ ...practical, description: undefined }, 'cohort-1').description,
    ).toBe('Implemente un CRUD.');
  });
});

describe('mapPracticalRequest', () => {
  const practical = DOC.units[0].challenges[1];
  if (practical.type !== 'PRACTICAL') throw new Error('fixture');

  it('mirrors the practical create body, with upper-case enums', () => {
    expect(
      mapPracticalRequest(practical, {
        challengeId: 'ch-1',
        courseId: 'base-prog',
        courseCohortId: 'cohort-1',
      }),
    ).toEqual({
      challengeId: 'ch-1',
      courseId: 'base-prog',
      courseCohortId: 'cohort-1',
      type: ChallengeType.AlgorithmsWithAutomaticTests,
      title: 'Practico',
      statement: 'Implemente un CRUD.',
      difficulty: 'MEDIUM',
      language: 'JAVA',
      frontendKind: 'ANGULAR',
      technologies: ['java'],
      stackId: 'spring-boot',
      persistenceKind: 'H2',
    });
  });

  it('sends the C# stack of a practical with the csharp technology in its catalog form', () => {
    const body = mapPracticalRequest(
      {
        ...practical,
        language: 'CSHARP',
        technologies: ['CSharp'],
        stack: 'aspnet-core',
        frontend: 'none',
        persistence: 'none',
      },
      { challengeId: 'ch-2', courseId: 'c', courseCohortId: 'k' },
    );
    expect(body).toEqual(
      expect.objectContaining({
        language: 'CSHARP',
        technologies: ['csharp'],
        stackId: 'aspnet-core',
      }),
    );
    expect(body).not.toHaveProperty('frontendKind');
    expect(body).not.toHaveProperty('persistenceKind');
  });

  it('sends the language in upper case whatever the document spelled', () => {
    const body = mapPracticalRequest(
      { ...practical, language: 'java', technologies: ['Java'] },
      { challengeId: 'ch-1', courseId: 'c', courseCohortId: 'k' },
    );
    expect(body).toEqual(expect.objectContaining({ language: 'JAVA', technologies: ['java'] }));
  });

  it('uses the document practicalType as the modality', () => {
    const body = mapPracticalRequest(
      { ...practical, practicalType: ChallengeType.SqlQuery },
      { challengeId: 'ch-1', courseId: 'c', courseCohortId: 'k' },
    );
    expect(body.type).toBe(ChallengeType.SqlQuery);
  });

  it('leaves out a frontend or persistence that is none', () => {
    const body = mapPracticalRequest(
      { ...practical, frontend: 'none', persistence: 'none' },
      { challengeId: 'ch-1', courseId: 'c', courseCohortId: 'k' },
    );
    expect(body).not.toHaveProperty('frontendKind');
    expect(body).not.toHaveProperty('persistenceKind');
  });
});

describe('splitTheoryPoints', () => {
  it('splits 100 in cents, so the points add up exactly', () => {
    const points = splitTheoryPoints(3);
    expect(points).toEqual([33.34, 33.33, 33.33]);
    expect(Math.round(points.reduce((sum, p) => sum + p * 100, 0))).toBe(10000);
    expect(splitTheoryPoints(0)).toEqual([]);
  });
});

describe('idempotencyKey', () => {
  it('builds the key from the import id and the suffix', () => {
    expect(idempotencyKey(IMPORT_ID, 'd1')).toBe(`imp-${IMPORT_ID}-d1`);
  });

  it('refuses a key longer than the backend accepts', () => {
    expect(() => idempotencyKey(IMPORT_ID, 'x'.repeat(IDEMPOTENCY_KEY_MAX_LENGTH))).toThrow(
      RangeError,
    );
  });

  it('refuses a key with characters outside printable ASCII', () => {
    expect(() => idempotencyKey(IMPORT_ID, 'ñandú')).toThrow(RangeError);
  });
});

describe('practical template in the payload', () => {
  const template = {
    starterFiles: [
      {
        path: 'src/main/java/ar/edu/utn/Sumar.java',
        content: 'package ar.edu.utn;\n\npublic class Sumar {\n    // TODO\n}\n',
      },
    ],
    visibleTests: [],
    hiddenTests: [
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/SumarHiddenTest.java',
        content:
          'package ar.edu.utn.hidden;\n\nclass SumarHiddenTest {\n    @Test\n    void suma() {}\n}\n',
      },
    ],
  };
  const practical: ImportPracticalChallenge = {
    ref: 'p1',
    type: 'PRACTICAL',
    title: 'Sumar',
    difficulty: 'BASIC',
    retries: 0,
    approvalThreshold: 50,
    statement: 'Enunciado.',
    language: 'JAVA',
    technologies: ['java'],
    template,
  };
  const docWith = (challenge: ImportPracticalChallenge): CourseImportDocument => ({
    ...DOC,
    units: [
      {
        ref: 'u1',
        name: 'Unidad uno',
        isVisible: true,
        materials: [],
        pendingFiles: [],
        sections: [],
        challenges: [challenge],
      },
    ],
  });
  const formRequest = {
    courseBaseId: 'base-prog',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    professorIds: ['prof-1'],
    organization: 'org-tpi',
    settings: { modality: 'VIRTUAL', displayName: 'Cohorte revisada', tags: [], professors: [] },
    aiEnabled: false,
  } as CreateCourseCohortRequest;

  it('sends the template of a practical challenge with the payload, in the document keys', () => {
    const request = buildCourseImportRequest(docWith(practical), {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: formRequest,
    });
    const sent = request.payload.units[0].challenges[0] as ImportPracticalChallenge;
    expect(sent.template).toEqual(template);
  });

  it('sends no template for a practical challenge that has none', () => {
    const request = buildCourseImportRequest(docWith({ ...practical, template: undefined }), {
      importId: IMPORT_ID,
      subject: { id: 'base-prog' },
      cohort: formRequest,
    });
    expect(request.payload.units[0].challenges[0]).not.toHaveProperty('template');
  });

  it('keeps the body of the practical provisioning free of the template', () => {
    const body = mapPracticalRequest(practical, {
      challengeId: 'motor-1',
      courseId: 'course-1',
      courseCohortId: 'cohort-1',
    });
    expect(body).not.toHaveProperty('template');
  });
});

describe('documentCounts', () => {
  it('counts units, sections and challenges by type, for the summary of an agent import', () => {
    const unit = (
      ref: string,
      challenges: CourseImportDocument['units'][number]['challenges'],
    ): CourseImportDocument['units'][number] => ({
      ref,
      name: `Unidad ${ref}`,
      isVisible: true,
      challenges,
      materials: [],
      pendingFiles: [],
      sections: [
        {
          ref: `${ref}-s1`,
          name: 'Sección 1',
          isVisible: true,
          materials: [],
          quizzes: [],
          pendingFiles: [],
        },
        {
          ref: `${ref}-s2`,
          name: 'Sección 2',
          isVisible: true,
          materials: [],
          quizzes: [],
          pendingFiles: [],
        },
      ],
    });
    const theory = DOC.units[0].challenges.find(challenge => challenge.type === 'THEORETICAL');
    const practical = DOC.units[0].challenges.find(challenge => challenge.type === 'PRACTICAL');
    if (!theory || !practical) throw new Error('the fixture has both challenge types');

    const counts = documentCounts({
      ...DOC,
      units: [unit('u1', [theory, practical]), unit('u2', [])],
    });

    expect(counts).toEqual({
      units: 2,
      sections: 4,
      theoreticalChallenges: 1,
      practicalChallenges: 1,
    });
  });
});
