import { WorkspaceFileDto } from './practical-challenges.models';

/**
 * Files of a practical challenge draft that break running or grading when changed by hand.
 *
 * `critical`: the damage reaches every submission and only shows up at grading time, so opening the
 * file asks for confirmation. `caution`: it breaks a concrete part (the Desktop run, a config) and
 * is flagged with an icon, a banner above the editor and marks on the sensitive lines.
 */
export type RiskLevel = 'critical' | 'caution';

/** Technology family of a component, read from `.tpi/composition.json`. */
export type RiskyComponentKind = 'spring' | 'angular' | 'js-ts' | 'dotnet';

/** A component of the draft: its folder (repo-relative, no trailing slash) and its family. */
export interface RiskyComponent {
  readonly id: string;
  readonly root: string;
  readonly kind: RiskyComponentKind | null;
}

/** What the page shows for a risky file: the level and the i18n key of its explanation. */
export interface RiskyPathMatch {
  readonly ruleId: string;
  readonly level: RiskLevel;
  readonly messageKey: string;
}

/** One sensitive range of lines inside a risky file, 1-based and inclusive. */
export interface RiskyLineMatch {
  readonly from: number;
  readonly to: number;
  readonly level: RiskLevel;
  readonly messageKey: string;
}

const KEY = 'practicalAuthoringV2.risk';

/** Wire path of the composition document; kept local so this module has no cyclic imports. */
const COMPOSITION_FILE = '.tpi/composition.json';

type Scope = 'repo' | RiskyComponentKind;

interface Mark {
  readonly from: number;
  readonly to: number;
  readonly level: RiskLevel;
  readonly id: string;
}

interface Rule {
  readonly id: string;
  readonly level: RiskLevel;
  readonly scope: Scope;
  /** Higher wins when several rules match the same path. */
  readonly specificity: number;
  /** Tests the repo-relative path (repo scope) or the path relative to the component root. */
  readonly test: (path: string) => boolean;
  readonly moveGuard?: boolean;
  readonly marks?: (lines: readonly string[]) => readonly Mark[];
}

const TESTS_COMPONENT = /^tests\/components\/([^/]+)\/(.+)$/;

// ---------------------------------------------------------------- line scanning helpers

function stripStrings(line: string): string {
  return line.replace(/"(?:[^"\\]|\\.)*"/g, '""');
}

/** 1-based lines whose text matches `pattern`, each as its own mark. */
function lineMarks(
  lines: readonly string[],
  pattern: RegExp,
  level: RiskLevel,
  id: string,
): Mark[] {
  const marks: Mark[] = [];
  lines.forEach((line, index) => {
    if (pattern.test(line)) marks.push({ from: index + 1, to: index + 1, level, id });
  });
  return marks;
}

/** Last 0-based line index of the bracketed JSON value that starts on line `start`. */
function bracketEnd(lines: readonly string[], start: number): number {
  let depth = 0;
  for (let index = start; index < lines.length; index++) {
    for (const char of stripStrings(lines[index])) {
      if (char === '{' || char === '[') depth++;
      else if (char === '}' || char === ']') depth--;
    }
    if (depth <= 0) return index;
  }
  return lines.length - 1;
}

/** Marks the whole bracketed value of each JSON key line matching `pattern`. */
function jsonBlocks(
  lines: readonly string[],
  pattern: RegExp,
  level: RiskLevel,
  id: string,
): Mark[] {
  const marks: Mark[] = [];
  lines.forEach((line, index) => {
    if (pattern.test(line)) {
      marks.push({ from: index + 1, to: bracketEnd(lines, index) + 1, level, id });
    }
  });
  return marks;
}

/** Marks a YAML key and everything indented under it (a list at the key column included). */
function yamlBlocks(
  lines: readonly string[],
  pattern: RegExp,
  level: RiskLevel,
  id: string,
): Mark[] {
  const marks: Mark[] = [];
  lines.forEach((line, index) => {
    const match = pattern.exec(line);
    if (!match) return;
    const indent = match[1].length;
    let end = index;
    for (let next = index + 1; next < lines.length; next++) {
      const text = lines[next];
      if (text.trim() === '') continue;
      const nextIndent = text.length - text.trimStart().length;
      const listAtKey = nextIndent === indent && text.trimStart().startsWith('-');
      if (nextIndent > indent || listAtKey) end = next;
      else break;
    }
    marks.push({ from: index + 1, to: end + 1, level, id });
  });
  return marks;
}

