import { describe, expect, it } from 'vitest';
import { fixtures } from '../../../mock-server/fixtures';
import { authoringLaunchResponseFromWire, templateSyncResponseFromWire } from './wire';
import {
  AUTHORING_LIMITS,
  CHALLENGE_TYPES,
  DIFFICULTIES,
  authoringLaunchPath,
  authoringLaunchRequestSchema,
  authoringLaunchResponseSchema,
  buildAuthoringLaunchUri,
  createChallengePath,
  isAuthoringLaunchUri,
  isSafeRelativePath,
  missingTemplateParts,
  parseAuthoringLaunchUri,
  challengeMetadataSchema,
  publishInputSchema,
  syncTemplatePath,
  templateContentSchema,
  templateSyncRequestSchema,
  templateSyncResponseSchema,
} from './challenge-authoring';

describe('enums (the real ones of the backend)', () => {
  it('lists them as the backend does', () => {
    expect(DIFFICULTIES).toEqual(['BASIC', 'MEDIUM', 'ADVANCED']);
    expect(CHALLENGE_TYPES).toEqual([
      'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      'REFACTORING',
      'TIMED_HACKATHON',
      'ARCHITECTURE_AND_MICROSERVICES_MODELING',
      'CODE_COMPLETION',
      'BUG_HUNTING',
      'BUG_FIXING',
    ]);
  });
});

describe('template sync', () => {
  it('accepts the fixtures', () => {
    expect(templateSyncRequestSchema.safeParse(fixtures.templateSyncRequest.valid).success).toBe(
      true,
    );
    expect(
      templateSyncResponseSchema.safeParse(
        templateSyncResponseFromWire(fixtures.templateSyncResponse.valid),
      ).success,
    ).toBe(true);
  });

  it('accepts deletedPaths and refuses unsafe paths in files and deletedPaths', () => {
    const files = [{ path: 'consigna.md', content: 'x' }];
    expect(templateSyncRequestSchema.safeParse({ files, deletedPaths: ['old.txt'] }).success).toBe(
      true,
    );
    for (const path of ['../x', '/abs', 'a\\..\\b', '']) {
      expect(templateSyncRequestSchema.safeParse({ files: [{ path, content: '' }] }).success).toBe(
        false,
      );
      expect(templateSyncRequestSchema.safeParse({ files, deletedPaths: [path] }).success).toBe(
        false,
      );
    }
  });

  it('refuses an empty list of files and a response without a commit', () => {
    expect(templateSyncRequestSchema.safeParse({ files: [] }).success).toBe(false);
    expect(templateSyncResponseSchema.safeParse({ branch: 'b', committedAt: 'x' }).success).toBe(
      false,
    );
  });

  it('knows what makes a template complete', () => {
    expect(missingTemplateParts([])).toEqual(['statement', 'starter', 'public-tests']);
    expect(
      missingTemplateParts(['consigna.md', 'starter/Main.java', 'tests/public/a.json']),
    ).toEqual([]);
    expect(
      missingTemplateParts(['consigna.md', 'starter/Main.java', 'tests/private/a.json']),
    ).toEqual(['public-tests']);
    expect(
      missingTemplateParts(['consigna.md', 'starter/Main.java', 'tests/public/a.txt']),
    ).toEqual(['public-tests']);
    expect(missingTemplateParts(['starter/Main.java', 'tests/public/a.json'])).toEqual([
      'statement',
    ]);
  });
});

describe('template content and publish input', () => {
  const content = {
    statement: 'Sum.',
    starterFiles: [{ path: 'Main.java', content: 'class Main {}' }],
    publicCases: [{ name: 'a', input: '1 2', expectedOutput: '3' }],
    privateCases: [],
  };

  it('accepts a content as the publish input, and nothing but the content', () => {
    expect(templateContentSchema.safeParse(content).success).toBe(true);
    expect(publishInputSchema.safeParse({ content }).success).toBe(true);
    expect(publishInputSchema.safeParse({}).success).toBe(false);
    // El desafío destino NO viaja desde el renderer: sale de la sesión de autoría.
    expect(Object.keys(publishInputSchema.parse({ content, challengeId: 'x' }))).toEqual([
      'content',
    ]);
  });

  it('refuses a case without a name or an expected output', () => {
    const bad = (patch: object) =>
      templateContentSchema.safeParse({
        ...content,
        publicCases: [{ ...content.publicCases[0], ...patch }],
      });
    expect(bad({ name: ' ' }).success).toBe(false);
    expect(bad({ expectedOutput: '' }).success).toBe(false);
    expect(bad({ input: '' }).success).toBe(true);
  });

  it('limits the starter files', () => {
    const many = Array.from({ length: AUTHORING_LIMITS.maxStarterFiles + 1 }, (_, i) => ({
      path: `f${i}.java`,
      content: '',
    }));
    expect(templateContentSchema.safeParse({ ...content, starterFiles: many }).success).toBe(false);
  });
});

