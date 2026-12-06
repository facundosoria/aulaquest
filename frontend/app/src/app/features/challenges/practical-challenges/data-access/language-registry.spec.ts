import { authoringTemplatePaths, buildAuthoringTemplate } from './authoring-file-templates';
import {
  JAVA_LANGUAGE,
  LANGUAGE_REGISTRY,
  languageDefinition,
  monacoLanguageForPath,
  validLanguageTestPath,
} from './language-registry';

describe('language registry', () => {
  it('preserves the Java layout and generated setup bytes', () => {
    const java = languageDefinition('JAVA');
    expect(java.mainSource).toBe('src/main/java/ar/edu/utn/Main.java');
    expect(java.setupPath('test-private', 'HiddenTest')).toBe(
      'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
    );
    expect(java.setupContent('readme')).toBe(
      '# Desafío\n\nCompletá la implementación en `src/main/java/ar/edu/utn/Main.java`.\n',
    );
    expect(java.setupContent('pom')).toContain(
      '<maven.compiler.release>21</maven.compiler.release>',
    );
    expect(buildAuthoringTemplate('java', java.mainSource)).toBe(
      buildAuthoringTemplate('java', java.mainSource, java),
    );
  });

  it('owns the JavaScript scaffolding, ESM tests and editor extensions', () => {
    const javascript = languageDefinition('JAVASCRIPT');
    expect(javascript.scaffolding.map(file => file.path)).toEqual([
      'package.json',
      'README.md',
      'vitest.config.js',
      'src/index.js',
      'visible/index.test.js',
      'tests/hidden/index.spec.js',
    ]);
    expect(
      (JSON.parse(javascript.setupContent('pom')) as { scripts: { test: string } }).scripts.test,
    ).toBe('vitest run');
    expect(javascript.setupPath('test-public', 'sum')).toBe('visible/sum.test.js');
    expect(javascript.setupPath('test-private', 'sum.spec.js')).toBe('tests/hidden/sum.spec.js');
    expect(javascript.setupContent('test-private')).toContain("'../src/index.js'");
    expect(
      buildAuthoringTemplate('private-test', 'tests/hidden/index.spec.js', javascript),
    ).toContain("'../src/index.js'");
    expect(
      javascript.scaffolding.find(file => file.path === 'tests/hidden/index.spec.js')?.content,
    ).toContain("'../src/index.js'");
    expect(authoringTemplatePaths(javascript)['public-test']).toBe('visible/index.test.js');
    expect(authoringTemplatePaths(javascript)['private-test']).toBe('tests/hidden/index.spec.js');
    for (const extension of ['js', 'mjs', 'cjs'])
      expect(monacoLanguageForPath(`src/index.${extension}`)).toBe('javascript');
    expect(monacoLanguageForPath('pom.xml')).toBe('xml');
    expect(monacoLanguageForPath('Main.java')).toBe('java');
  });

  it('owns the C# layout, MSTest scaffolding and file-based tests', () => {
    const csharp = languageDefinition('CSHARP');
    expect(csharp.label).toBe('C#');
    expect(csharp.monacoId).toBe('csharp');
    expect(csharp.gradingProfile).toBe('dotnet10-mstest');
    expect(csharp.javaTestSelectors).toBe(false);
    expect(csharp.mainSource).toBe('src/Exercise/Solution.cs');
    expect(csharp.descriptor).toBe('src/Exercise/Exercise.csproj');
    expect(csharp.scaffolding.map(file => file.path)).toEqual([
      'src/Exercise/Exercise.csproj',
      'src/Exercise/Solution.cs',
      'README.md',
      'visible/VisibleTests.csproj',
      'visible/AdditionTests.cs',
      'tests/hidden/HiddenTests.csproj',
      'tests/hidden/AdditionTests.cs',
    ]);
    expect(csharp.setupPath('test-public', 'Sum')).toBe('visible/SumTests.cs');
    expect(csharp.setupPath('test-private', 'SumTest.cs')).toBe('tests/hidden/SumTest.cs');
    expect(csharp.setupContent('test-public')).toContain('namespace Exercise.Visible;');
    expect(csharp.setupContent('test-private')).toContain('namespace Exercise.Hidden;');
    expect(csharp.setupContent('test-private')).toContain('AddingTwoNumbersReturnsTheirSum');
    expect(csharp.setupContent('main')).toContain('Add(int left, int right) => left + right');
    expect(csharp.setupContent('pom')).toContain('<TargetFramework>net10.0</TargetFramework>');
    const hidden = csharp.scaffolding.find(file => file.path === 'tests/hidden/HiddenTests.csproj');
    expect(hidden?.content).toContain('"../../src/Exercise/Exercise.csproj"');
    expect(authoringTemplatePaths(csharp)['public-test']).toBe('visible/AdditionTests.cs');
    expect(monacoLanguageForPath('src/Exercise/Solution.cs')).toBe('csharp');
    expect(validLanguageTestPath('visible/AdditionTests.cs', csharp)).toBe(true);
    expect(validLanguageTestPath('visible/Helper.cs', csharp)).toBe(false);
    expect(validLanguageTestPath('src/Exercise/LeakTests.cs', csharp)).toBe(false);
    expect(validLanguageTestPath('visible/VisibleTests.csproj', csharp)).toBe(true);
  });

  it('authors plain TypeScript with trusted Vitest test paths', () => {
    const typescript = languageDefinition('TYPESCRIPT');
    expect(typescript.mainSource).toBe('src/index.ts');
    expect(typescript.gradingProfile).toBe('node22-vitest');
    expect(typescript.monacoId).toBe('typescript');
    expect(typescript.setupPath('test-public', 'sum')).toBe('visible/sum.test.ts');
    expect(typescript.setupPath('test-private', 'sum.spec.ts')).toBe('tests/hidden/sum.spec.ts');
    expect(typescript.setupContent('test-private')).toContain("'../src/index.js'");
    expect(
      buildAuthoringTemplate('private-test', 'tests/hidden/index.test.ts', typescript),
    ).toContain("'../src/index.js'");
    expect(typescript.setupContent('pom')).toContain('"typescript": "5.9.3"');
    expect(validLanguageTestPath('visible/sum.test.ts', typescript)).toBe(true);
    expect(validLanguageTestPath('tests/hidden/sum.spec.ts', typescript)).toBe(true);
    expect(validLanguageTestPath('visible/helper.ts', typescript)).toBe(false);
    expect(validLanguageTestPath('src/leak.test.ts', typescript)).toBe(false);
    expect(monacoLanguageForPath('src/index.ts')).toBe('typescript');
  });

  it('resolves frontend paths to their Monaco language identifiers', () => {
    const frontendLanguages = [
      ['frontend/src/Main.java', 'java'],
      ['frontend/package.json', 'json'],
      ['frontend/angular.json', 'json'],
      ['frontend/src/main.ts', 'typescript'],
      ['frontend/src/app/app.component.ts', 'typescript'],
      ['frontend/src/main.js', 'javascript'],
      ['frontend/src/index.html', 'html'],
      ['frontend/src/styles.css', 'css'],
      ['frontend/src/styles.scss', 'scss'],
      ['frontend/README.md', 'markdown'],
      ['frontend/config.yml', 'yaml'],
      ['frontend/config.yaml', 'yaml'],
      ['frontend/src/assets/logo.xml', 'xml'],
      ['frontend/src/generated.asset', 'plaintext'],
    ] as const;

    for (const [path, language] of frontendLanguages) {
      expect(monacoLanguageForPath(path)).toBe(language);
    }
  });

  it('lays out an SQL challenge as a statement, a starter and no project', () => {
    const sql = languageDefinition('SQL');
    expect(sql.label).toBe('SQL');
    expect(sql.monacoId).toBe('sql');
    expect(sql.scaffolding.map(file => file.path)).toEqual(['README.md', 'starter.sql']);
    expect(sql.gradingProfile).toBeNull();
    expect(monacoLanguageForPath('starter.sql')).toBe('sql');
    expect(validLanguageTestPath('tests/answer-key.yml', sql)).toBe(true);
  });

  it('rejects misplaced JavaScript tests and non-test files in test folders', () => {
    const javascript = LANGUAGE_REGISTRY['JAVASCRIPT'];
    expect(validLanguageTestPath('src/leak.test.js', javascript)).toBe(false);
    expect(validLanguageTestPath('visible/helper.js', javascript)).toBe(false);
    expect(validLanguageTestPath('visible/index.test.mjs', javascript)).toBe(false);
    expect(validLanguageTestPath('visible/index.spec.js', javascript)).toBe(true);
    expect(validLanguageTestPath('tests/hidden/index.test.js', javascript)).toBe(true);
  });

  it('keeps unknown catalog languages readable without Java assumptions', () => {
    const unknown = languageDefinition('NEW', {
      ...JAVA_LANGUAGE,
      code: 'NEW',
      name: 'New language',
      defaultFile: 'src/main.new',
    });
    expect(unknown.label).toBe('New language');
    expect(unknown.mainSource).toBe('src/main.new');
    expect(unknown.monacoId).toBe('plaintext');
    expect(monacoLanguageForPath('src/main.new')).toBe('plaintext');
  });

  it('accepts the hidden tests of a composition under its component folder', () => {
    const typescript = languageDefinition('TYPESCRIPT');
    const javascript = languageDefinition('JAVASCRIPT');

    expect(validLanguageTestPath('tests/components/web/src/sum.spec.ts', typescript)).toBe(true);
    expect(validLanguageTestPath('tests/components/web/src/sum.test.ts', typescript)).toBe(true);
    expect(validLanguageTestPath('tests/components/web/tests/deep/sum.spec.ts', typescript)).toBe(
      true,
    );
    expect(validLanguageTestPath('tests/components/api/index.test.js', javascript)).toBe(true);
  });

  it('keeps refusing the test paths it refused before', () => {
    const typescript = languageDefinition('TYPESCRIPT');
    const javascript = languageDefinition('JAVASCRIPT');

    expect(validLanguageTestPath('src/leak.test.ts', typescript)).toBe(false);
    expect(validLanguageTestPath('visible/helper.ts', typescript)).toBe(false);
    expect(validLanguageTestPath('src/leak.test.js', javascript)).toBe(false);
    expect(validLanguageTestPath('tests/sum.spec.ts', typescript)).toBe(false);
    expect(validLanguageTestPath('tests/components/sum.spec.ts', typescript)).toBe(false);
    // Inside a component folder, as inside the hidden one, a test-named file must be a test.
    expect(validLanguageTestPath('tests/components/web/helper.ts', typescript)).toBe(false);
    expect(validLanguageTestPath('tests/components/web/fixtures.json', typescript)).toBe(true);
    expect(validLanguageTestPath('tests/components/web/sum.spec.ts', javascript)).toBe(true);
  });
});
