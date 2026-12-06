import { isMap, isScalar, isSeq } from 'yaml';

import { COMPOSITION_EVALUATION_PATH } from '../../data-access/component-add.wire';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

import {
  GradingYamlParseError,
  parseOrThrow,
  patchGradingSuiteToComponent,
} from './grading-yaml.util';
import { COMPONENT_TESTS_ROOT, testTreeFromFiles } from './test-tree/test-tree-from-files';

/** Root key of the map in `grading.yml`. */
const MAP_KEY = 'suite_to_component';

/** An id YAML reads back as the same text without quotes, unless it is one of {@link YAML_WORDS}. */
const PLAIN_ID = /^[A-Za-z][A-Za-z0-9_-]*$/;

/** Words YAML 1.1 resolves to a boolean or to null. */
const YAML_WORDS: ReadonlySet<string> = new Set([
  'y',
  'n',
  'yes',
  'no',
  'on',
  'off',
  'true',
  'false',
  'null',
]);

/**
 * Writes the `suite_to_component` map a composed `grading.yml` needs, derived from where the hidden
 * tests live: a suite belongs to the selected component whose folder under `tests/components/`
 * holds its classes. It is the rule the backend applies when it saves, so the text the Sandbox
 * validates before the save is the one the save stores.
 *
 * The Sandbox needs the map: it reads the selectors of a mapped suite with the syntax of its
 * component (a Vitest file of a frontend under a Java profile) and refuses a map that misses a
 * suite or names one the file no longer has.
 *
 * The text is returned unchanged when the evaluation selects nothing (a challenge without
 * composition), when the file cannot be read, when no suite has its classes in a component folder
 * (the legacy layout), when a suite cannot be given to exactly one selected component (the backend
 * explains that one on save) and when the map already says the same. Pure; never throws.
 * @param text current `grading.yml` text
 * @param files the draft files: the evaluation and the hidden tests among them
 * @returns the text with the derived map, or the same text
 */
export function syncSuiteToComponent(text: string, files: readonly WorkspaceFileDto[]): string {
  const selected = selectedComponentIds(files);
  if (selected.size === 0 || text.trim() === '') {
    return text;
  }
  const suites = suiteSelectors(text);
  if (suites === null || suites.suites.length === 0) {
    return text;
  }
  const holders = classHolders(files);
  const found = suites.suites.map(suite => ({
    id: suite.id,
    components: new Set(suite.classes.flatMap(name => holders.get(selectorKey(name)) ?? [])),
  }));
  if (found.every(suite => suite.components.size === 0)) {
    return text;
  }
  const derived: [string, string][] = [];
  for (const suite of found) {
    const [component] = suite.components;
    if (suite.components.size !== 1 || !selected.has(component)) {
      return text;
    }
    derived.push([suite.id, component]);
  }
  if (sameMap(derived, suites.current)) {
    return text;
  }
  try {
    return patchGradingSuiteToComponent(text, mapBlock(derived));
  } catch (error) {
    if (error instanceof GradingYamlParseError) {
      return text;
    }
    throw error;
  }
}

/** The components the evaluation of the draft selects; none without a readable evaluation. */
function selectedComponentIds(files: readonly WorkspaceFileDto[]): Set<string> {
  const content = files.find(file => file.path === COMPOSITION_EVALUATION_PATH)?.content;
  if (!content) {
    return new Set();
  }
  try {
    const selected = (JSON.parse(content) as { selected_components?: unknown } | null)
      ?.selected_components;
    return new Set(
      Array.isArray(selected)
        ? selected.filter((id): id is string => typeof id === 'string' && id.trim() !== '')
        : [],
    );
  } catch {
    return new Set();
  }
}

/** The suites of the file with their selected classes, and the map it has; null when unreadable. */
function suiteSelectors(text: string): {
  suites: { id: string; classes: string[] }[];
  current: Map<string, string>;
} | null {
  let doc;
  try {
    doc = parseOrThrow(text);
  } catch {
    return null;
  }
  const rawSuites = doc.get('suites');
  if (!isSeq(rawSuites)) {
    return null;
  }
  const suites: { id: string; classes: string[] }[] = [];
  for (const item of rawSuites.items) {
    const id: unknown = isMap(item) ? item.get('id') : undefined;
    if (!isMap(item) || (typeof id !== 'string' && typeof id !== 'number')) {
      return null;
    }
    const select = item.get('select');
    const classes = isMap(select) ? select.get('classes') : undefined;
    suites.push({
      id: String(id),
      classes: isSeq(classes) ? classes.items.filter(isScalar).map(node => String(node.value)) : [],
    });
  }
  const current = new Map<string, string>();
  const rawMap = doc.get(MAP_KEY);
  if (isMap(rawMap)) {
    rawMap.items.forEach(pair => {
      if (isScalar(pair.key) && isScalar(pair.value)) {
        current.set(String(pair.key.value), String(pair.value.value));
      }
    });
  }
  return { suites, current };
}