/** Top-level `<tag>` ... `</tag>` ranges (nested same-name tags are part of the outer one). */
function xmlBlocks(lines: readonly string[], tag: string, level: RiskLevel, id: string): Mark[] {
  const open = new RegExp(`<${tag}(?:\\s[^>]*)?>`, 'g');
  const close = new RegExp(`</${tag}>`, 'g');
  const marks: Mark[] = [];
  let depth = 0;
  let from = 0;
  lines.forEach((line, index) => {
    const opens = line.match(open)?.length ?? 0;
    const closes = line.match(close)?.length ?? 0;
    if (depth === 0 && opens > 0) from = index + 1;
    depth += opens - closes;
    if (depth <= 0 && (opens > 0 || closes > 0) && from > 0) {
      marks.push({ from, to: index + 1, level, id });
      depth = 0;
      from = 0;
    }
  });
  return marks;
}

/**
 * Single-line marks win over the blocks that contain them, so a block is split around them and no
 * line carries two marks.
 */
function resolve(marks: readonly Mark[]): readonly Mark[] {
  const singles = marks.filter(mark => mark.from === mark.to);
  const result: Mark[] = [];
  for (const mark of marks) {
    if (mark.from === mark.to) {
      result.push(mark);
      continue;
    }
    let from = mark.from;
    for (const single of singles) {
      if (single.from < mark.from || single.from > mark.to || single.id === mark.id) continue;
      if (single.from > from) result.push({ ...mark, from, to: single.from - 1 });
      from = single.from + 1;
    }
    if (from <= mark.to) result.push({ ...mark, from, to: mark.to });
  }
  return result.sort((a, b) => a.from - b.from);
}

// ---------------------------------------------------------------- rules

type PathTest = (path: string) => boolean;

const exact =
  (...paths: string[]): PathTest =>
  path =>
    paths.includes(path);
const baseName = (path: string): string => path.slice(path.lastIndexOf('/') + 1);
const inTestsOf =
  (test: (rest: string) => boolean): PathTest =>
  path => {
    const match = TESTS_COMPONENT.exec(path);
    return !!match && test(match[2]);
  };

