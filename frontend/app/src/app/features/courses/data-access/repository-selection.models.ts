/**
 * Models and pure helpers to choose what students see of a GITHUB_REPO (tpi-course): the whole
 * tree of a commit before publishing, the rules the backend keeps, and the files they select.
 *
 * A rule names a file, or a folder with everything inside. Without include rules everything is in;
 * an exclude wins inside an included folder. The board works with the set of selected files and
 * turns it into the fewest rules: a folder whose files are all selected becomes one rule, so a file
 * added to it later in the repository shows up on the next refresh.
 */

import { CourseContentRepository } from './course-content.models';
import { RepositoryEntry } from './repository-browser.models';

/** Answer of POST /course-cohorts/{id}/contents/repository-preview: nothing is saved yet. */
export interface RepositoryPreview {
  repository: CourseContentRepository;
  /** Every file and folder of the commit, in path order. */
  entries: RepositoryEntry[];
}

/** The rules of GET and PUT /course-contents/{id}/repository/selection. */
export interface RepositorySelectionRules {
  includePaths: string[];
  excludePaths: string[];
}

/** A folder or a file of the tree, with what it holds. */
export interface RepositoryTreeNode {
  entry: RepositoryEntry;
  children: RepositoryTreeNode[];
  /** Files at any depth below a folder; the file itself for a file. */
  files: string[];
}

/** How much of the repository the selection keeps. */
export interface RepositorySelectionSummary {
  files: number;
  totalFiles: number;
  /** Bytes of the selected files whose size is known. */
  bytes: number;
}

/** The whole repository: no rules at all. */
export const WHOLE_REPOSITORY: RepositorySelectionRules = { includePaths: [], excludePaths: [] };

/** Builds the tree of a flat list in path order: folders first, then files, each group by name. */
export function repositoryTree(entries: readonly RepositoryEntry[]): RepositoryTreeNode[] {
  const nodes = new Map<string, RepositoryTreeNode>();
  const roots: RepositoryTreeNode[] = [];
  for (const entry of entries) {
    nodes.set(entry.path, { entry, children: [], files: [] });
  }
  for (const node of nodes.values()) {
    const parent = nodes.get(parentOf(node.entry.path));
    (parent ? parent.children : roots).push(node);
  }
  for (const root of roots) collectFiles(root);
  sortTree(roots);
  return roots;
}

/** Every file of the list. */
export function allFiles(entries: readonly RepositoryEntry[]): string[] {
  return entries.filter(entry => entry.type === 'FILE').map(entry => entry.path);
}

/** The files the saved rules publish; every file when there are none. */
export function filesSelectedBy(
  entries: readonly RepositoryEntry[],
  rules: RepositorySelectionRules,
): Set<string> {
  return new Set(allFiles(entries).filter(path => ruleKeeps(rules, path)));
}

/** True when the rules publish a file, the same way the backend decides it. */
export function ruleKeeps(rules: RepositorySelectionRules, path: string): boolean {
  const included = rules.includePaths.length === 0 || names(rules.includePaths, path);
  return included && !names(rules.excludePaths, path);
}

/**
 * The fewest include rules that select exactly these files. Every file selected means the whole
 * repository, so no rule is sent and new files keep coming in.
 */
export function rulesFor(
  tree: readonly RepositoryTreeNode[],
  selected: ReadonlySet<string>,
): RepositorySelectionRules {
  if (tree.every(node => isWhole(node, selected))) return WHOLE_REPOSITORY;
  const includePaths: string[] = [];
  const visit = (nodes: readonly RepositoryTreeNode[]): void => {
    for (const node of nodes) {
      const count = selectedCount(node, selected);
      if (count === 0) continue;
      if (count === node.files.length) {
        includePaths.push(node.entry.path);
      } else {
        visit(node.children);
      }
    }
  };
  visit(tree);
  return { includePaths, excludePaths: [] };
}

/** Selected files of a folder, or 1/0 for a file. */
export function selectedCount(node: RepositoryTreeNode, selected: ReadonlySet<string>): number {
  return node.files.reduce((count, path) => (selected.has(path) ? count + 1 : count), 0);
}

/** The selection with every file of a folder (or one file) added or taken out. */
export function toggled(
  selected: ReadonlySet<string>,
  node: RepositoryTreeNode,
  checked: boolean,
): Set<string> {
  const next = new Set(selected);
  for (const path of node.files) {
    if (checked) next.add(path);
    else next.delete(path);
  }
  return next;
}

/** What students will browse: the selected files and the folders that hold them, in path order. */
export function selectedEntries(
  entries: readonly RepositoryEntry[],
  selected: ReadonlySet<string>,
): RepositoryEntry[] {
  const folders = new Set<string>();
  for (const path of selected) {
    for (let folder = parentOf(path); folder; folder = parentOf(folder)) folders.add(folder);
  }
  return entries.filter(entry =>
    entry.type === 'FILE' ? selected.has(entry.path) : folders.has(entry.path),
  );
}

export function selectionSummary(
  entries: readonly RepositoryEntry[],
  selected: ReadonlySet<string>,
): RepositorySelectionSummary {
  let files = 0;
  let totalFiles = 0;
  let bytes = 0;
  for (const entry of entries) {
    if (entry.type !== 'FILE') continue;
    totalFiles++;
    if (selected.has(entry.path)) {
      files++;
      bytes += entry.size ?? 0;
    }
  }
  return { files, totalFiles, bytes };
}

/** True when two selections hold the same files. */
export function sameSelection(a: ReadonlySet<string>, b: ReadonlySet<string>): boolean {
  return a.size === b.size && [...a].every(path => b.has(path));
}

function isWhole(node: RepositoryTreeNode, selected: ReadonlySet<string>): boolean {
  return selectedCount(node, selected) === node.files.length;
}

// A rule names a path when it is that path or one of the folders above it.
function names(rules: readonly string[], path: string): boolean {
  return rules.some(rule => path === rule || path.startsWith(`${rule}/`));
}

function parentOf(path: string): string {
  const slash = path.lastIndexOf('/');
  return slash < 0 ? '' : path.slice(0, slash);
}

function collectFiles(node: RepositoryTreeNode): string[] {
  node.files = node.entry.type === 'FILE' ? [node.entry.path] : node.children.flatMap(collectFiles);
  return node.files;
}

function sortTree(nodes: RepositoryTreeNode[]): void {
  nodes.sort(
    (a, b) =>
      Number(a.entry.type === 'FILE') - Number(b.entry.type === 'FILE') ||
      a.entry.name.localeCompare(b.entry.name, undefined, { sensitivity: 'base' }),
  );
  for (const node of nodes) sortTree(node.children);
}
