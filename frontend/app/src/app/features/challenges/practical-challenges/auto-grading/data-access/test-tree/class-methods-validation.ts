import { METHODS_CARD_TYPE_ID, TestCard } from '../cards/test-card.model';

import {
  MAX_METHODS_PER_CARD,
  MethodListErrorCode,
  isValidBinaryClassName,
  parseMethodList,
} from './java-names';
import { SelectorKind, TestClass, TestTreeStatus } from './test-tree.models';

export type { SelectorKind } from './test-tree.models';
import { isValidVitestSelector, isValidVitestTestName } from './vitest-names';

/** Problem of the class of a card. */
export type ClassNameError = 'required' | 'invalid' | 'notInTree';

/** Problem of the methods of a card; `name` is the offending method, when there is one. */
export interface MethodsError {
  readonly code: 'required' | MethodListErrorCode;
  readonly name?: string;
}

/** Local errors of the class and methods of one card. */
export interface ClassMethodsErrors {
  readonly className: ClassNameError | null;
  readonly methods: readonly MethodsError[];
}

/** What the validation needs to know about the test tree. */
export interface TestTreeSnapshot {
  readonly status: TestTreeStatus;
  readonly classes: readonly TestClass[];
}

/**
 * Validates the class and methods of a card like the Sandbox does (HU-8.3-T6 and T7): a class is
 * required and must be a selector of the component's dialect; with a tree it must still be in it.
 * A methods card needs at least one valid, unrepeated method and at most 100; a whole-class card
 * ignores its methods.
 * @param card the class-related fields of the card
 * @param tree the current test tree state
 * @param selectorKind dialect of the card: its component's own test file, or the challenge language
 *   for a card that selects outside a composition
 * @returns the class error and the method errors
 */
export function validateClassMethods(
  card: Pick<TestCard, 'typeId' | 'className' | 'methods'>,
  tree: TestTreeSnapshot,
  selectorKind: SelectorKind = 'java',
): ClassMethodsErrors {
  return {
    className: classNameError(card.className, tree, selectorKind),
    methods: methodsErrors(card, selectorKind),
  };
}

/**
 * Number of local errors, for the collapsed card header.
 * @param errors class and method errors of a card
 * @returns how many errors there are
 */
export function countClassMethodsErrors(errors: ClassMethodsErrors): number {
  return (errors.className ? 1 : 0) + errors.methods.length;
}

/**
 * Selector kind of a language. Only the Vitest profiles name their tests by file; C# keeps the
 * Java rules until its selector dialect is decided.
 *
 * It is the dialect of a card that does not select inside a composition component; a component
 * card uses the dialect of its own test file instead ({@link TestClass.selectorKind}).
 * @param language the language of the challenge
 * @returns the kind of selector the cards validate
 */
export function selectorKindForLanguage(language: {
  readonly javaTestSelectors: boolean;
  readonly gradingProfile: string | null;
}): SelectorKind {
  return !language.javaTestSelectors && language.gradingProfile === 'node22-vitest'
    ? 'vitest'
    : 'java';
}

function classNameError(
  className: string,
  tree: TestTreeSnapshot,
  selectorKind: SelectorKind,
): ClassNameError | null {
  if (className === '') {
    return 'required';
  }
  if (tree.status === 'tree') {
    return tree.classes.some(testClass => testClass.name === className) ? null : 'notInTree';
  }
  const valid =
    selectorKind === 'vitest'
      ? isValidVitestSelector(className)
      : isValidBinaryClassName(className);
  return valid ? null : 'invalid';
}

function methodsErrors(
  card: Pick<TestCard, 'typeId' | 'methods'>,
  selectorKind: SelectorKind,
): MethodsError[] {
  if (card.typeId !== METHODS_CARD_TYPE_ID) {
    return [];
  }
  if (card.methods.length === 0) {
    return [{ code: 'required' }];
  }
  if (selectorKind === 'vitest') {
    return vitestMethodsErrors(card.methods);
  }
  return [...parseMethodList(card.methods.join(',')).errors];
}

/**
 * Errors of the titles of a Vitest card. A title is bare text, so it is validated one by one
 * instead of through the comma-separated list a person types.
 * @param methods titles of the card, in order
 * @returns the errors of the list
 */
function vitestMethodsErrors(methods: readonly string[]): MethodsError[] {
  const errors: MethodsError[] = [];
  const seen = new Set<string>();
  const reported = new Set<string>();
  for (const name of methods) {
    if (!isValidVitestTestName(name)) {
      errors.push({ code: 'invalidName', name });
    } else if (seen.has(name) && !reported.has(name)) {
      errors.push({ code: 'duplicate', name });
      reported.add(name);
    }
    seen.add(name);
  }
  if (methods.length > MAX_METHODS_PER_CARD) {
    errors.push({ code: 'tooMany' });
  }
  return errors;
}