const RULES: readonly Rule[] = [
  // Repo root and tests branch.
  {
    id: 'compositionJson',
    level: 'critical',
    scope: 'repo',
    specificity: 3,
    test: exact(COMPOSITION_FILE),
    marks: lines => [
      ...lineMarks(
        lines,
        /^\s*"(id|stack_id|technology_id)"\s*:/,
        'critical',
        'compositionIdentity',
      ),
      ...lineMarks(lines, /^\s*"root"\s*:/, 'critical', 'compositionRoot'),
      ...jsonBlocks(lines, /^\s*"tests"\s*:/, 'caution', 'compositionTests'),
    ],
  },
  {
    id: 'tpiReserved',
    level: 'caution',
    scope: 'repo',
    specificity: 1,
    test: path => path.startsWith('.tpi/'),
  },
  {
    id: 'evaluationJson',
    level: 'critical',
    scope: 'repo',
    specificity: 2,
    test: exact('tests/composition-evaluation.json'),
    marks: lines => lineMarks(lines, /^\s*"source_root"\s*:/, 'critical', 'evaluationSourceRoot'),
  },
  {
    id: 'gradingYml',
    level: 'critical',
    scope: 'repo',
    specificity: 2,
    test: exact('tests/grading.yml'),
    marks: lines => [
      ...lineMarks(lines, /^\s*(?:-\s+)?profile\s*:/, 'critical', 'gradingProfile'),
      ...yamlBlocks(
        lines,
        /^(\s*(?:-\s+)?)suite_to_component\s*:/,
        'critical',
        'gradingSuiteToComponent',
      ),
      ...yamlBlocks(lines, /^(\s*(?:-\s+)?)limits\s*:/, 'caution', 'gradingLimits'),
      ...yamlBlocks(lines, /^(\s*(?:-\s+)?)classes\s*:/, 'caution', 'gradingClasses'),
    ],
  },
  {
    id: 'hiddenTests',
    level: 'caution',
    scope: 'repo',
    specificity: 1,
    moveGuard: true,
    test: path => TESTS_COMPONENT.test(path),
  },
  {
    id: 'hiddenJavaTests',
    level: 'caution',
    scope: 'repo',
    specificity: 3,
    moveGuard: true,
    test: inTestsOf(rest => rest.startsWith('src/test/java/ar/edu/utn/hidden/')),
    marks: lines => lineMarks(lines, /^\s*package\s/, 'caution', 'hiddenJavaPackage').slice(0, 1),
  },
  {
    id: 'starterTest',
    level: 'caution',
    scope: 'repo',
    specificity: 4,
    test: inTestsOf(rest => /StarterTest|-starter\.test\./.test(baseName(rest))),
  },
  {
    id: 'hiddenDotnetRestore',
    level: 'critical',
    scope: 'repo',
    specificity: 4,
    test: inTestsOf(
      rest => rest === 'hidden/HiddenTests.csproj' || rest === 'hidden/packages.lock.json',
    ),
  },
  {
    id: 'gitignore',
    level: 'caution',
    scope: 'repo',
    specificity: 2,
    test: exact('.gitignore'),
  },

  // Spring Boot component.
  {
    id: 'pom',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: exact('pom.xml'),
    marks: (lines): readonly Mark[] => {
      const plugins = xmlBlocks(lines, 'plugin', 'caution', 'pomExtraBuild').map(block => {
        const boot = lines
          .slice(block.from - 1, block.to)
          .some(l => l.includes('spring-boot-maven-plugin'));
        return boot ? { ...block, id: 'pomBootPlugin' } : block;
      });
      const dependencies = xmlBlocks(lines, 'dependencies', 'critical', 'pomDependencies').filter(
        block => !plugins.some(plugin => block.from >= plugin.from && block.to <= plugin.to),
      );
      return [
        ...dependencies,
        ...xmlBlocks(lines, 'parent', 'critical', 'pomParent'),
        ...lineMarks(lines, /<java\.version>/, 'critical', 'pomJavaVersion'),
        ...plugins,
        ...xmlBlocks(lines, 'repositories', 'caution', 'pomExtraBuild'),
        ...xmlBlocks(lines, 'pluginRepositories', 'caution', 'pomExtraBuild'),
      ];
    },
  },
  {
    id: 'applicationProperties',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: exact('src/main/resources/application.properties'),
    marks: (lines): readonly Mark[] => {
      const key = (name: string): RegExp => new RegExp(`^\\s*${name}\\s*[=:]`);
      return [
        ...lineMarks(lines, key('server\\.port'), 'caution', 'propsServerPort'),
        ...lineMarks(lines, key('server\\.address'), 'caution', 'propsServerAddress'),
        ...lineMarks(lines, /^\s*spring\.datasource\./, 'critical', 'propsDatasource'),
        ...lineMarks(
          lines,
          /^\s*(?:spring\.sql\.init\.|spring\.jpa\.hibernate\.ddl-auto\s*[=:])/,
          'critical',
          'propsSqlInit',
        ),
        ...lineMarks(lines, /^\s*springdoc\./, 'caution', 'propsSpringdoc'),
        ...lineMarks(lines, /^\s*management\./, 'caution', 'propsManagement'),
      ];
    },
  },
  {
    id: 'schemaSql',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: exact('src/main/resources/schema.sql'),
  },
  {
    id: 'dataSql',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: exact('src/main/resources/data.sql'),
  },
  {
    id: 'testApplicationProperties',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: exact('src/test/resources/application.properties'),
  },
  {
    id: 'applicationClass',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    moveGuard: true,
    test: path => path.startsWith('src/main/java/') && path.endsWith('Application.java'),
    marks: lines => [
      ...lineMarks(lines, /@SpringBootApplication/, 'caution', 'applicationClass'),
      ...lineMarks(lines, /^\s*package\s/, 'caution', 'applicationClass').slice(0, 1),
    ],
  },
  {
    id: 'visibleTests',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: path => /^src\/test\/java\/(?:.+\/)?visible\/.+/.test(path),
  },
  {
    id: 'mavenWrapper',
    level: 'caution',
    scope: 'spring',
    specificity: 2,
    test: path => path.startsWith('.mvn/') || path === 'mvnw' || path === 'mvnw.cmd',
  },

  // Angular frontend.
  {
    id: 'ngPackageJson',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('package.json'),
    marks: (lines): readonly Mark[] => {
      const blocks = jsonBlocks(
        lines,
        /^\s*"(?:dependencies|devDependencies)"\s*:/,
        'caution',
        'packageDependencies',
      );
      const inBlock = (line: number): boolean =>
        blocks.some(block => line >= block.from && line <= block.to);
      const sources = lineMarks(
        lines,
        /^\s*"[^"]+"\s*:\s*"(?:git|http|file:|\.{0,2}\/|~\/)/,
        'caution',
        'packageUnsupportedSources',
      ).filter(mark => inBlock(mark.from));
      return [
        ...lineMarks(lines, /^\s*"start"\s*:/, 'caution', 'packageStart'),
        ...lineMarks(
          lines,
          /^\s*"(?:preinstall|install|postinstall|prepare)"\s*:/,
          'caution',
          'packageInstallScripts',
        ),
        ...blocks,
        ...lineMarks(
          lines,
          /^\s*"(?:@angular\/[^"]+|typescript)"\s*:/,
          'caution',
          'packageAngularVersions',
        ),
        ...sources,
      ];
    },
  },
  {
    id: 'ngPackageLock',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('package-lock.json'),
  },
  {
    id: 'ngAngularJson',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('angular.json'),
    marks: lines => [
      ...lineMarks(lines, /^\s*"builder"\s*:/, 'caution', 'angularBuilder'),
      ...lineMarks(lines, /^\s*"(?:port|host|proxyConfig)"\s*:/, 'caution', 'angularServe'),
      ...lineMarks(lines, /^\s*"(?:browser|index|tsConfig)"\s*:/, 'caution', 'angularEntryFiles'),
    ],
  },
  {
    id: 'ngTsconfig',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('tsconfig.json'),
  },
  {
    id: 'ngTsconfigApp',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('tsconfig.app.json'),
  },
  {
    id: 'ngProxyConf',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    test: exact('proxy.conf.js'),
    marks: lines => lineMarks(lines, /TPI_API_TARGET|^\s*target\s*:/, 'caution', 'proxyTarget'),
  },
  {
    id: 'ngEntryFiles',
    level: 'caution',
    scope: 'angular',
    specificity: 2,
    moveGuard: true,
    test: exact('src/main.ts', 'src/index.html'),
  },

  // JavaScript / TypeScript.
  {
    id: 'jsPackage',
    level: 'caution',
    scope: 'js-ts',
    specificity: 2,
    test: exact('package.json', 'package-lock.json'),
  },
  {
    id: 'jsTsconfig',
    level: 'caution',
    scope: 'js-ts',
    specificity: 2,
    test: path => /^(?:ts|js)config[^/]*\.json$/.test(path),
  },
  {
    id: 'jsBundlerConfig',
    level: 'caution',
    scope: 'js-ts',
    specificity: 2,
    test: path => /^v(?:itest|ite)\.config\.[^/]+$/.test(path),
  },

  // C# / ASP.NET Core.
  {
    id: 'dotnetGlobalJson',
    level: 'caution',
    scope: 'dotnet',
    specificity: 2,
    test: exact('global.json'),
    marks: lines => lineMarks(lines, /^\s*"version"\s*:/, 'caution', 'globalJsonVersion'),
  },
  {
    id: 'dotnetPackagesLock',
    level: 'caution',
    scope: 'dotnet',
    specificity: 2,
    test: path => baseName(path) === 'packages.lock.json',
  },
  {
    id: 'dotnetNugetConfig',
    level: 'caution',
    scope: 'dotnet',
    specificity: 2,
    test: path => baseName(path).toLowerCase() === 'nuget.config',
    marks: lines => lineMarks(lines, /<add\s+key=/i, 'caution', 'nugetSources'),
  },
  {
    id: 'dotnetExerciseCsproj',
    level: 'caution',
    scope: 'dotnet',
    specificity: 2,
    moveGuard: true,
    test: exact('src/Exercise/Exercise.csproj'),
    marks: lines => [
      ...lineMarks(lines, /<(?:Target|Exec|Import|UsingTask)\b/, 'caution', 'csprojTargets'),
      ...lineMarks(lines, /<PackageReference\b/, 'caution', 'csprojPackages'),
    ],
  },
  {
    id: 'dotnetBuildProps',
    level: 'caution',
    scope: 'dotnet',
    specificity: 2,
    test: path => /^Directory\.Build\.(?:props|targets)$/.test(baseName(path)),
  },
];

