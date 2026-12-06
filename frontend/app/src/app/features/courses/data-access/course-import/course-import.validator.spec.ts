import { describe, expect, it, vi } from 'vitest';

import { containsHtml, stripJavaComments, validateCourseImport } from './course-import.validator';
import {
  COURSE_IMPORT_TEXT_LIMITS,
  CourseImportDocument,
  CourseImportIssue,
} from './course-import.schema';

/** A document that passes every rule; each test breaks one thing in a copy of it. */
const VALID: CourseImportDocument = {
  format: 'tpi.course-create/v1',
  subject: {
    name: 'Programacion IV',
    shortName: 'Prog IV',
    shortDescription: 'Desarrollo web.',
    longDescription: 'Materia practica.',
  },
  cohort: {
    displayName: 'Cohorte 2027',
    shortDescription: 'Cursada 2027.',
    longDescription: 'Cursada anual.',
    startDate: '2027-03-01',
    endDate: '2027-07-15',
    modality: 'PRESENTIAL',
    startTime: '19:00',
    endTime: '22:00',
    classroom: 'Lab 3',
    maxStudents: 30,
    enrollmentStartDate: '2027-01-15',
    enrollmentDeadline: '2027-02-28',
    color: '#1E88E5',
    tags: ['web'],
    visibility: 'PRIVATE',
    gitOrganization: 'tpi-org',
    aiEnabled: true,
    professors: ['docente@example.edu'],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad uno',
      description: 'Fundamentos.',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      sections: [
        {
          ref: 'u1s1',
          name: 'Componentes',
          isVisible: true,
          materials: [
            { ref: 'm1', type: 'LINK', title: 'Guia', url: 'https://angular.dev/guide' },
            {
              ref: 'm2',
              type: 'VIDEO_EXTERNAL',
              title: 'Video',
              url: 'https://www.youtube.com/watch?v=x',
            },
            { ref: 'm3', type: 'GITHUB_REPO', title: 'Repo', url: 'https://github.com/org/repo' },
          ],
          quizzes: [
            {
              ref: 'c1',
              title: 'Repaso',
              questions: [
                {
                  ref: 'qz1',
                  text: 'Cual decorador?',
                  options: [
                    { text: 'Component', correct: true },
                    { text: 'Injectable', correct: false },
                  ],
                },
              ],
            },
          ],
          pendingFiles: [{ name: 'guia.pdf', description: 'Se sube aparte.' }],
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
              statement: 'Cual?',
              options: [
                { text: 'A', correct: true },
                { text: 'B', correct: false },
              ],
            },
            { ref: 'tq2', type: 'TRUE_FALSE', statement: 'Verdadero?', answer: false },
            {
              ref: 'tq3',
              type: 'SHORT_ANSWER',
              statement: 'Nombra el decorador.',
              answer: 'Injectable',
            },
            { ref: 'tq4', type: 'NUMERIC', statement: 'Cuanto?', answer: 1, tolerance: 0 },
            { ref: 'tq5', type: 'OPEN_ANSWER', statement: 'Explica.', rubric: 'Criterios.' },
          ],
        },
        {
          ref: 'd2',
          type: 'PRACTICAL',
          title: 'API',
          difficulty: 'MEDIUM',
          retries: 3,
          approvalThreshold: 70,
          statement: 'Implementa una API.',
          language: 'JAVA',
          technologies: ['java', 'h2'],
          stack: 'spring-boot-jpa-h2',
          frontend: null,
          persistence: 'H2',
        },
      ],
    },
  ],
};

/** Copy of VALID with one change at a path such as `units[0].sections[0].ref`. */
function edit(change: (doc: Record<string, unknown>) => void): CourseImportIssue[] {
  const doc = JSON.parse(JSON.stringify(VALID)) as Record<string, unknown>;
  change(doc);
  return validateCourseImport(doc as unknown as CourseImportDocument);
}

/** Sets (or removes, with `undefined`) the value at a dotted and indexed path. */
function setAt(doc: Record<string, unknown>, path: string, value: unknown): void {
  const tokens = path.match(/[^.[\]]+/g) ?? [];
  const last = tokens.pop() ?? '';
  let node: Record<string, unknown> = doc;
  for (const token of tokens) node = node[token] as Record<string, unknown>;
  if (value === undefined) delete node[last];
  else node[last] = value;
}

/** Copy of VALID whose practical challenge (the second one) takes the given values. */
function withPracticalFields(fields: Record<string, unknown>): CourseImportIssue[] {
  return edit(doc => {
    const unit = (doc['units'] as Record<string, unknown>[])[0];
    const challenge = (unit['challenges'] as Record<string, unknown>[])[1];
    Object.assign(challenge, fields);
  });
}

/** Runs one change against a path of VALID. */
function change(path: string, value: unknown): CourseImportIssue[] {
  return edit(doc => setAt(doc, path, value));
}

function expectIssue(issues: readonly CourseImportIssue[], path: string, code: string): void {
  expect(issues).toEqual(expect.arrayContaining([expect.objectContaining({ path, code })]));
}

function practical(index: number): Record<string, unknown> {
  return {
    ref: `p${index}`,
    type: 'PRACTICAL',
    title: `Practico ${index}`,
    difficulty: 'BASIC',
    retries: 0,
    approvalThreshold: 50,
    statement: 'Enunciado.',
    language: 'JAVA',
    technologies: ['java'],
  };
}