/**
 * The components whose folder holds each test class, by the name a suite selects it with: the Java
 * and Vitest classes of the test tree, plus the C# types declared in a component folder, which the
 * tree does not list but the backend resolves (`SuiteToComponentDerivation`).
 */
function classHolders(files: readonly WorkspaceFileDto[]): Map<string, string[]> {
  const holders = new Map<string, string[]>();
  const add = (name: string, component: string): void => {
    const key = selectorKey(name);
    holders.set(key, [...(holders.get(key) ?? []), component]);
  };
  testTreeFromFiles(files).forEach(testClass => {
    if (testClass.component) {
      add(testClass.name, testClass.component);
    }
  });
  files.forEach(file => {
    const component = componentOf(file.path);
    if (component && file.path.toLowerCase().endsWith('.cs')) {
      csharpDeclaredTypes(file.content).forEach(type => add(type, component));
    }
  });
  return holders;
}

/** The id of the folder `tests/components/<id>/` a file sits in, below that folder; null otherwise. */
function componentOf(path: string): string | null {
  const normalized = path.replaceAll('\\', '/');
  if (!normalized.startsWith(COMPONENT_TESTS_ROOT)) {
    return null;
  }
  const below = normalized.slice(COMPONENT_TESTS_ROOT.length);
  const slash = below.indexOf('/');
  return slash > 0 && slash < below.length - 1 ? below.slice(0, slash) : null;
}

/** Comments of a C# source, so a commented declaration does not count. */
const CSHARP_COMMENT = /\/\*[\s\S]*?\*\/|\/\/[^\n]*/g;

/** A block or file-scoped C# namespace. */
const CSHARP_NAMESPACE = /\bnamespace\s+([A-Za-z_][\w.]*)\s*[;{]/g;

/** A C# type that can hold test methods. */
const CSHARP_TYPE = /\b(?:class|record|struct)\s+([A-Za-z_]\w*)/g;

/**
 * The qualified names a C# source declares, with the rule of the backend's
 * `CSharpSourceTypes.declaredTypes`: every type under each namespace and under all of them joined,
 * since a .NET runner names a case by the qualified class and the namespace is not in the path.
 * @param source the C# source
 * @returns the qualified type names
 */
function csharpDeclaredTypes(source: string): Set<string> {
  const code = source.replace(CSHARP_COMMENT, ' ');
  const namespaces = [...code.matchAll(CSHARP_NAMESPACE)].map(match => match[1]);
  const qualifiers = new Set([...namespaces, namespaces.join('.')]);
  const types = new Set<string>();
  for (const [, type] of code.matchAll(CSHARP_TYPE)) {
    qualifiers.forEach(qualifier => types.add(qualifier === '' ? type : `${qualifier}.${type}`));
  }
  return types;
}

/** A selector as the tree names its class: no `./`, `/` separators and no nested `$Inner` part. */
function selectorKey(selector: string): string {
  const path = selector.trim().replaceAll('\\', '/').replace(/^\.\//, '');
  const nested = path.indexOf('$');
  return nested < 0 ? path : path.slice(0, nested);
}

function sameMap(
  derived: readonly [string, string][],
  current: ReadonlyMap<string, string>,
): boolean {
  return (
    derived.length === current.size &&
    derived.every(([suite, component]) => current.get(suite) === component)
  );
}

function mapBlock(derived: readonly [string, string][]): string {
  return [
    `${MAP_KEY}:`,
    ...derived.map(([suite, component]) => `  ${scalar(suite)}: ${scalar(component)}`),
    '',
  ].join('\n');
}

function scalar(value: string): string {
  return PLAIN_ID.test(value) && !YAML_WORDS.has(value.toLowerCase())
    ? value
    : `"${value.replaceAll('\\', '\\\\').replaceAll('"', '\\"')}"`;
}