const RULES_BY_ID = new Map(RULES.map(rule => [rule.id, rule]));

// ---------------------------------------------------------------- components

function kindOf(stackId: string, technologyId: string): RiskyComponentKind | null {
  const stack = stackId.toLowerCase();
  const technology = technologyId.toLowerCase();
  if (technology === 'angular' || stack === 'angular') return 'angular';
  if (stack.includes('spring-boot')) return 'spring';
  if (/aspnet|dotnet|csharp/.test(stack) || /^(?:csharp|dotnet)$/.test(technology)) return 'dotnet';
  if (
    /^(?:javascript|typescript)/.test(stack) ||
    /^(?:node|javascript|typescript)$/.test(technology)
  ) {
    return 'js-ts';
  }
  return null;
}

function normalizeRoot(root: string): string {
  return root
    .replace(/\\/g, '/')
    .replace(/^(?:\.\/)+/, '')
    .replace(/\/+$/, '')
    .replace(/^\.$/, '');
}

function inferSingleKind(files: readonly WorkspaceFileDto[]): RiskyComponentKind | null {
  const has = (test: PathTest): boolean => files.some(file => test(file.path));
  if (has(path => path === 'pom.xml')) return 'spring';
  if (has(path => path === 'angular.json')) return 'angular';
  if (has(path => path === 'global.json' || /^(?:src\/Exercise\/)?[^/]+\.csproj$/.test(path))) {
    return 'dotnet';
  }
  if (has(path => path === 'package.json')) return 'js-ts';
  return null;
}

