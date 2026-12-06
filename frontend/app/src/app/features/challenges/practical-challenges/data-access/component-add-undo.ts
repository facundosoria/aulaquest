import { signal } from '@angular/core';

import { draftFilesSignature } from './authoring-draft.store';
import { ExistingComponentRef } from './component-add.models';
import { WorkspaceFileDto } from './practical-challenges.models';

/** Most additions that can be undone one after another; older ones are forgotten. */
const MAX_UNDO_DEPTH = 20;

/**
 * What the screen held right before a component was added to the draft, plus the signature of the
 * draft right after the merge so a later edit can be told apart from the addition itself.
 */
export interface ComponentAddUndoSnapshot {
  readonly files: readonly WorkspaceFileDto[];
  readonly openPaths: readonly string[];
  readonly selectedPath: string | null;
  /** Components added to the draft and not saved yet, before this addition. */
  readonly pending: readonly ExistingComponentRef[];
  /** Starter tests the draft was known to score with, before this addition. */
  readonly starters: readonly StarterTestRecord[];
  readonly componentName: string;
  /** {@link draftFilesSignature} of the draft right after the addition was merged. */
  readonly afterSignature: string;
}

/**
 * The starter test files a proposal added for a component that, so far, scores only with them, with
 * the content they were proposed with.
 */
export interface StarterTestRecord {
  readonly componentId: string;
  readonly files: readonly WorkspaceFileDto[];
}

/** Warning of a proposal whose component scores only with its starter test, which always passes. */
export const COMPONENT_STARTER_ONLY = 'COMPONENT_STARTER_ONLY';

/** Test sources the starter of a component is written in: Java, C#, JavaScript and TypeScript. */
const TEST_SOURCE = /\.(java|cs|[cm]?[jt]sx?)$/i;

/**
 * The starter test sources a proposal adds under `tests/components/<componentId>/`: a test source
 * whose file name says "starter". Build files next to them (a `.csproj`, a lock file) are not tests.
 * @param componentId id of the component the warning names
 * @param proposed files of the proposal
 * @returns the starter test files, in proposal order
 */
export function starterTestsOf(
  componentId: string,
  proposed: readonly WorkspaceFileDto[],
): WorkspaceFileDto[] {
  const folder = `tests/components/${componentId}/`;
  return proposed
    .filter(file => {
      if (!file.path.startsWith(folder)) return false;
      const name = file.path.slice(file.path.lastIndexOf('/') + 1);
      return /starter/i.test(name) && TEST_SOURCE.test(name);
    })
    .map(file => ({ path: file.path, content: file.content }));
}

/**
 * Components that still score only with their starter: at least one of their starter files is in
 * the draft exactly as it was proposed. An edited or deleted starter means the author took over.
 * @param records starter tests remembered for unsaved additions
 * @param files the current draft
 * @returns the ids of those components, without repeats
 */
export function starterOnlyComponents(
  records: readonly StarterTestRecord[],
  files: readonly WorkspaceFileDto[],
): string[] {
  const draft = new Map(files.map(file => [file.path, file.content]));
  const ids = records
    .filter(record => record.files.some(file => draft.get(file.path) === file.content))
    .map(record => record.componentId);
  return [...new Set(ids)];
}

/**
 * Whether the draft differs from the one the addition produced, so undoing would also discard
 * edits made afterwards.
 * @param snapshot the addition to undo
 * @param files the current draft
 * @returns true when the draft is not the merged one any more
 */
export const changedSince = (
  snapshot: ComponentAddUndoSnapshot,
  files: readonly WorkspaceFileDto[],
): boolean => draftFilesSignature(files) !== snapshot.afterSignature;

/** Additions of components to the draft that were not saved yet, newest last. In memory only. */
export class ComponentAddUndoStack {
  private readonly items = signal<readonly ComponentAddUndoSnapshot[]>([]);

  /** Number of additions that can be undone. */
  readonly size = (): number => this.items().length;

  /** The addition the next undo reverts, or null when there is none. */
  readonly latest = (): ComponentAddUndoSnapshot | null => this.items().at(-1) ?? null;

  /** Remembers an addition that was just merged. */
  push(snapshot: ComponentAddUndoSnapshot): void {
    this.items.update(list => [...list, snapshot].slice(-MAX_UNDO_DEPTH));
  }

  /** Removes and returns the latest addition, or null when there is none. */
  pop(): ComponentAddUndoSnapshot | null {
    const last = this.latest();
    if (last) this.items.update(list => list.slice(0, -1));
    return last;
  }

  /** Forgets every addition: the draft was saved, discarded or replaced. */
  clear(): void {
    this.items.set([]);
  }
}
