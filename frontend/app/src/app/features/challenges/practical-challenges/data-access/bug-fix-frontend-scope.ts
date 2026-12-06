import { COMPOSITION_EVALUATION_PATH, COMPOSITION_PATH } from './component-add.wire';

/** Which project of a bug-fixing challenge with a frontend is tested, so the author knows where a bug can go. */
export type BugFixFrontendScope = 'javaOnly' | 'eitherProject';

/** A component of the composition, as far as the graded layout of a bug-fixing draft needs to read it. */
export interface DraftComponent {
  readonly id: string;
  readonly function?: unknown;
  readonly root?: unknown;
  readonly stack_id?: unknown;
}

type DraftFiles = readonly { readonly path: string; readonly content: string }[];

/**
 * Tells where the bug of a bug-fixing challenge with a frontend can be planted. The frontend is tested only when the
 * draft grades it: its composition gives it a stack of its own (a JavaScript or TypeScript frontend graded with
 * Vitest, which the backend sets up when the deployment grades the frontend) and its evaluation selects it. Otherwise
 * only the Java project runs its tests, and a bug in the frontend would never be detected. Angular has no runner, so
 * it is always Java only.
 *
 * @param frontendKind the frontend of the challenge, lower case; null or `none` when it has none
 * @param files the files of the draft, the composition and the evaluation among them when it has them
 * @returns the scope, or null for a challenge without a frontend
 */
export function bugFixFrontendScope(
  frontendKind: string | null | undefined,
  files: DraftFiles,
): BugFixFrontendScope | null {
  const kind = frontendKind?.trim().toLowerCase();
  if (!kind || kind === 'none') return null;
  return gradedFrontend(files) ? 'eitherProject' : 'javaOnly';
}

/**
 * The frontend a draft grades: a component of the composition with a stack of its own that the evaluation selects. A
 * stack alone is not enough, because a component the evaluation leaves out is a support component that no run tests.
 *
 * @param files the files of the draft
 * @returns the component, or undefined when the draft grades no frontend
 */
export function gradedFrontend(files: DraftFiles): DraftComponent | undefined {
  return selectedComponents(files).find(
    component =>
      component.function === 'FRONTEND' &&
      typeof component.stack_id === 'string' &&
      component.stack_id.trim().length > 0,
  );
}

/**
 * The components of the composition that the evaluation of the draft selects, which are the ones a run grades. It
 * reads them as the backend does: a draft without a readable composition or without a readable evaluation selects
 * none.
 *
 * @param files the files of the draft
 * @returns the selected components, in composition order
 */
export function selectedComponents(files: DraftFiles): DraftComponent[] {
  const selected = arrayAt(files, COMPOSITION_EVALUATION_PATH, 'selected_components');
  return draftComponents(files).filter(component => selected.includes(component.id));
}

/**
 * Tells whether a valid evaluation leaves out the backend component, which is the project a plain Java sample fills
 * wherever its root is (the repository root of an old draft, `components/api` of a newer one). Its suites would then belong to no selected component, and the backend refuses that save
 * (`PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT`). A draft without a composition, or whose evaluation is missing, cannot
 * be read or selects nothing, excludes nothing: there the tests are read from the classic folder.
 *
 * @param files the files of the draft
 * @returns true when the evaluation selects components and the backend is not one of them
 */
export function evaluationExcludesBackend(files: DraftFiles): boolean {
  const selected = selectedComponents(files);
  return selected.length > 0 && !selected.some(component => component.function === 'BACKEND');
}

/**
 * The folder a component lives in, as a path prefix: empty for the repository root (`.`, empty or missing, which old
 * drafts use for the backend) and `folder/` otherwise, without leading `./` or duplicate slashes.
 *
 * @param component the component of the composition
 * @returns the prefix to put before a path relative to the component
 */
export function componentRootPrefix(component: DraftComponent | undefined): string {
  if (typeof component?.root !== 'string') return '';
  const root = component.root
    .trim()
    .split(/[\\/]+/)
    .filter(part => part !== '' && part !== '.')
    .join('/');
  return root === '' ? '' : `${root}/`;
}

/**
 * The components the composition of the draft declares, selected or not.
 *
 * @param files the files of the draft
 * @returns the components that have an id, in composition order; none without a readable composition
 */
export function draftComponents(files: DraftFiles): DraftComponent[] {
  return arrayAt(files, COMPOSITION_PATH, 'components').filter(
    (component): component is DraftComponent =>
      typeof (component as { id?: unknown } | null)?.id === 'string',
  );
}

/** The array a JSON file of the draft holds under a key; empty when the file is missing or cannot be read. */
function arrayAt(files: DraftFiles, path: string, key: string): unknown[] {
  const content = files.find(file => file.path === path)?.content;
  if (!content) return [];
  let parsed: unknown;
  try {
    parsed = JSON.parse(content);
  } catch {
    return [];
  }
  const value = (parsed as Record<string, unknown> | null)?.[key];
  return Array.isArray(value) ? (value as unknown[]) : [];
}