describe('validateCourseImport', () => {
  it('accepts a valid document', () => {
    expect(validateCourseImport(VALID)).toEqual([]);
  });

  it('maps canonical paths through pathOf', () => {
    const doc = JSON.parse(JSON.stringify(VALID)) as Record<string, unknown>;
    setAt(doc, 'units[0].name', 'ab');
    const issues = validateCourseImport(doc as unknown as CourseImportDocument, path =>
      path.replace('units', 'unidades'),
    );
    expectIssue(issues, 'unidades[0].name', 'TOO_SHORT');
  });

  describe('document', () => {
    it('requires format', () => {
      expectIssue(change('format', undefined), 'format', 'REQUIRED');
    });

    it('refuses another format', () => {
      expectIssue(change('format', 'tpi.course-create/v2'), 'format', 'UNSUPPORTED_FORMAT');
    });

    it('requires subject', () => {
      expectIssue(change('subject', undefined), 'subject', 'REQUIRED');
    });

    it('requires subject.name', () => {
      expectIssue(change('subject.name', undefined), 'subject.name', 'REQUIRED');
    });

    it('requires cohort', () => {
      expectIssue(change('cohort', undefined), 'cohort', 'REQUIRED');
    });

    it('treats a missing units key as an empty list: a course with no units is valid', () => {
      expect(change('units', undefined).filter(issue => issue.path === 'units')).toEqual([]);
    });

    it('accepts more units, sections and challenges than the old caps', () => {
      const units = Array.from({ length: 40 }, (_, unitIndex) => ({
        ref: `x${unitIndex}`,
        name: 'Unidad',
        isVisible: true,
        materials: [],
        pendingFiles: [],
        sections: Array.from({ length: 4 }, (_, sectionIndex) => ({
          ref: `x${unitIndex}s${sectionIndex}`,
          name: 'Seccion',
          isVisible: true,
          materials: [],
          quizzes: [],
          pendingFiles: [],
        })),
        challenges: Array.from({ length: 3 }, (_, challengeIndex) => practical(challengeIndex)),
      }));

      expect(change('units', units).filter(issue => issue.code === 'LIMIT_EXCEEDED')).toEqual([]);
    });

    it('refuses a value of the wrong type', () => {
      expectIssue(change('cohort.tags', 'web'), 'cohort.tags', 'INVALID_TYPE');
    });
  });

  describe('cohort', () => {
    it('refuses an invalid modality', () => {
      expectIssue(change('cohort.modality', 'FOO'), 'cohort.modality', 'INVALID_ENUM');
    });

    it('refuses an invalid visibility', () => {
      expectIssue(change('cohort.visibility', 'OPEN'), 'cohort.visibility', 'INVALID_ENUM');
    });

    it('refuses a date that is not YYYY-MM-DD', () => {
      expectIssue(change('cohort.startDate', '01/03/2027'), 'cohort.startDate', 'INVALID_DATE');
    });

    it('refuses a date that does not exist in the calendar', () => {
      expectIssue(change('cohort.startDate', '2027-02-30'), 'cohort.startDate', 'INVALID_DATE');
    });

    it('refuses a time that is not HH:mm', () => {
      expectIssue(change('cohort.startTime', '7:00'), 'cohort.startTime', 'INVALID_TIME');
    });

    it('refuses an end date that is not after the start date', () => {
      expectIssue(change('cohort.endDate', '2027-03-01'), 'cohort.endDate', 'DATE_ORDER');
    });

    it('refuses an enrollment start after the enrollment deadline', () => {
      expectIssue(
        change('cohort.enrollmentStartDate', '2027-03-01'),
        'cohort.enrollmentDeadline',
        'DATE_ORDER',
      );
    });

    it('refuses an end time that is not after the start time', () => {
      expectIssue(change('cohort.endTime', '19:00'), 'cohort.endTime', 'DATE_ORDER');
    });

    it('refuses a student limit below one', () => {
      expectIssue(change('cohort.maxStudents', 0), 'cohort.maxStudents', 'OUT_OF_RANGE');
    });

    it('refuses a student limit that is not an integer', () => {
      expectIssue(change('cohort.maxStudents', 2.5), 'cohort.maxStudents', 'NOT_INTEGER');
    });

    it('gives the bounds of an out of range student limit', () => {
      expect(change('cohort.maxStudents', 0)).toEqual([
        expect.objectContaining({
          path: 'cohort.maxStudents',
          code: 'OUT_OF_RANGE',
          params: { min: 1, max: COURSE_IMPORT_TEXT_LIMITS.maxStudents },
        }),
      ]);
    });

    it('refuses a display name longer than the cohort limit', () => {
      const max = COURSE_IMPORT_TEXT_LIMITS.cohortDisplayName;
      const issues = change('cohort.displayName', 'x'.repeat(max + 1));
      expect(issues).toEqual([
        expect.objectContaining({
          path: 'cohort.displayName',
          code: 'TOO_LONG',
          params: { max },
        }),
      ]);
    });

    it('refuses a color that is not #RRGGBB', () => {
      expectIssue(change('cohort.color', 'azul'), 'cohort.color', 'INVALID_COLOR');
    });

    it('refuses a professor who is not an email address', () => {
      expectIssue(
        change('cohort.professors[0]', 'docente'),
        'cohort.professors[0]',
        'INVALID_EMAIL',
      );
    });
  });

  describe('rules the backend also checks', () => {
    const DAY = 86_400_000;

    it('refuses a cohort start before today and accepts one on today', () => {
      const doc = JSON.parse(JSON.stringify(VALID)) as Record<string, unknown>;
      (doc['cohort'] as Record<string, unknown>)['startDate'] = '2027-03-01';
      const today = Date.UTC(2027, 2, 1);

      const onToday = validateCourseImport(
        doc as unknown as CourseImportDocument,
        undefined,
        today,
      );
      expect(onToday.filter(issue => issue.path === 'cohort.startDate')).toEqual([]);

      const later = validateCourseImport(
        doc as unknown as CourseImportDocument,
        undefined,
        today + DAY,
      );
      expectIssue(later, 'cohort.startDate', 'DATE_IN_PAST');
      expect(later.filter(issue => issue.code === 'DATE_ORDER')).toEqual([]);
    });

    it('takes today in Cordoba, not in the zone of the browser', () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      try {
        // 02:30 UTC on 1 March is still 23:30 on 28 February in Cordoba (UTC-3).
        vi.setSystemTime(new Date('2027-03-01T02:30:00Z'));
        const startingOn = (startDate: string): CourseImportIssue[] =>
          change('cohort.startDate', startDate).filter(issue => issue.path === 'cohort.startDate');
        expect(startingOn('2027-02-28')).toEqual([]);
        expectIssue(startingOn('2027-02-27'), 'cohort.startDate', 'DATE_IN_PAST');
      } finally {
        vi.useRealTimers();
      }
    });

    it('refuses an enrollment deadline after the end date', () => {
      expectIssue(
        change('cohort.enrollmentDeadline', '2027-08-01'),
        'cohort.enrollmentDeadline',
        'DATE_ORDER',
      );
    });

    it('names the related field in a DATE_ORDER issue, in the keys of the document', () => {
      expect(change('cohort.endDate', '2027-03-01')).toEqual([
        expect.objectContaining({
          path: 'cohort.endDate',
          code: 'DATE_ORDER',
          params: { field: 'cohort.startDate' },
        }),
      ]);
      expect(change('cohort.endTime', '19:00')).toEqual([
        expect.objectContaining({
          path: 'cohort.endTime',
          code: 'DATE_ORDER',
          params: { field: 'cohort.startTime' },
        }),
      ]);
      expect(change('cohort.enrollmentStartDate', '2027-03-01')).toEqual([
        expect.objectContaining({
          path: 'cohort.enrollmentDeadline',
          code: 'DATE_ORDER',
          params: { field: 'cohort.enrollmentStartDate' },
        }),
      ]);
      expect(change('cohort.enrollmentDeadline', '2027-08-01')).toEqual([
        expect.objectContaining({
          path: 'cohort.enrollmentDeadline',
          code: 'DATE_ORDER',
          params: { field: 'cohort.endDate' },
        }),
      ]);
    });

    it('gives the start-before-today issue no related field', () => {
      const doc = JSON.parse(JSON.stringify(VALID)) as Record<string, unknown>;
      (doc['cohort'] as Record<string, unknown>)['startDate'] = '2020-01-01';
      const issues = validateCourseImport(doc as unknown as CourseImportDocument);
      expect(issues).toEqual([
        expect.objectContaining({ path: 'cohort.startDate', code: 'DATE_IN_PAST' }),
      ]);
      expect(issues[0].params).toBeUndefined();
    });

    it('refuses more than ten options, with the maximum as its param', () => {
      const options = Array.from({ length: 11 }, (_, i) => ({ text: `Op ${i}`, correct: i === 0 }));
      expect(change(`units[0].sections[0].quizzes[0].questions[0].options`, options)).toEqual(
        expect.arrayContaining([
          expect.objectContaining({
            path: `units[0].sections[0].quizzes[0].questions[0].options`,
            code: 'LIMIT_EXCEEDED',
            params: { max: 10 },
          }),
        ]),
      );
    });

    it('limits a quiz question text to 1000 characters', () => {
      expect(change(`units[0].sections[0].quizzes[0].questions[0].text`, 'x'.repeat(1000))).toEqual(
        [],
      );
      expectIssue(
        change(`units[0].sections[0].quizzes[0].questions[0].text`, 'x'.repeat(1001)),
        `units[0].sections[0].quizzes[0].questions[0].text`,
        'TOO_LONG',
      );
    });

    it('limits an option text to 500 characters', () => {
      const options = [
        { text: 'x'.repeat(500), correct: true },
        { text: 'B', correct: false },
      ];
      expect(change(`units[0].sections[0].quizzes[0].questions[0].options`, options)).toEqual([]);
      options[0] = { text: 'x'.repeat(501), correct: true };
      expectIssue(
        change(`units[0].sections[0].quizzes[0].questions[0].options`, options),
        `units[0].sections[0].quizzes[0].questions[0].options[0].text`,
        'TOO_LONG',
      );
    });

    it('limits a theoretical question statement to 1000 and keeps the 20000 of a practical statement', () => {
      expectIssue(
        change('units[0].challenges[0].questions[0].statement', 'x'.repeat(1001)),
        'units[0].challenges[0].questions[0].statement',
        'TOO_LONG',
      );
      expect(withPracticalFields({ statement: 'x'.repeat(1500) })).toEqual(
        expect.not.arrayContaining([
          expect.objectContaining({ path: 'units[0].challenges[1].statement' }),
        ]),
      );
    });
  });

  describe('HTML detection', () => {
    it.each([
      'List<Object> y Optional<Button> en Java',
      'Map<A> y Pair<I>',
      'List<Input>',
      'Map<K, V>',
      'a < b',
      'List<String>',
    ])('accepts generic syntax as plain text: %s', text => {
      expect(containsHtml(text)).toBe(false);
    });

    it.each([
      '<script>x</script>',
      'texto <b>x</b>',
      'texto<b>x</b>',
      'x<script>alert(1)</script>',
      'a<img src=x onerror=1>',
      'x<br/>',
      '<A HREF=x>',
      '<!-- x -->',
      '<!doctype html>',
      '</div>',
      'List<object>',
    ])('refuses HTML: %s', text => {
      expect(containsHtml(text)).toBe(true);
    });
  });

  describe('text', () => {
    it('refuses HTML in any text field', () => {
      expectIssue(
        change('subject.longDescription', '<b>negrita</b>'),
        'subject.longDescription',
        'HTML_NOT_ALLOWED',
      );
    });

    it('allows a plain less-than sign that is not followed by a letter', () => {
      expect(change('subject.longDescription', 'x < 3 y 4 > 2')).toEqual([]);
    });

    it('allows generic types and comparisons written in code', () => {
      expect(
        change('subject.longDescription', 'Devolver List<String> o Map<K, V> cuando a<b'),
      ).toEqual([]);
    });

    it('refuses a script tag and an HTML comment', () => {
      expectIssue(
        change('subject.longDescription', '<script>alert(1)</script>'),
        'subject.longDescription',
        'HTML_NOT_ALLOWED',
      );
      expectIssue(
        change('subject.longDescription', 'texto <!-- oculto -->'),
        'subject.longDescription',
        'HTML_NOT_ALLOWED',
      );
    });

    it('refuses a unit name shorter than the minimum', () => {
      expect(change('units[0].name', 'ab')).toEqual([
        expect.objectContaining({ path: 'units[0].name', code: 'TOO_SHORT', params: { min: 3 } }),
      ]);
    });

    it.each(['AB', '  AB  '])('refuses a challenge title %j shorter than the minimum', title => {
      expect(change('units[0].challenges[0].title', title)).toEqual([
        expect.objectContaining({
          path: 'units[0].challenges[0].title',
          code: 'TOO_SHORT',
          params: { min: 3 },
        }),
      ]);
    });

    it('refuses a title longer than the limit', () => {
      expectIssue(
        change('units[0].challenges[0].title', 'x'.repeat(201)),
        'units[0].challenges[0].title',
        'TOO_LONG',
      );
    });

    it('refuses a statement longer than the limit', () => {
      expectIssue(
        change('units[0].challenges[1].statement', 'x'.repeat(20001)),
        'units[0].challenges[1].statement',
        'TOO_LONG',
      );
    });

    it('refuses a missing required statement', () => {
      expectIssue(
        change('units[0].challenges[1].statement', undefined),
        'units[0].challenges[1].statement',
        'REQUIRED',
      );
    });
  });

  describe('references', () => {
    it('refuses a reference with characters outside the pattern', () => {
      expectIssue(change('units[0].ref', 'u 1'), 'units[0].ref', 'INVALID_REF');
    });

    it('refuses a reference longer than 32 characters', () => {
      expectIssue(change('units[0].ref', 'x'.repeat(33)), 'units[0].ref', 'INVALID_REF');
    });

    it('refuses a reference used twice in the document', () => {
      expectIssue(
        change('units[0].sections[0].ref', 'u1'),
        'units[0].sections[0].ref',
        'DUPLICATE_REF',
      );
    });

    it('requires a reference on a question', () => {
      expectIssue(
        change('units[0].challenges[0].questions[0].ref', undefined),
        'units[0].challenges[0].questions[0].ref',
        'REQUIRED',
      );
    });
  });

  describe('materials', () => {
    it('refuses a URL that is not http or https', () => {
      expectIssue(
        change('units[0].sections[0].materials[0].url', 'ftp://example.com/x'),
        'units[0].sections[0].materials[0].url',
        'INVALID_URL',
      );
    });

    it('refuses a URL that is not a URL', () => {
      expectIssue(
        change('units[0].sections[0].materials[0].url', 'no es una url'),
        'units[0].sections[0].materials[0].url',
        'INVALID_URL',
      );
    });

    it('refuses a URL with a space in it', () => {
      expectIssue(
        change('units[0].sections[0].materials[0].url', 'https://exa mple.com'),
        'units[0].sections[0].materials[0].url',
        'INVALID_URL',
      );
    });

    it('refuses a URL longer than 2048 characters and accepts one at the limit', () => {
      const base = 'https://example.com/';
      const atLimit = base + 'a'.repeat(2048 - base.length);
      expect(change('units[0].sections[0].materials[0].url', atLimit)).toEqual([]);
      expectIssue(
        change('units[0].sections[0].materials[0].url', atLimit + 'a'),
        'units[0].sections[0].materials[0].url',
        'INVALID_URL',
      );
    });

    it('refuses a GitHub repository that does not point to github.com', () => {
      expectIssue(
        change('units[0].sections[0].materials[2].url', 'https://gitlab.com/org/repo'),
        'units[0].sections[0].materials[2].url',
        'INVALID_URL',
      );
    });

    it('refuses a material type that does not exist', () => {
      expectIssue(
        change('units[0].sections[0].materials[0].type', 'PDF'),
        'units[0].sections[0].materials[0].type',
        'INVALID_ENUM',
      );
    });
  });

  describe('quizzes', () => {
    it('refuses a quiz question with fewer than two options, with the minimum as its param', () => {
      expectIssue(
        change('units[0].sections[0].quizzes[0].questions[0].options', [
          { text: 'Solo', correct: true },
        ]),
        'units[0].sections[0].quizzes[0].questions[0].options',
        'TOO_FEW_OPTIONS',
      );
      expect(
        change('units[0].sections[0].quizzes[0].questions[0].options', [
          { text: 'Solo', correct: true },
        ]),
      ).toEqual([
        expect.objectContaining({
          path: 'units[0].sections[0].quizzes[0].questions[0].options',
          code: 'TOO_FEW_OPTIONS',
          params: { min: 2 },
        }),
      ]);
    });

    it('reports a missing options list once, as REQUIRED', () => {
      const issues = change('units[0].sections[0].quizzes[0].questions[0].options', undefined);
      expect(issues.filter(issue => issue.path.endsWith('.options'))).toEqual([
        expect.objectContaining({ code: 'REQUIRED' }),
      ]);
    });

    it('refuses a quiz question with no correct option', () => {
      const options = [
        { text: 'A', correct: false },
        { text: 'B', correct: false },
      ];
      expectIssue(
        change('units[0].sections[0].quizzes[0].questions[0].options', options),
        'units[0].sections[0].quizzes[0].questions[0].options',
        'MISSING_CORRECT_OPTION',
      );
    });

    it('refuses an option whose correct flag is not a boolean', () => {
      expectIssue(
        change('units[0].sections[0].quizzes[0].questions[0].options[0].correct', 'si'),
        'units[0].sections[0].quizzes[0].questions[0].options[0].correct',
        'INVALID_TYPE',
      );
    });

    it('refuses a quiz without questions', () => {
      expectIssue(
        change('units[0].sections[0].quizzes[0].questions', []),
        'units[0].sections[0].quizzes[0].questions',
        'REQUIRED',
      );
    });
  });

  describe('challenges', () => {
    it('refuses an invalid challenge type', () => {
      expectIssue(
        change('units[0].challenges[0].type', 'MIXTO'),
        'units[0].challenges[0].type',
        'INVALID_ENUM',
      );
    });

    it('accepts a practical modality of the domain, and none', () => {
      expect(edit(doc => setAt(doc, 'units[0].challenges[1].practicalType', 'SQL_QUERY'))).toEqual(
        [],
      );
    });

    it('refuses a practical modality outside the domain', () => {
      expectIssue(
        change('units[0].challenges[1].practicalType', 'MIXTO'),
        'units[0].challenges[1].practicalType',
        'INVALID_ENUM',
      );
    });

    it('refuses an invalid difficulty', () => {
      expectIssue(
        change('units[0].challenges[0].difficulty', 'EXTREME'),
        'units[0].challenges[0].difficulty',
        'INVALID_ENUM',
      );
    });

    it('refuses negative retries', () => {
      expectIssue(
        change('units[0].challenges[0].retries', -1),
        'units[0].challenges[0].retries',
        'OUT_OF_RANGE',
      );
    });

    it('refuses an approval threshold that is not an integer', () => {
      expectIssue(
        change('units[0].challenges[0].approvalThreshold', 70.5),
        'units[0].challenges[0].approvalThreshold',
        'NOT_INTEGER',
      );
    });

    it('refuses an approval threshold sent as text', () => {
      expectIssue(
        change('units[0].challenges[0].approvalThreshold', '70'),
        'units[0].challenges[0].approvalThreshold',
        'INVALID_TYPE',
      );
    });

    it('refuses an approval threshold above 100', () => {
      expectIssue(
        change('units[0].challenges[0].approvalThreshold', 101),
        'units[0].challenges[0].approvalThreshold',
        'OUT_OF_RANGE',
      );
    });

    it('refuses a theoretical challenge without questions', () => {
      expectIssue(
        change('units[0].challenges[0].questions', []),
        'units[0].challenges[0].questions',
        'MISSING_QUESTIONS',
      );
    });

    it('refuses a practical challenge without a language', () => {
      expectIssue(
        change('units[0].challenges[1].language', undefined),
        'units[0].challenges[1].language',
        'REQUIRED',
      );
    });

    it('accepts a null frontend and persistence', () => {
      expect(change('units[0].challenges[1].persistence', null)).toEqual([]);
    });
  });

  describe('theoretical questions', () => {
    it('refuses a multiple choice question with fewer than two options', () => {
      expectIssue(
        change('units[0].challenges[0].questions[0].options', [{ text: 'A', correct: true }]),
        'units[0].challenges[0].questions[0].options',
        'TOO_FEW_OPTIONS',
      );
    });

    it('refuses a multiple choice question with no correct option', () => {
      const options = [
        { text: 'A', correct: false },
        { text: 'B', correct: false },
      ];
      expectIssue(
        change('units[0].challenges[0].questions[0].options', options),
        'units[0].challenges[0].questions[0].options',
        'MISSING_CORRECT_OPTION',
      );
    });

    it('refuses a true/false question whose answer is not a boolean', () => {
      expectIssue(
        change('units[0].challenges[0].questions[1].answer', 'true'),
        'units[0].challenges[0].questions[1].answer',
        'INVALID_TYPE',
      );
    });

    it('refuses a short answer question with an empty answer', () => {
      expectIssue(
        change('units[0].challenges[0].questions[2].answer', ''),
        'units[0].challenges[0].questions[2].answer',
        'BLANK',
      );
    });

    it('refuses a numeric question without a numeric answer', () => {
      expectIssue(
        change('units[0].challenges[0].questions[3].answer', undefined),
        'units[0].challenges[0].questions[3].answer',
        'REQUIRED',
      );
    });

    it('refuses a negative tolerance', () => {
      expectIssue(
        change('units[0].challenges[0].questions[3].tolerance', -1),
        'units[0].challenges[0].questions[3].tolerance',
        'OUT_OF_RANGE',
      );
    });

    it('refuses a rubric longer than the limit', () => {
      expectIssue(
        change('units[0].challenges[0].questions[4].rubric', 'x'.repeat(10001)),
        'units[0].challenges[0].questions[4].rubric',
        'TOO_LONG',
      );
    });
  });

  describe('practical catalog', () => {
    const challenge = 'units[0].challenges[1]';

    it('accepts a C# practical with the aspnet-core stack and an Angular frontend', () => {
      expect(
        withPracticalFields({
          language: 'CSHARP',
          technologies: ['csharp'],
          stack: 'aspnet-core',
          frontend: 'ANGULAR',
          persistence: null,
        }),
      ).toEqual([]);
    });

    it('refuses a language outside the catalog', () => {
      expectIssue(
        withPracticalFields({ language: 'PYTHON' }),
        `${challenge}.language`,
        'INVALID_ENUM',
      );
    });

    it('refuses a technology outside the catalog, item by item', () => {
      expectIssue(
        withPracticalFields({ technologies: ['java', 'cobol'] }),
        `${challenge}.technologies[1]`,
        'INVALID_ENUM',
      );
    });

    it('refuses a stack outside the catalog', () => {
      expectIssue(
        withPracticalFields({ stack: 'spring-boot-rest' }),
        `${challenge}.stack`,
        'INVALID_ENUM',
      );
    });

    it('refuses a frontend and a persistence outside the catalog', () => {
      expectIssue(
        withPracticalFields({ frontend: 'REACT' }),
        `${challenge}.frontend`,
        'INVALID_ENUM',
      );
      expectIssue(
        withPracticalFields({ persistence: 'POSTGRES' }),
        `${challenge}.persistence`,
        'INVALID_ENUM',
      );
      expectIssue(
        withPracticalFields({ frontend: 'STATIC' }),
        `${challenge}.frontend`,
        'INVALID_ENUM',
      );
    });

    it('refuses a practical modality outside the catalog', () => {
      expectIssue(
        withPracticalFields({ practicalType: 'UNKNOWN_MODALITY' }),
        `${challenge}.practicalType`,
        'INVALID_ENUM',
      );
    });

    it('refuses a frontend with a language other than JAVA or CSHARP', () => {
      expectIssue(
        withPracticalFields({
          language: 'SQL',
          technologies: ['sql-query'],
          stack: undefined,
          frontend: 'ANGULAR',
          persistence: null,
        }),
        `${challenge}.frontend`,
        'INCOMPATIBLE_PRACTICAL_SETUP',
      );
    });

    it('refuses a Spring Boot stack that is not JAVA with the java technology', () => {
      const issues = withPracticalFields({ language: 'CSHARP', technologies: ['csharp'] });
      expectIssue(issues, `${challenge}.language`, 'INCOMPATIBLE_PRACTICAL_SETUP');
      expectIssue(issues, `${challenge}.technologies`, 'INCOMPATIBLE_PRACTICAL_SETUP');
    });

    it('refuses H2 persistence outside the spring-boot-jpa-h2 stack', () => {
      expectIssue(
        withPracticalFields({ stack: 'spring-boot' }),
        `${challenge}.persistence`,
        'INCOMPATIBLE_PRACTICAL_SETUP',
      );
      expectIssue(
        withPracticalFields({
          language: 'CSHARP',
          technologies: ['csharp'],
          stack: 'aspnet-core-efcore-sqlite',
          persistence: 'H2',
        }),
        `${challenge}.persistence`,
        'INCOMPATIBLE_PRACTICAL_SETUP',
      );
    });
  });

  describe('text characters', () => {
    it('refuses a NUL character in a name with INVALID_CHARACTERS at its path', () => {
      expect(change('units[0].name', 'Uni\u0000dad')).toEqual([
        expect.objectContaining({ path: 'units[0].name', code: 'INVALID_CHARACTERS' }),
      ]);
    });

    it('refuses an unpaired surrogate in a name', () => {
      expect(change('units[0].name', 'Uni\uD800dad')).toEqual([
        expect.objectContaining({ path: 'units[0].name', code: 'INVALID_CHARACTERS' }),
      ]);
      expect(change('units[0].name', 'Unidad\uDC00')).toEqual([
        expect.objectContaining({ path: 'units[0].name', code: 'INVALID_CHARACTERS' }),
      ]);
    });

    it('refuses other control characters, DEL included', () => {
      expectIssue(change('units[0].name', 'Unidad\u0007x'), 'units[0].name', 'INVALID_CHARACTERS');
      expectIssue(change('units[0].name', 'Unidad\u000Bx'), 'units[0].name', 'INVALID_CHARACTERS');
      expectIssue(change('units[0].name', 'Unidad\u007Fx'), 'units[0].name', 'INVALID_CHARACTERS');
    });

    it('accepts tab, line feed and carriage return, and emoji made of valid pairs', () => {
      expect(change('units[0].name', 'Unidad\tuno\r\nnueva 🚀 👩‍💻')).toEqual([]);
    });

    it('refuses control characters in an option text, a URL, an email and a reference', () => {
      expectIssue(
        change('units[0].challenges[0].questions[0].options[0].text', 'Op\u0001'),
        'units[0].challenges[0].questions[0].options[0].text',
        'INVALID_CHARACTERS',
      );
      expectIssue(
        change('units[0].sections[0].materials[0].url', 'https://example.com/\u0000'),
        'units[0].sections[0].materials[0].url',
        'INVALID_CHARACTERS',
      );
      expectIssue(
        change('cohort.professors[0]', 'docente\u0000@example.edu'),
        'cohort.professors[0]',
        'INVALID_CHARACTERS',
      );
      expectIssue(change('units[0].ref', 'u\u00001'), 'units[0].ref', 'INVALID_CHARACTERS');
    });

    it('refuses control characters in a tag', () => {
      expectIssue(change('cohort.tags', ['web\u001F']), 'cohort.tags[0]', 'INVALID_CHARACTERS');
    });
  });

  describe('duplicate options', () => {
    it('refuses a second option with the same text, compared trimmed and in lower case', () => {
      const options = [
        { text: 'Sí', correct: true },
        { text: ' sí ', correct: false },
        { text: 'No', correct: false },
      ];
      expect(change('units[0].challenges[0].questions[0].options', options)).toEqual([
        expect.objectContaining({
          path: 'units[0].challenges[0].questions[0].options[1].text',
          code: 'DUPLICATE_OPTION',
          params: { duplicateOf: 1 },
        }),
      ]);
    });

    it('accepts options with different texts', () => {
      const options = [
        { text: 'Sí', correct: true },
        { text: 'Sí, siempre', correct: false },
      ];
      expect(change('units[0].challenges[0].questions[0].options', options)).toEqual([]);
    });

    it('refuses a repeated option in a quiz question too, at the second option text', () => {
      const options = [
        { text: 'A', correct: true },
        { text: 'B', correct: false },
        { text: ' a', correct: false },
      ];
      expect(change('units[0].sections[0].quizzes[0].questions[0].options', options)).toEqual([
        expect.objectContaining({
          path: 'units[0].sections[0].quizzes[0].questions[0].options[2].text',
          code: 'DUPLICATE_OPTION',
          params: { duplicateOf: 1 },
        }),
      ]);
    });
  });

  describe('references, URLs and tags', () => {
    it('compares references without case', () => {
      expectIssue(
        change('units[0].sections[0].ref', 'U1'),
        'units[0].sections[0].ref',
        'DUPLICATE_REF',
      );
    });

    it('refuses a URL with user name or password', () => {
      for (const url of ['https://user:pass@example.com/x', 'https://user@github.com/a/b']) {
        expectIssue(
          change('units[0].sections[0].materials[0].url', url),
          'units[0].sections[0].materials[0].url',
          'URL_WITH_CREDENTIALS',
        );
      }
    });

    it('accepts 20 tags and refuses 21 with the maximum as its param', () => {
      const tags = (count: number): string[] => Array.from({ length: count }, (_, i) => `t${i}`);
      const limits = (issues: readonly CourseImportIssue[]): CourseImportIssue[] =>
        issues.filter(issue => issue.code === 'LIMIT_EXCEEDED');
      expect(limits(change('cohort.tags', tags(20)))).toEqual([]);
      expect(limits(change('cohort.tags', tags(21)))).toEqual([
        expect.objectContaining({
          path: 'cohort.tags',
          params: { limit: 'tags', max: 20 },
        }),
      ]);
    });
  });

  describe('blank text', () => {
    it('gives BLANK, not REQUIRED, to a required name made of spaces', () => {
      expect(change('units[0].name', '   ')).toEqual([
        expect.objectContaining({ path: 'units[0].name', code: 'BLANK' }),
      ]);
    });

    it('keeps REQUIRED for a required name that is missing', () => {
      expectIssue(change('units[0].name', undefined), 'units[0].name', 'REQUIRED');
    });
  });

  describe('pending files', () => {
    it('refuses a pending file without a name', () => {
      expectIssue(
        change('units[0].sections[0].pendingFiles[0].name', undefined),
        'units[0].sections[0].pendingFiles[0].name',
        'REQUIRED',
      );
    });
  });

  describe('practical template', () => {
    const challenge = 'units[0].challenges[1]';
    const starterPath = 'src/main/java/ar/edu/utn/Sumar.java';
    const visiblePath = 'src/test/java/ar/edu/utn/visible/SumarVisibleTest.java';
    const hiddenPath = 'tests/src/test/java/ar/edu/utn/hidden/SumarHiddenTest.java';

    const starterContent = [
      'package ar.edu.utn;',
      '',
      'public class Sumar {',
      '    // TODO: devolver la suma de a y b',
      '    public static int sumar(int a, int b) {',
      '        return 0;',
      '    }',
      '}',
    ].join('\n');
    const visibleContent = [
      'package ar.edu.utn.visible;',
      '',
      'import static org.junit.jupiter.api.Assertions.assertEquals;',
      '',
      'import ar.edu.utn.Sumar;',
      'import org.junit.jupiter.api.Test;',
      '',
      'class SumarVisibleTest {',
      '    @Test',
      '    void sumaDosPositivos() {',
      '        assertEquals(5, Sumar.sumar(2, 3));',
      '    }',
      '}',
    ].join('\n');
    const hiddenContent = [
      'package ar.edu.utn.hidden;',
      '',
      'import static org.junit.jupiter.api.Assertions.assertEquals;',
      '',
      'import ar.edu.utn.Sumar;',
      'import org.junit.jupiter.api.Test;',
      '',
      'public class SumarHiddenTest {',
      '    @Test',
      '    void sumaConCero() {',
      '        assertEquals(0, Sumar.sumar(0, 0));',
      '    }',
      '}',
    ].join('\n');

    /** A template that passes every rule; each test breaks one thing in a copy of it. */
    const template = (): Record<string, unknown> => ({
      starterFiles: [{ path: starterPath, content: starterContent }],
      visibleTests: [{ path: visiblePath, content: visibleContent }],
      hiddenTests: [{ path: hiddenPath, content: hiddenContent }],
    });

    /** Copy of VALID whose practical challenge is a Java algorithm with the given template. */
    const withTemplate = (value: unknown): CourseImportIssue[] =>
      edit(doc => {
        const unit = (doc['units'] as Record<string, unknown>[])[0];
        const item = (unit['challenges'] as Record<string, unknown>[])[1];
        delete item['stack'];
        delete item['persistence'];
        item['frontend'] = 'NONE';
        item['technologies'] = ['java'];
        item['template'] = value;
      });

    /** The template of the practical challenge of VALID, with one change at a dotted path. */
    const changeTemplate = (path: string, value: unknown): CourseImportIssue[] => {
      const copy = template();
      setAt(copy, path, value);
      return withTemplate(copy);
    };

    it('accepts a complete template', () => {
      expect(withTemplate(template())).toEqual([]);
    });

    it('accepts a template without visible tests', () => {
      expect(changeTemplate('visibleTests', [])).toEqual([]);
    });

    it('accepts a template whose frontend and persistence are absent', () => {
      const issues = edit(doc => {
        const unit = (doc['units'] as Record<string, unknown>[])[0];
        const item = (unit['challenges'] as Record<string, unknown>[])[1];
        delete item['stack'];
        delete item['persistence'];
        delete item['frontend'];
        item['template'] = template();
      });
      expect(issues).toEqual([]);
    });

    it.each([
      ['a stack', { stack: 'spring-boot' }],
      ['a language other than Java', { language: 'CSHARP', technologies: ['csharp'] }],
      ['a practical modality other than algorithms', { practicalType: 'REFACTORING' }],
      ['a frontend', { frontend: 'ANGULAR' }],
      ['H2 persistence', { persistence: 'H2' }],
    ])('refuses a template with %s', (_name, fields) => {
      const issues = edit(doc => {
        const unit = (doc['units'] as Record<string, unknown>[])[0];
        const item = (unit['challenges'] as Record<string, unknown>[])[1];
        delete item['stack'];
        delete item['persistence'];
        item['frontend'] = 'NONE';
        item['technologies'] = ['java'];
        Object.assign(item, fields, { template: template() });
      });
      expectIssue(issues, `${challenge}.template`, 'PRACTICAL_TEMPLATE_UNSUPPORTED_SETUP');
    });

    it('refuses a template that is not an object', () => {
      expectIssue(withTemplate('plantilla'), `${challenge}.template`, 'INVALID_TYPE');
    });

    it('refuses a starter file outside the source folder', () => {
      expectIssue(
        changeTemplate('starterFiles[0].path', 'src/main/resources/Sumar.java'),
        `${challenge}.template.starterFiles[0].path`,
        'PRACTICAL_TEMPLATE_INVALID_PATH',
      );
    });

    it('refuses a path with a double slash', () => {
      expectIssue(
        changeTemplate('starterFiles[0].path', 'src/main/java/ar/edu//utn/Sumar.java'),
        `${challenge}.template.starterFiles[0].path`,
        'PRACTICAL_TEMPLATE_INVALID_PATH',
      );
    });

    it('refuses a hidden test outside the hidden folder', () => {
      expectIssue(
        changeTemplate(
          'hiddenTests[0].path',
          'tests/src/test/java/ar/edu/utn/SumarHiddenTest.java',
        ),
        `${challenge}.template.hiddenTests[0].path`,
        'PRACTICAL_TEMPLATE_INVALID_PATH',
      );
    });

    it('refuses a visible test outside the visible folder', () => {
      expectIssue(
        changeTemplate('visibleTests[0].path', 'src/test/java/ar/edu/utn/SumarVisibleTest.java'),
        `${challenge}.template.visibleTests[0].path`,
        'PRACTICAL_TEMPLATE_INVALID_PATH',
      );
    });

    it('refuses two files with the same path, whatever the case', () => {
      const copy = template();
      copy['hiddenTests'] = [
        { path: hiddenPath, content: hiddenContent },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/sumarhiddentest.java',
          content: hiddenContent,
        },
      ];
      expectIssue(
        withTemplate(copy),
        `${challenge}.template.hiddenTests[1].path`,
        'PRACTICAL_TEMPLATE_DUPLICATE_PATH',
      );
    });

    it('refuses a file over 65536 bytes', () => {
      const content = `package ar.edu.utn;\n${'x'.repeat(65536)}`;
      const issues = changeTemplate('starterFiles[0].content', content);
      expect(issues).toEqual([
        expect.objectContaining({
          path: `${challenge}.template.starterFiles[0].content`,
          code: 'PRACTICAL_TEMPLATE_FILE_TOO_LARGE',
          params: { max: 65536, actual: 65536 + 'package ar.edu.utn;\n'.length },
        }),
      ]);
    });

    it('refuses a template over 524288 bytes in total, with each file under its limit', () => {
      const copy = template();
      copy['visibleTests'] = Array.from({ length: 10 }, (_, index) => ({
        path: `src/test/java/ar/edu/utn/visible/Visible${index}Test.java`,
        content: `package ar.edu.utn.visible;\n@Test\n${'x'.repeat(60000)}`,
      }));
      expectIssue(withTemplate(copy), `${challenge}.template`, 'PRACTICAL_TEMPLATE_TOO_LARGE');
    });

    it('refuses more starter files than the 20 allowed, with the count', () => {
      const copy = template();
      copy['starterFiles'] = Array.from({ length: 21 }, (_, index) => ({
        path: `src/main/java/ar/edu/utn/Clase${index}.java`,
        content: 'package ar.edu.utn;\n',
      }));
      const issues = withTemplate(copy);
      expect(issues).toEqual([
        expect.objectContaining({
          path: `${challenge}.template.starterFiles`,
          code: 'PRACTICAL_TEMPLATE_TOO_MANY_FILES',
          params: { max: 20, actual: 21 },
        }),
      ]);
    });

    it('refuses a template without hidden tests, missing or empty', () => {
      expectIssue(
        changeTemplate('hiddenTests', []),
        `${challenge}.template.hiddenTests`,
        'PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED',
      );
      expectIssue(
        changeTemplate('hiddenTests', undefined),
        `${challenge}.template.hiddenTests`,
        'PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED',
      );
    });

    it('refuses a template without starter files', () => {
      expectIssue(
        changeTemplate('starterFiles', []),
        `${challenge}.template.starterFiles`,
        'REQUIRED',
      );
    });

    it('refuses an empty file', () => {
      expectIssue(
        changeTemplate('visibleTests[0].content', '   '),
        `${challenge}.template.visibleTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a file with a NUL character', () => {
      expectIssue(
        changeTemplate('starterFiles[0].content', `package ar.edu.utn;\u0000`),
        `${challenge}.template.starterFiles[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a file whose package does not match its folder', () => {
      expectIssue(
        changeTemplate('starterFiles[0].content', starterContent.replace('ar.edu.utn;', 'otro;')),
        `${challenge}.template.starterFiles[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a visible test without @Test', () => {
      expectIssue(
        changeTemplate('visibleTests[0].content', visibleContent.replace('@Test', '')),
        `${challenge}.template.visibleTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a hidden test that does not declare a type with the name of its file', () => {
      expectIssue(
        changeTemplate(
          'hiddenTests[0].content',
          hiddenContent.replace('SumarHiddenTest {', 'Otra {'),
        ),
        `${challenge}.template.hiddenTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a template that is not a list of files', () => {
      expectIssue(
        changeTemplate('starterFiles', 'Sumar.java'),
        `${challenge}.template.starterFiles`,
        'INVALID_TYPE',
      );
    });

    it('reads the package after a comment that declares another one', () => {
      const content = ['/*', ' package old.pkg;', '*/', visibleContent].join('\n');
      expect(changeTemplate('visibleTests[0].content', content)).toEqual([]);
    });

    it('refuses a visible test whose only @Test is in a line comment', () => {
      expectIssue(
        changeTemplate('visibleTests[0].content', visibleContent.replace('@Test', '// @Test')),
        `${challenge}.template.visibleTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a visible test whose only @Test is in a block comment', () => {
      expectIssue(
        changeTemplate('visibleTests[0].content', visibleContent.replace('@Test', '/* @Test */')),
        `${challenge}.template.visibleTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('does not read a "// x" literal as a comment', () => {
      const content = visibleContent.replace(
        'void sumaDosPositivos() {',
        'void sumaDosPositivos() {\n        String texto = "// x";',
      );
      expect(changeTemplate('visibleTests[0].content', content)).toEqual([]);
    });

    it.each([
      ['@ParameterizedTest', '@ParameterizedTest'],
      ['@RepeatedTest', '@RepeatedTest(2)'],
      ['@TestFactory', '@TestFactory'],
      ['@TestTemplate', '@TestTemplate'],
      ['@Test with the JUnit package', '@org.junit.jupiter.api.Test'],
      ['@ParameterizedTest with the params package', '@org.junit.jupiter.params.ParameterizedTest'],
    ])('accepts a visible test with %s', (_name, annotation) => {
      const content = visibleContent.replace('@Test', annotation);
      expect(changeTemplate('visibleTests[0].content', content)).toEqual([]);
    });

    it('refuses a visible test whose annotation is only a longer name', () => {
      const content = visibleContent.replace('@Test', '@Testing');
      expectIssue(
        changeTemplate('visibleTests[0].content', content),
        `${challenge}.template.visibleTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a hidden test whose class name is only in a comment', () => {
      expectIssue(
        changeTemplate(
          'hiddenTests[0].content',
          hiddenContent.replace(
            'public class SumarHiddenTest {',
            '// public class SumarHiddenTest {',
          ),
        ),
        `${challenge}.template.hiddenTests[0].content`,
        'PRACTICAL_TEMPLATE_INVALID_CONTENT',
      );
    });

    it('refuses a starter file whose folder or class name starts with a digit', () => {
      for (const path of [
        'src/main/java/ar/edu/utn/1util/Main.java',
        'src/main/java/ar/edu/utn/2Main.java',
      ]) {
        expectIssue(
          changeTemplate('starterFiles[0].path', path),
          `${challenge}.template.starterFiles[0].path`,
          'PRACTICAL_TEMPLATE_INVALID_PATH',
        );
      }
    });

    it('reports only the size of a file over the limit, not its Java content', () => {
      const content = `package otro.pkg;\n${'x'.repeat(65536)}`;
      const issues = changeTemplate('starterFiles[0].content', content);
      expect(issues).toEqual([
        expect.objectContaining({
          path: `${challenge}.template.starterFiles[0].content`,
          code: 'PRACTICAL_TEMPLATE_FILE_TOO_LARGE',
        }),
      ]);
    });
  });

  describe('stripJavaComments', () => {
    it('removes a line comment and keeps its line break', () => {
      expect(stripJavaComments('int a; // nota\nint b;')).toBe('int a; \nint b;');
    });

    it('removes a block comment and keeps its line breaks', () => {
      expect(stripJavaComments('a /* uno\ndos */ b')).toBe('a \n b');
    });

    it('discards an unclosed block comment up to the end', () => {
      expect(stripJavaComments('a\n/* sin cierre\nb')).toBe('a\n\n');
    });

    it('keeps comment markers inside string, character and text block literals', () => {
      const source = [
        'String a = "// x /* y */";',
        'String b = "uno \\" // dos";',
        "char c = '/';",
        'String d = """',
        '  // dentro del bloque',
        '  """;',
      ].join('\n');
      expect(stripJavaComments(source)).toBe(source);
    });

    it('removes the comments around literals', () => {
      expect(stripJavaComments('String a = "x"; // fin\n/* c */ b')).toBe('String a = "x"; \n b');
    });

    it('ends an unclosed string at its line break', () => {
      expect(stripJavaComments('String a = "sin cierre\nint b; // c')).toBe(
        'String a = "sin cierre\nint b; ',
      );
    });
  });
});

describe('unit-level materials and pending files', () => {
  it('accepts a valid material and pending file on the unit', () => {
    const issues = edit(doc => {
      const unit = (doc['units'] as Record<string, unknown>[])[0];
      unit['materials'] = [
        { ref: 'mu1', type: 'LINK', title: 'Programa', url: 'https://angular.dev' },
      ];
      unit['pendingFiles'] = [{ name: 'programa.pdf' }];
    });
    expect(issues).toEqual([]);
  });

  it('reports a unit material with a URL that has spaces at its path in the unit', () => {
    const issues = edit(doc => {
      const unit = (doc['units'] as Record<string, unknown>[])[0];
      unit['materials'] = [
        { ref: 'mu1', type: 'LINK', title: 'Programa', url: 'https://angular.dev/programa final' },
      ];
    });
    expectIssue(issues, 'units[0].materials[0].url', 'INVALID_URL');
  });

  it('reports a unit pending file without name at its path in the unit', () => {
    const issues = edit(doc => {
      const unit = (doc['units'] as Record<string, unknown>[])[0];
      unit['pendingFiles'] = [{ name: '   ' }];
    });
    expectIssue(issues, 'units[0].pendingFiles[0].name', 'BLANK');
  });

  it('refuses a ref of a unit material that repeats a ref of the document', () => {
    const issues = edit(doc => {
      const unit = (doc['units'] as Record<string, unknown>[])[0];
      unit['materials'] = [
        { ref: 'm1', type: 'LINK', title: 'Programa', url: 'https://angular.dev' },
      ];
    });
    expect(issues.map(issue => issue.code)).toContain('DUPLICATE_REF');
  });
});
