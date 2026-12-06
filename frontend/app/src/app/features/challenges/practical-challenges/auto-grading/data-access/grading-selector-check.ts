import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

import { readGradingSuites } from './cards/grading-yaml-to-cards';
import { testTreeFromFiles } from './test-tree/test-tree-from-files';
import { TestClass } from './test-tree/test-tree.models';
import { VITEST_TEST_FILE_PATTERN } from './test-tree/vitest-names';

/** Path of the grading configuration file inside the challenge draft. */
const GRADING_YAML_PATH = 'tests/grading.yml';

/**
 * Finds test classes, files or methods referenced in `tests/grading.yml` that are absent from the
 * draft's discovered test tree (`testTreeFromFiles`). Used only for diagnostics after a failed
 * execution (`BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE`), never as a preventive blocker because static
 * scanning does not resolve dynamic test titles (`it.each`, `@TestFactory`).
 *
 * Pure; never throws.
 * @param files complete draft files of the challenge workspace
 * @returns missing selectors formatted per dialect (`Class#method` / `Class` for Java/C#, `file > test` / `file` for Vitest)
 */
export function findMissingGradingSelectors(files: readonly WorkspaceFileDto[]): readonly string[] {
  const normalizedFiles = files.map(file =>
    file.path.includes('\\') ? { ...file, path: normalizePath(file.path) } : file,
  );
  const gradingFile = normalizedFiles.find(file => file.path.toLowerCase() === GRADING_YAML_PATH);
  if (!gradingFile || gradingFile.content.trim() === '') {
    return [];
  }

  const suites = readGradingSuites(gradingFile.content);
  if (suites.unsupported || suites.cards.length === 0) {
    return [];
  }

  const tree = testTreeFromFiles(normalizedFiles);
  const classesByName = new Map<string, TestClass[]>();
  for (const testClass of tree) {
    const key = normalizeSelector(testClass.name);
    const group = classesByName.get(key);
    if (group) {
      group.push(testClass);
    } else {
      classesByName.set(key, [testClass]);
    }
  }

  const missing: string[] = [];
  const seen = new Set<string>();
  const addMissing = (selector: string): void => {
    if (selector !== '' && !seen.has(selector)) {
      seen.add(selector);
      missing.push(selector);
    }
  };

  for (const card of suites.cards) {
    const className = normalizeSelector(card.className);
    if (className === '') {
      continue;
    }

    const matches = classesByName.get(className);
    if (!matches || matches.length === 0) {
      addMissing(className);
      continue;
    }

    const isVitest =
      matches.some(testClass => testClass.selectorKind === 'vitest') ||
      VITEST_TEST_FILE_PATTERN.test(className);

    for (const method of card.methods) {
      if (method.trim() === '') {
        continue;
      }
      if (!matches.some(testClass => testClass.methods.includes(method))) {
        addMissing(isVitest ? `${className} > ${method}` : `${className}#${method}`);
      }
    }
  }

  return missing;
}

function normalizePath(path: string): string {
  return path.replaceAll('\\', '/');
}

function normalizeSelector(selector: string): string {
  return normalizePath(selector.trim()).replace(/^\.\//, '');
}
