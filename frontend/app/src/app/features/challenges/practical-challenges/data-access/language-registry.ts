import {
  RUBRIC_DIMENSIONS,
  RUBRIC_STYLE_CHECKS,
  RUBRIC_COMMON_STYLE_CHECKS,
  RubricDimension,
  RubricStyleCheck,
} from './rubric-authoring.models';
import {
  TemplateFileKind,
  TEMPLATE_PATHS,
  EXAMPLE_FILE_NAME,
  buildFilePath,
  buildFileContent,
  buildExampleContent,
} from './java-setup-templates';
import { javaAuthoringTemplate } from './java-authoring-templates';
import type { AuthoringTemplate } from './authoring-file-templates';

/** Rubric metadata one challenge type of a language can produce. */
export interface EvaluationDescriptor {
  readonly applicableDimensions: readonly RubricDimension[];
  readonly availableStyleChecks: readonly RubricStyleCheck[];
  readonly defaultStyleChecks: readonly RubricStyleCheck[];
}

/** Authoring metadata of one available language in GET /technology-catalog, read by `parseTechnologyCatalog`. */
export interface LanguageDescriptor {
  readonly code: string;
  readonly name: string;
  readonly extensions: readonly string[];
  readonly defaultFile: string;
  readonly applicableDimensions: readonly RubricDimension[];
  readonly availableStyleChecks: readonly RubricStyleCheck[];
  readonly defaultStyleChecks: readonly RubricStyleCheck[];
  readonly availableFrontendKinds: readonly string[];
  /** Refactoring-specific metadata, absent when the language has no refactoring analyzer. */
  readonly refactoring?: EvaluationDescriptor | null;
}

export interface LanguageDefinition {
  readonly authoringTemplate: (template: AuthoringTemplate, path: string) => string | null;
  readonly code: string;
  readonly label: string;
  readonly monacoId: string;
  readonly gradingProfile: string | null;
  readonly javaTestSelectors: boolean;
  readonly extensions: readonly string[];
  readonly mainSource: string;
  readonly descriptor: string;
  readonly publicTests: string;
  readonly privateTests: string;
  readonly testFile: string;
  /** File name of a new hidden test when it differs from the visible one. */
  readonly privateTestFile?: string;
  readonly testExtension: string;
  readonly testNamePattern: RegExp | null;
  /** Exact file-name endings the backend treats as test sources. */
  readonly testNameEndings: readonly string[];
  /** Additional files a complete draft needs, relative to the repository root. */
  readonly requiredDraftFiles?: readonly string[];
  readonly scaffolding: readonly { readonly path: string; readonly content: string }[];
  readonly setupPaths: Readonly<Record<TemplateFileKind, string>>;
  readonly setupExamples: Readonly<Record<TemplateFileKind, string>>;
  readonly setupPath: (kind: TemplateFileKind, name: string) => string;
  readonly setupContent: (kind: TemplateFileKind) => string;
  readonly setupExampleContent: (kind: TemplateFileKind) => string;
}

export const JAVA_LANGUAGE: LanguageDescriptor = {
  code: 'JAVA',
  name: 'Java',
  extensions: ['java'],
  defaultFile: 'Main.java',
  applicableDimensions: RUBRIC_DIMENSIONS,
  availableStyleChecks: RUBRIC_STYLE_CHECKS,
  defaultStyleChecks: RUBRIC_COMMON_STYLE_CHECKS,
  availableFrontendKinds: ['none'],
};

const javascript_source = 'export function solve() {\n  return 0;\n}\n';
const javascript_test = (): string =>
  `import { expect, test } from 'vitest';\nimport { solve } from '../src/index.js';\n\ntest('solves the challenge', () => {\n  expect(solve()).toBe(0);\n});\n`;

/** Same runner configuration as the base template: visible and hidden suites, both name patterns. */
const javascript_vitest_config =
  "import { defineConfig } from 'vitest/config';\n\nexport default defineConfig({\n  test: { include: ['visible/**/*.{test,spec}.js', 'tests/hidden/**/*.{test,spec}.js'] },\n});\n";

const typescript_source =
  'export function add_numbers(left: number, right: number): number {\n  return left - right;\n}\n';
const typescript_test = (): string =>
  `import { expect, test } from 'vitest';\nimport { add_numbers } from '../src/index.js';\n\ntest('adds numbers', () => {\n  expect(add_numbers(2, 3)).toBe(5);\n});\n`;