describe('isSafeRelativePath', () => {
  it.each(['Main.java', 'src/app/Main.java', 'a b/Ünï.java'])('accepts %s', (path) => {
    expect(isSafeRelativePath(path)).toBe(true);
  });
  it.each(['', '../x', 'a/../../x', '/etc', '\\x', 'C:\\x', 'a\u0000b', 'a\nb'])(
    'rejects %j',
    (path) => {
      expect(isSafeRelativePath(path)).toBe(false);
    },
  );
  it('honors a custom max length', () => {
    expect(isSafeRelativePath('abcdef', 5)).toBe(false);
  });

  describe('NTFS-special names', () => {
    it.each([
      'src/app.ts',
      '.github/workflows/a.yml',
      'docs/read me.md',
      'console.ts',
      'connect',
      'a/com10.txt',
      'lpt.txt',
      'auxiliary/nullable.ts',
      '.',
      'a.b/c',
    ])('accepts %s', (path) => {
      expect(isSafeRelativePath(path)).toBe(true);
    });

    it.each([
      'CON',
      'con',
      'nul.txt',
      'NUL.tar.gz',
      'a/prn',
      'dir\\aux.log',
      'COM1',
      'com9.txt',
      'LPT1',
      'lpt9/x',
      'a.',
      'a/b. ',
      'a ',
      'dir/a./b',
      'dir\\a:stream',
      'a/b:c',
      'a:b',
      'file.txt::$DATA',
    ])('rejects %j', (path) => {
      expect(isSafeRelativePath(path)).toBe(false);
    });
  });
});

describe('paths', () => {
  it('build from the base path in one place', () => {
    expect(createChallengePath()).toBe('/api/practical-challenge/challenges');
    expect(createChallengePath('/api/x')).toBe('/api/x/challenges');
    expect(syncTemplatePath('motor 1', '/api/x')).toBe('/api/x/challenges/motor%201/template/sync');
    expect(authoringLaunchPath('/api/x')).toBe('/api/x/public/authoring/sessions');
  });
});

describe('authoring launch link', () => {
  it('round-trips a link built from a code', () => {
    const uri = buildAuthoringLaunchUri('DEVP-ST22');
    expect(uri).toBe('tpi-assessment://author?code=DEVP-ST22');
    expect(isAuthoringLaunchUri(uri)).toBe(true);
    expect(parseAuthoringLaunchUri(uri)).toEqual({ ok: true, value: { code: 'DEVP-ST22' } });
  });

  it('tolerates the scheme case and one slash after the host, like the pair link', () => {
    expect(parseAuthoringLaunchUri('TPI-ASSESSMENT://AUTHOR/?code=DEVP-ST22').ok).toBe(true);
  });

  it.each([
    'tpi-assessment://author',
    'tpi-assessment://author?code=devp-st22',
    'tpi-assessment://author?code=DEVP-ST22&x=1',
    'tpi-assessment://author?code=DEVP-ST22#frag',
    'tpi-assessment://author/x?code=DEVP-ST22',
    'tpi-assessment://pair?code=DEVP-ST22',
    'tpi-assessment://author?code=0000-0000',
  ])('rejects %s', (uri) => {
    expect(parseAuthoringLaunchUri(uri).ok).toBe(false);
  });

  it('refuses a link that is too long', () => {
    expect(parseAuthoringLaunchUri(`tpi-assessment://author?code=${'A'.repeat(80)}`)).toEqual({
      ok: false,
      error: { reason: 'too-long' },
    });
  });

  it('only classifies the author host', () => {
    expect(isAuthoringLaunchUri('tpi-assessment://author?code=x')).toBe(true);
    expect(isAuthoringLaunchUri('tpi-assessment://authority?code=x')).toBe(false);
    expect(isAuthoringLaunchUri('tpi-assessment://pair?code=DEVP-ST22')).toBe(false);
  });
});

describe('authoring launch exchange (AUTH MOCK)', () => {
  const response = authoringLaunchResponseFromWire(
    fixtures.authoringLaunchResponse.valid,
  ) as Record<string, unknown>;

  it('accepts the fixtures: the exchange carries the Motor context of the challenge', () => {
    expect(
      authoringLaunchRequestSchema.safeParse(fixtures.authoringLaunchRequest.valid).success,
    ).toBe(true);
    const parsed = authoringLaunchResponseSchema.parse(response);
    expect(parsed).toMatchObject({
      challengeId: 'motor-1',
      courseId: 'course-1',
      metadata: {
        title: 'Sum of two numbers',
        difficulty: 'BASIC',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        language: 'JAVA',
        statement: 'Read two integers and print their sum.',
      },
    });
  });

  it('the statement of the metadata is optional', () => {
    const metadata = { ...(response['metadata'] as Record<string, unknown>) };
    delete metadata['statement'];
    expect(authoringLaunchResponseSchema.safeParse({ ...response, metadata }).success).toBe(true);
  });

  it.each([
    ['without a challengeId', { challengeId: undefined }],
    ['without a courseId', { courseId: undefined }],
    ['without metadata', { metadata: undefined }],
    [
      'with an old difficulty',
      { metadata: { ...(response['metadata'] as object), difficulty: 'BASICO' } },
    ],
    ['with an unknown type', { metadata: { ...(response['metadata'] as object), type: 'OTHER' } }],
    [
      'with another language',
      { metadata: { ...(response['metadata'] as object), language: 'PYTHON' } },
    ],
    ['with a blank title', { metadata: { ...(response['metadata'] as object), title: ' ' } }],
  ])('refuses a response %s', (_name, patch) => {
    expect(authoringLaunchResponseSchema.safeParse({ ...response, ...patch }).success).toBe(false);
  });

  it('knows the metadata schema on its own', () => {
    expect(challengeMetadataSchema.safeParse(response['metadata']).success).toBe(true);
  });

  it('refuses a response whose role is not PROFESSOR', () => {
    expect(authoringLaunchResponseSchema.safeParse({ ...response, role: 'STUDENT' }).success).toBe(
      false,
    );
  });
});
