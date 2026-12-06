import { describe, expect, it } from 'vitest';

import type { ImportPracticalTemplate } from './course-import.schema';
import {
  buildGradingYml,
  buildTemplateSyncRequest,
  composeTemplateFiles,
  isTemplateInPlace,
  sameTemplateRefs,
  templateOperationId,
} from './course-import.template';

const HIDDEN_B = {
  path: 'tests/src/test/java/ar/edu/utn/hidden/ZetaHiddenTest.java',
  content: 'class ZetaHiddenTest {}',
};
const HIDDEN_A = {
  path: 'tests/src/test/java/ar/edu/utn/hidden/AlfaHiddenTest.java',
  content: 'class AlfaHiddenTest {}',
};

const TEMPLATE: ImportPracticalTemplate = {
  starterFiles: [{ path: 'src/main/java/ar/edu/utn/Gcd.java', content: '// TODO' }],
  visibleTests: [
    { path: 'src/test/java/ar/edu/utn/visible/GcdVisibleTest.java', content: '@Test' },
  ],
  hiddenTests: [HIDDEN_B, HIDDEN_A],
};

const BASE_FILES = [
  { path: 'pom.xml', content: '<project/>' },
  { path: 'README.md', content: '# Base' },
  { path: 'tests/grading.yml', content: 'schemaVersion: 0' },
  { path: 'src/main/java/ar/edu/utn/Gcd.java', content: '// base' },
];

describe('composeTemplateFiles', () => {
  it('keeps every base file and adds the document files', () => {
    const files = composeTemplateFiles(BASE_FILES, TEMPLATE);

    expect(files.map(file => file.path)).toEqual(
      expect.arrayContaining([
        'pom.xml',
        'README.md',
        'src/test/java/ar/edu/utn/visible/GcdVisibleTest.java',
      ]),
    );
    expect(files.find(file => file.path === 'pom.xml')?.content).toBe('<project/>');
  });

  it('lets the document file replace the base file at the same path', () => {
    const files = composeTemplateFiles(BASE_FILES, TEMPLATE);

    expect(files.find(file => file.path === 'src/main/java/ar/edu/utn/Gcd.java')?.content).toBe(
      '// TODO',
    );
  });

  it('always replaces the base grading descriptor with the generated one', () => {
    const files = composeTemplateFiles(BASE_FILES, TEMPLATE);
    const grading = files.filter(file => file.path === 'tests/grading.yml');

    expect(grading).toHaveLength(1);
    expect(grading[0].content).toBe(buildGradingYml(TEMPLATE.hiddenTests));
  });

  it('never repeats a path', () => {
    const files = composeTemplateFiles(BASE_FILES, TEMPLATE);
    const paths = files.map(file => file.path);

    expect(new Set(paths).size).toBe(paths.length);
  });

  it('leaves out the example tests of the base the document does not replace', () => {
    const withExample = [
      ...BASE_FILES,
      { path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java', content: 'x' },
    ];

    const paths = composeTemplateFiles(withExample, TEMPLATE).map(file => file.path);

    expect(paths).not.toContain('tests/src/test/java/ar/edu/utn/hidden/MainTest.java');
    expect(paths).toContain(HIDDEN_A.path);
  });

  it('keeps the base order, with the new files at the end', () => {
    const files = composeTemplateFiles(BASE_FILES, TEMPLATE).map(file => file.path);

    expect(files.slice(0, 4)).toEqual([
      'pom.xml',
      'README.md',
      'tests/grading.yml',
      'src/main/java/ar/edu/utn/Gcd.java',
    ]);
    expect(files.slice(4)).toEqual([
      'src/test/java/ar/edu/utn/visible/GcdVisibleTest.java',
      HIDDEN_B.path,
      HIDDEN_A.path,
    ]);
  });

  it('does not change the base files it is given', () => {
    const base = BASE_FILES.map(file => ({ ...file }));

    composeTemplateFiles(base, TEMPLATE);

    expect(base).toEqual(BASE_FILES);
  });
});

describe('buildGradingYml', () => {
  it('writes the descriptor of the hidden suite exactly', () => {
    expect(buildGradingYml([HIDDEN_B, HIDDEN_A])).toBe(
      [
        'schemaVersion: 1',
        'profile: java21-junit',
        'suites:',
        '  - id: hidden',
        '    name: Hidden tests',
        '    points: 100',
        '    scoring: proportional',
        '    select:',
        '      classes: [ar.edu.utn.hidden.AlfaHiddenTest, ar.edu.utn.hidden.ZetaHiddenTest]',
        '',
      ].join('\n'),
    );
  });

  it('names the classes by file name under the hidden package, sorted', () => {
    const yaml = buildGradingYml([HIDDEN_B, HIDDEN_A]);
    const line = yaml.split('\n').find(text => text.includes('classes:'));

    expect(line).toBe(
      '      classes: [ar.edu.utn.hidden.AlfaHiddenTest, ar.edu.utn.hidden.ZetaHiddenTest]',
    );
  });
});

describe('templateOperationId', () => {
  it('is a UUID shaped like a version 4 one', () => {
    expect(templateOperationId('import-1:p1:template:a:b')).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
    );
  });

  it('is the same for the same seed and different for another one', () => {
    expect(templateOperationId('import-1:p1:template:a:b')).toBe(
      templateOperationId('import-1:p1:template:a:b'),
    );
    expect(templateOperationId('import-1:p1:template:a:b')).not.toBe(
      templateOperationId('import-1:p1:template:a:c'),
    );
  });
});