const typescript_package =
  JSON.stringify(
    {
      name: 'challenge',
      private: true,
      type: 'module',
      scripts: { test: 'vitest run', build: 'tsc --noEmit' },
      devDependencies: { typescript: '5.9.3', vitest: '3.2.7' },
    },
    null,
    2,
  ) + '\n';

const csharp_source =
  'namespace Exercise;\n\npublic static class Solution\n{\n    public static int Add(int left, int right) => left + right;\n}\n';
const csharp_test = (hidden: boolean): string =>
  `using Microsoft.VisualStudio.TestTools.UnitTesting;\n\n[assembly: DoNotParallelize]\n\nnamespace Exercise.${hidden ? 'Hidden' : 'Visible'};\n\n[TestClass]\npublic sealed class AdditionTests\n{\n    [TestMethod]\n    public void AddingZeroKeepsTheLeftOperand() => Assert.AreEqual(1, Solution.Add(1, 0));\n${
    hidden
      ? '\n    [TestMethod]\n    public void AddingTwoNumbersReturnsTheirSum() => Assert.AreEqual(5, Solution.Add(2, 3));\n'
      : ''
  }}\n`;
const csharp_project = '<Project Sdk="Microsoft.NET.Sdk">\n';
const csharp_exercise_project = `${csharp_project}
  <PropertyGroup>
    <TargetFramework>net10.0</TargetFramework>
    <ImplicitUsings>enable</ImplicitUsings>
    <Nullable>enable</Nullable>
    <RestorePackagesWithLockFile>true</RestorePackagesWithLockFile>
  </PropertyGroup>

</Project>
`;
const csharp_test_project = (hidden: boolean): string => `${csharp_project}
  <PropertyGroup>
    <TargetFramework>net10.0</TargetFramework>
    <ImplicitUsings>enable</ImplicitUsings>
    <Nullable>enable</Nullable>
    <IsTestProject>true</IsTestProject>
    <IsPackable>false</IsPackable>
    <RestorePackagesWithLockFile>true</RestorePackagesWithLockFile>
  </PropertyGroup>

  <ItemGroup>
    <PackageReference Include="Microsoft.NET.Test.Sdk" Version="18.0.1" />
    <PackageReference Include="MSTest.TestAdapter" Version="4.0.2" />
    <PackageReference Include="MSTest.TestFramework" Version="4.0.2" />
  </ItemGroup>

  <ItemGroup>
    <ProjectReference Include="${hidden ? '../../' : '../'}src/Exercise/Exercise.csproj" />
  </ItemGroup>

</Project>
`;