/** Components the draft declares; empty when the composition is missing or unreadable. */
export function riskyComponents(files: readonly WorkspaceFileDto[]): readonly RiskyComponent[] {
  const raw = files.find(file => file.path === COMPOSITION_FILE)?.content;
  if (raw) {
    try {
      const list = (JSON.parse(raw) as { components?: unknown }).components;
      if (Array.isArray(list)) {
        const parsed = list.flatMap((entry: unknown): RiskyComponent[] => {
          const item = entry as Record<string, unknown> | null;
          if (!item || typeof item['id'] !== 'string') return [];
          const text = (value: unknown): string => (typeof value === 'string' ? value : '');
          return [
            {
              id: item['id'],
              root: normalizeRoot(text(item['root'])),
              kind: kindOf(text(item['stack_id']), text(item['technology_id'])),
            },
          ];
        });
        if (parsed.length > 0) return parsed;
      }
    } catch {
      // An unreadable composition falls back to the classic single-project layout.
    }
  }
  const kind = inferSingleKind(files);
  return kind ? [{ id: '', root: '', kind }] : [];
}

// ---------------------------------------------------------------- matching

function normalizePath(path: string): string {
  return path.replace(/\\/g, '/').replace(/^\/+/, '');
}

function relativeTo(path: string, root: string): string | null {
  if (root === '') return path;
  return path.startsWith(`${root}/`) ? path.slice(root.length + 1) : null;
}

const HIDDEN_RULE_IDS: ReadonlySet<string> = new Set([
  'hiddenTests',
  'hiddenJavaTests',
  'starterTest',
  'hiddenDotnetRestore',
]);

function findRule(path: string, components: readonly RiskyComponent[]): Rule | null {
  const normalized = normalizePath(path);
  const testsMatch = TESTS_COMPONENT.exec(normalized);
  const hiddenOwner = !!testsMatch && components.some(component => component.id === testsMatch[1]);
  const matches = RULES.filter(rule => {
    if (rule.scope === 'repo') {
      if (HIDDEN_RULE_IDS.has(rule.id) && !hiddenOwner) return false;
      return rule.test(normalized);
    }
    return components.some(component => {
      if (component.kind !== rule.scope) return false;
      const relative = relativeTo(normalized, component.root);
      return relative !== null && rule.test(relative);
    });
  });
  // The first of the equally specific rules wins, so the table order is the tie-break.
  return matches.reduce<Rule | null>(
    (best, rule) => (!best || rule.specificity > best.specificity ? rule : best),
    null,
  );
}

/** The rule a repo-relative path falls under, or null when the file is safe to edit. */
export function matchRiskyPath(
  path: string,
  components: readonly RiskyComponent[],
): RiskyPathMatch | null {
  const rule = findRule(path, components);
  return rule
    ? { ruleId: rule.id, level: rule.level, messageKey: `${KEY}.rules.${rule.id}` }
    : null;
}

/**
 * Whether moving or renaming the file by hand breaks the draft: every critical file, the hidden
 * tests of a component (they have to stay in its folder) and the files whose path is fixed.
 */
export function isMoveGuarded(path: string, components: readonly RiskyComponent[]): boolean {
  const rule = findRule(path, components);
  if (!rule) return false;
  return rule.level === 'critical' || rule.moveGuard === true || HIDDEN_RULE_IDS.has(rule.id);
}

/** Sensitive lines of a risky file's current content; empty for any other file. */
export function riskyLineMatches(
  path: string,
  content: string,
  components: readonly RiskyComponent[],
): readonly RiskyLineMatch[] {
  const rule = findRule(path, components);
  if (!rule?.marks) return [];
  const lines = content.split(/\r?\n/);
  return resolve(rule.marks(lines)).map(mark => ({
    from: mark.from,
    to: mark.to,
    level: mark.level,
    messageKey: `${KEY}.lines.${mark.id}`,
  }));
}

/** Whether a rule id exists; lets callers and tests check message keys against the table. */
export function isRiskyRuleId(ruleId: string): boolean {
  return RULES_BY_ID.has(ruleId);
}