describe('buildTemplateSyncRequest', () => {
  const base = {
    files: BASE_FILES,
    mainSha: 'a'.repeat(40),
    testsSha: '0'.repeat(40),
  };

  it('commits the composed files over the commits the base was read at', () => {
    const body = buildTemplateSyncRequest(
      base,
      TEMPLATE,
      'Import del curso: contenido de P',
      'imp-1',
      'p1',
    );

    expect(body.files).toEqual(composeTemplateFiles(BASE_FILES, TEMPLATE));
    expect(body.deletedPaths).toEqual([]);
    expect(body.expectedRefs).toEqual([
      { ref: 'refs/heads/main', sha: 'a'.repeat(40) },
      { ref: 'refs/heads/tests', sha: '0'.repeat(40) },
    ]);
    expect(body.commitMessage).toBe('Import del curso: contenido de P');
  });

  it('deletes the example tests of the base that the document does not replace', () => {
    const withExamples = {
      ...base,
      files: [
        ...BASE_FILES,
        { path: 'src/test/java/ar/edu/utn/visible/ExampleTest.java', content: 'x' },
        { path: 'tests/src/test/java/ar/edu/utn/hidden/ExampleHiddenTest.java', content: 'x' },
      ],
    };

    const body = buildTemplateSyncRequest(withExamples, TEMPLATE, 'msg', 'imp-1', 'p1');

    expect(body.deletedPaths).toEqual([
      'src/test/java/ar/edu/utn/visible/ExampleTest.java',
      'tests/src/test/java/ar/edu/utn/hidden/ExampleHiddenTest.java',
    ]);
  });

  it('repeats the same operation id for the same import, challenge and commits', () => {
    const first = buildTemplateSyncRequest(base, TEMPLATE, 'msg', 'imp-1', 'p1');
    const again = buildTemplateSyncRequest(base, TEMPLATE, 'msg', 'imp-1', 'p1');

    expect(again.operationId).toBe(first.operationId);
  });

  it('asks for a new operation id on a retry token', () => {
    const first = buildTemplateSyncRequest(base, TEMPLATE, 'msg', 'imp-1', 'p1');
    const retried = buildTemplateSyncRequest(base, TEMPLATE, 'msg', 'imp-1', 'p1', 'token-1');

    expect(retried.operationId).not.toBe(first.operationId);
  });

  it('asks for a new operation id when the commits moved', () => {
    const first = buildTemplateSyncRequest(base, TEMPLATE, 'msg', 'imp-1', 'p1');
    const moved = buildTemplateSyncRequest(
      { ...base, mainSha: 'c'.repeat(40) },
      TEMPLATE,
      'msg',
      'imp-1',
      'p1',
    );

    expect(moved.operationId).not.toBe(first.operationId);
  });
});

describe('the reads a template sync is checked against', () => {
  const TEMPLATE: ImportPracticalTemplate = {
    starterFiles: [{ path: 'src/main/java/ar/edu/utn/Gcd.java', content: '// TODO' }],
    visibleTests: [{ path: 'src/test/java/ar/edu/utn/GcdTest.java', content: 'class GcdTest {}' }],
    hiddenTests: [
      { path: 'tests/src/test/java/ar/edu/utn/hidden/GcdHiddenTest.java', content: 'class H {}' },
    ],
  };

  it('treats two reads with the same commits as the same template', () => {
    const read = { mainSha: 'a'.repeat(40), testsSha: '0'.repeat(40) };
    expect(sameTemplateRefs(read, { ...read })).toBe(true);
    expect(sameTemplateRefs(read, { ...read, mainSha: 'b'.repeat(40) })).toBe(false);
    expect(sameTemplateRefs(read, { ...read, testsSha: 'c'.repeat(40) })).toBe(false);
  });

  it('finds the document files in place only when every one of them has its content', () => {
    const inPlace = composeTemplateFiles([], TEMPLATE);
    expect(isTemplateInPlace(inPlace, TEMPLATE)).toBe(true);

    const edited = inPlace.map(file =>
      file.path === 'src/main/java/ar/edu/utn/Gcd.java' ? { ...file, content: 'x' } : file,
    );
    expect(isTemplateInPlace(edited, TEMPLATE)).toBe(false);
    expect(isTemplateInPlace([], TEMPLATE)).toBe(false);
  });

  it('is not in place while a stale test file of the repository remains', () => {
    const withStale = [
      ...composeTemplateFiles([], TEMPLATE),
      { path: 'src/test/java/ar/edu/utn/visible/OldVisibleTest.java', content: 'class Old {}' },
    ];
    expect(isTemplateInPlace(withStale, TEMPLATE)).toBe(false);
  });
});