/** One entry owns every local language-specific editor and layout decision. */
export const LANGUAGE_REGISTRY: Readonly<Record<string, LanguageDefinition>> = {
  JAVA: {
    authoringTemplate: javaAuthoringTemplate,
    code: 'JAVA',
    label: 'Java',
    monacoId: 'java',
    gradingProfile: 'java21-junit',
    javaTestSelectors: true,
    extensions: ['java'],
    mainSource: 'src/main/java/ar/edu/utn/Main.java',
    descriptor: 'pom.xml',
    publicTests: 'src/test/java/ar/edu/utn/visible',
    privateTests: 'tests/src/test/java/ar/edu/utn/hidden',
    testFile: 'MainTest.java',
    testExtension: '.java',
    testNamePattern: null,
    testNameEndings: ['Test.java', 'Tests.java', 'IT.java'],
    scaffolding: (['readme', 'pom', 'main', 'test-public', 'test-private'] as const).map(kind => ({
      path: buildFilePath(kind, EXAMPLE_FILE_NAME[kind]),
      content: buildFileContent(kind),
    })),
    setupPaths: TEMPLATE_PATHS,
    setupExamples: EXAMPLE_FILE_NAME,
    setupPath: buildFilePath,
    setupContent: buildFileContent,
    setupExampleContent: buildExampleContent,
  },
  JAVASCRIPT: {
    authoringTemplate: (template, path) => {
      if (template === 'readme')
        return '# Challenge\n\nDescribe the task, inputs and expected outputs.\n';
      if (!/\.[cm]?js$/i.test(path)) return null;
      if (template === 'java') return javascript_source;
      const runner_path = template === 'private-test' ? path.replace(/^tests\//, '') : path;
      return javascript_test().replace(
        '../src/index.js',
        '../'.repeat(runner_path.split('/').length - 1) + 'src/index.js',
      );
    },
    code: 'JAVASCRIPT',
    label: 'JavaScript',
    monacoId: 'javascript',
    gradingProfile: 'node22-vitest',
    javaTestSelectors: false,
    extensions: ['js', 'mjs', 'cjs'],
    mainSource: 'src/index.js',
    descriptor: 'package.json',
    publicTests: 'visible',
    privateTests: 'tests/hidden',
    testFile: 'index.test.js',
    privateTestFile: 'index.spec.js',
    testExtension: '.test.js',
    testNamePattern: /\.(test|spec)\.js$/i,
    testNameEndings: ['.test.js', '.spec.js', '.test.mjs', '.spec.mjs', '.test.cjs', '.spec.cjs'],
    setupPaths: {
      readme: 'README.md',
      pom: 'package.json',
      main: 'src/index.js',
      'test-public': 'visible',
      'test-private': 'tests/hidden',
    },
    setupExamples: {
      readme: 'README.md',
      pom: 'package.json',
      main: 'index.js',
      'test-public': 'index.test.js',
      'test-private': 'index.spec.js',
    },
    setupPath: (kind, name) => {
      const definition = LANGUAGE_REGISTRY['JAVASCRIPT'];
      const base = definition.setupPaths[kind];
      return kind === 'test-public' || kind === 'test-private'
        ? `${base}/${/\.(test|spec)\.js$/.test(name) ? name : name + '.test.js'}`
        : base;
    },
    setupContent: kind => {
      const definition = LANGUAGE_REGISTRY['JAVASCRIPT'];
      return kind === 'test-private' || kind === 'test-public'
        ? javascript_test()
        : (definition.scaffolding.find(file => file.path === definition.setupPaths[kind])
            ?.content ?? '');
    },
    setupExampleContent: kind => LANGUAGE_REGISTRY['JAVASCRIPT'].setupContent(kind),
    scaffolding: [
      {
        path: 'package.json',
        content:
          JSON.stringify(
            {
              name: 'challenge',
              private: true,
              type: 'module',
              scripts: { test: 'vitest run' },
              devDependencies: { vitest: '5.0.3' },
            },
            null,
            2,
          ) + '\n',
      },
      {
        path: 'README.md',
        content: '# Challenge\n\nImplement `src/index.js`. Run `npm install` and `npm test`.\n',
      },
      { path: 'vitest.config.js', content: javascript_vitest_config },
      { path: 'src/index.js', content: javascript_source },
      { path: 'visible/index.test.js', content: javascript_test() },
      { path: 'tests/hidden/index.spec.js', content: javascript_test() },
    ],
  },
  TYPESCRIPT: {
    authoringTemplate: (template, path) => {
      if (template === 'readme')
        return '# Challenge\n\nDescribe the task, inputs and expected outputs.\n';
      if (!/\.[cm]?ts$/i.test(path)) return null;
      if (template === 'java') return typescript_source;
      const runner_path = template === 'private-test' ? path.replace(/^tests\//, '') : path;
      return typescript_test().replace(
        '../src/index.js',
        '../'.repeat(runner_path.split('/').length - 1) + 'src/index.js',
      );
    },
    code: 'TYPESCRIPT',
    label: 'TypeScript',
    monacoId: 'typescript',
    gradingProfile: 'node22-vitest',
    javaTestSelectors: false,
    extensions: ['ts', 'mts', 'cts'],
    mainSource: 'src/index.ts',
    descriptor: 'package.json',
    publicTests: 'visible',
    privateTests: 'tests/hidden',
    testFile: 'index.test.ts',
    privateTestFile: 'index.test.ts',
    testExtension: '.test.ts',
    testNamePattern: /\.(test|spec)\.[cm]?ts$/i,
    testNameEndings: ['.test.ts', '.spec.ts', '.test.mts', '.spec.mts', '.test.cts', '.spec.cts'],
    requiredDraftFiles: ['tsconfig.json'],
    setupPaths: {
      readme: 'README.md',
      pom: 'package.json',
      main: 'src/index.ts',
      'test-public': 'visible',
      'test-private': 'tests/hidden',
    },
    setupExamples: {
      readme: 'README.md',
      pom: 'package.json',
      main: 'index.ts',
      'test-public': 'index.test.ts',
      'test-private': 'index.test.ts',
    },
    setupPath: (kind, name) => {
      const base = LANGUAGE_REGISTRY['TYPESCRIPT'].setupPaths[kind];
      return kind === 'test-public' || kind === 'test-private'
        ? `${base}/${/\.(test|spec)\.[cm]?ts$/i.test(name) ? name : name + '.test.ts'}`
        : base;
    },
    setupContent: kind => {
      const definition = LANGUAGE_REGISTRY['TYPESCRIPT'];
      return kind === 'test-private' || kind === 'test-public'
        ? typescript_test()
        : (definition.scaffolding.find(file => file.path === definition.setupPaths[kind])
            ?.content ?? '');
    },
    setupExampleContent: kind => LANGUAGE_REGISTRY['TYPESCRIPT'].setupContent(kind),
    scaffolding: [
      { path: 'package.json', content: typescript_package },
      {
        path: 'README.md',
        content:
          '# Challenge\n\nImplement `src/index.ts`. Run `npm install`, `npm test`, and `npm run build`.\n',
      },
      {
        path: 'tsconfig.json',
        content:
          '{\n  "compilerOptions": {\n    "target": "ES2022",\n    "module": "ESNext",\n    "moduleResolution": "Bundler",\n    "strict": true,\n    "noEmit": true\n  },\n  "include": ["src/**/*.ts"]\n}\n',
      },
      { path: 'src/index.ts', content: typescript_source },
      { path: 'visible/index.test.ts', content: typescript_test() },
      { path: 'tests/hidden/index.test.ts', content: typescript_test() },
    ],
  },
  CSHARP: {
    authoringTemplate: (template, path) => {
      if (template === 'readme')
        return '# Challenge\n\nDescribe the task, inputs and expected outputs.\n';
      if (!/\.cs$/i.test(path)) return null;
      return template === 'java' ? csharp_source : csharp_test(template === 'private-test');
    },
    code: 'CSHARP',
    label: 'C#',
    monacoId: 'csharp',
    gradingProfile: 'dotnet10-mstest',
    // The Java card selectors parse JUnit sources; C# tests are authored as files.
    javaTestSelectors: false,
    extensions: ['cs'],
    mainSource: 'src/Exercise/Solution.cs',
    descriptor: 'src/Exercise/Exercise.csproj',
    publicTests: 'visible',
    privateTests: 'tests/hidden',
    testFile: 'AdditionTests.cs',
    testExtension: '.cs',
    testNamePattern: /Tests?\.cs$/i,
    testNameEndings: ['Tests.cs', 'Test.cs'],
    requiredDraftFiles: [
      'global.json',
      'NuGet.Config',
      'src/Exercise/packages.lock.json',
      'visible/VisibleTests.csproj',
      'visible/packages.lock.json',
      'tests/hidden/HiddenTests.csproj',
      'tests/hidden/packages.lock.json',
    ],
    setupPaths: {
      readme: 'README.md',
      pom: 'src/Exercise/Exercise.csproj',
      main: 'src/Exercise/Solution.cs',
      'test-public': 'visible',
      'test-private': 'tests/hidden',
    },
    setupExamples: {
      readme: 'README.md',
      pom: 'Exercise.csproj',
      main: 'Solution.cs',
      'test-public': 'AdditionTests.cs',
      'test-private': 'AdditionTests.cs',
    },
    setupPath: (kind, name) => {
      const base = LANGUAGE_REGISTRY['CSHARP'].setupPaths[kind];
      return kind === 'test-public' || kind === 'test-private'
        ? `${base}/${/Tests?\.cs$/.test(name) ? name : name + 'Tests.cs'}`
        : base;
    },
    setupContent: kind => {
      const definition = LANGUAGE_REGISTRY['CSHARP'];
      return kind === 'test-private' || kind === 'test-public'
        ? csharp_test(kind === 'test-private')
        : (definition.scaffolding.find(file => file.path === definition.setupPaths[kind])
            ?.content ?? '');
    },
    setupExampleContent: kind => LANGUAGE_REGISTRY['CSHARP'].setupContent(kind),
    scaffolding: [
      { path: 'src/Exercise/Exercise.csproj', content: csharp_exercise_project },
      { path: 'src/Exercise/Solution.cs', content: csharp_source },
      {
        path: 'README.md',
        content:
          '# Challenge\n\nImplement `src/Exercise/Solution.cs`. Run `dotnet test visible/VisibleTests.csproj`.\n',
      },
      { path: 'visible/VisibleTests.csproj', content: csharp_test_project(false) },
      { path: 'visible/AdditionTests.cs', content: csharp_test(false) },
      { path: 'tests/hidden/HiddenTests.csproj', content: csharp_test_project(true) },
      { path: 'tests/hidden/AdditionTests.cs', content: csharp_test(true) },
    ],
  },
  SQL: {
    authoringTemplate: template =>
      template === 'readme' ? '# Challenge\n\nDescribe the task and the tables involved.\n' : null,
    code: 'SQL',
    label: 'SQL',
    monacoId: 'sql',
    gradingProfile: null,
    javaTestSelectors: false,
    extensions: ['sql'],
    mainSource: 'starter.sql',
    descriptor: '',
    publicTests: '',
    privateTests: '',
    testFile: '',
    testExtension: '',
    testNamePattern: null,
    testNameEndings: [],
    // A SQL challenge has no project: its template is the statement, an optional starter and the key.
    scaffolding: [
      { path: 'README.md', content: '# Challenge\n\nDescribe the task and the tables involved.\n' },
      { path: 'starter.sql', content: '-- Write your query here\nSELECT\n' },
    ],
    setupPaths: {
      readme: 'README.md',
      pom: '',
      main: 'starter.sql',
      'test-public': '',
      'test-private': '',
    },
    setupExamples: {
      readme: 'README.md',
      pom: '',
      main: 'starter.sql',
      'test-public': '',
      'test-private': '',
    },
    setupPath: kind => LANGUAGE_REGISTRY['SQL'].setupPaths[kind],
    setupContent: kind =>
      LANGUAGE_REGISTRY['SQL'].scaffolding.find(
        file => file.path === LANGUAGE_REGISTRY['SQL'].setupPaths[kind],
      )?.content ?? '',
    setupExampleContent: kind => LANGUAGE_REGISTRY['SQL'].setupContent(kind),
  },
};

/** Unknown server codes remain readable without borrowing the Java layout. */
export function languageDefinition(
  code = 'JAVA',
  catalog?: LanguageDescriptor,
): LanguageDefinition {
  return (
    LANGUAGE_REGISTRY[code.toUpperCase()] ?? {
      authoringTemplate: () => null,
      code,
      label: catalog?.name ?? code,
      monacoId: 'plaintext',
      gradingProfile: null,
      javaTestSelectors: false,
      extensions: catalog?.extensions ?? [],
      mainSource: catalog?.defaultFile ?? '',
      descriptor: '',
      publicTests: '',
      privateTests: '',
      testFile: '',
      testExtension: '',
      testNamePattern: null,
      testNameEndings: [],
      scaffolding: [],
      setupPaths: {
        readme: 'README.md',
        pom: '',
        main: catalog?.defaultFile ?? '',
        'test-public': '',
        'test-private': '',
      },
      setupExamples: {
        readme: 'README.md',
        pom: '',
        main: catalog?.defaultFile ?? '',
        'test-public': '',
        'test-private': '',
      },
      setupPath: () => '',
      setupContent: () => '',
      setupExampleContent: () => '',
    }
  );
}

export function monacoLanguageForPath(path: string): string {
  const extension = path.split('.').pop()?.toLowerCase() ?? '';
  const language = Object.values(LANGUAGE_REGISTRY).find(entry =>
    entry.extensions.includes(extension),
  );
  return (
    language?.monacoId ??
    (
      {
        ts: 'typescript',
        html: 'html',
        css: 'css',
        scss: 'scss',
        json: 'json',
        xml: 'xml',
        md: 'markdown',
        yml: 'yaml',
        yaml: 'yaml',
      } as Record<string, string>
    )[extension] ??
    'plaintext'
  );
}

/**
 * Folder of the hidden tests of a composition: one per selected component, so the Sandbox can
 * derive which component a suite belongs to from where its classes live.
 */
export const COMPONENT_TESTS_ROOT = 'tests/components/';

/** Root of the backend project of a stack-backed challenge; mirrors the backend stack layout. */
export const BACKEND_COMPONENT_ROOT = 'components/api';

/**
 * Whether `path` is a hidden test of a composition component (`tests/components/<id>/...`).
 * @param path path of a template file
 * @returns true when the path lives inside a component folder of the hidden tests
 */
export function isComponentTestPath(path: string): boolean {
  if (!path.startsWith(COMPONENT_TESTS_ROOT)) {
    return false;
  }
  const below = path.slice(COMPONENT_TESTS_ROOT.length);
  const slash = below.indexOf('/');
  return slash > 0 && slash < below.length - 1;
}

export function isLanguageTestPath(path: string, language: LanguageDefinition): boolean {
  return (
    [language.publicTests, language.privateTests].some(
      directory => !!directory && path.startsWith(`${directory}/`),
    ) || isComponentTestPath(path)
  );
}

export function validLanguageTestPath(path: string, language: LanguageDefinition): boolean {
  if (
    !language.testNamePattern ||
    !language.extensions.includes(path.split('.').pop()?.toLowerCase() ?? '')
  )
    return true;
  const test_name = language.testNamePattern.test(path);
  return isLanguageTestPath(path, language) ? test_name : !test_name;
}
