import { Provider, computed, inject, signal } from '@angular/core';

import { Observable, of } from 'rxjs';

import { isInlineType } from './inline-attempt.models';
import { LanguageCatalogService } from './language-catalog.service';
import { ChallengeType } from './practical-challenges.models';
import { StackBlockCode, TechnologyBlockCode } from './selection-compatibility';
import {
  ExecutionFunction,
  SelectionResolution,
  TechnologyOption,
  WebStackOption,
  isStandaloneLanguage,
  unavailableReasonOf,
} from './technology-selection.models';
import {
  SelectionState,
  StackCatalogState,
  TechnologySelectionStore,
} from './technology-selection.store';

/** A resolved answer for a selection, as the backend would give it; override what a spec drives. */
export function resolvedSelection(
  selection: readonly string[],
  overrides: Partial<SelectionResolution> = {},
): SelectionResolution {
  return {
    catalogVersion: 1,
    selection,
    status: 'RESOLVED',
    language: 'JAVA',
    frontendKind: 'NONE',
    compositionVersion: 1,
    executionFunction: null,
    persistenceKind: null,
    components: [],
    questions: [],
    unsupportedReason: null,
    message: null,
    ...overrides,
  };
}

/**
 * Stand-in for `TechnologySelectionStore` in specs that are not about the resolver: it starts with
 * Java ticked and resolved, and a spec drives `selection`, `result` and `state` directly.
 */
export class FakeTechnologySelectionStore {
  private readonly catalog = inject(LanguageCatalogService);

  readonly options = this.catalog.options;
  /** What the chosen modality offers: the fake offers every entry, like a store with no modality chosen. */
  readonly offeredOptions = computed<readonly TechnologyOption[]>(() => this.options());
  readonly selection = signal<readonly string[]>(['java']);
  readonly result = signal<SelectionResolution | undefined>(resolvedSelection(['java']));
  readonly state = signal<SelectionState>('answered');
  readonly challengeType = signal<string | undefined>(undefined);
  readonly singleTechnology = computed(() => isInlineType(this.challengeType()));
  readonly dropped = signal<readonly string[]>([]);
  readonly h2RemovedWithJava = signal(false);
  readonly typeMoved = signal<{ readonly from: string; readonly to: string } | null>(null);
  readonly droppedNames = computed(() =>
    this.dropped()
      .map(id => this.options().find(option => option.id === id)?.name ?? id)
      .join(', '),
  );
  readonly notStandaloneIds = computed(() =>
    this.options()
      .filter(option => this.notStandaloneForType(option))
      .map(option => option.id),
  );
  readonly chosenFunction = signal<ExecutionFunction | null>(null);
  /** The halves the pick already fills; a spec drives it to check the control is drawn disabled. */
  readonly functionBlocks = signal<readonly ExecutionFunction[]>([]);
  readonly stackOptions = signal<readonly WebStackOption[]>([]);
  /** The stacks a screen draws: the fake offers every stack it was given. */
  readonly offeredStacks = computed<readonly WebStackOption[]>(() => this.stackOptions());
  /** Same rule as the real store: stacks, or the VPCR "no specific stack" card alone. */
  readonly stackSelectorVisible = computed(
    () =>
      this.offeredStacks().length > 0 ||
      this.challengeType() === String(ChallengeType.VirtualPeerCodeReview),
  );
  readonly chosenStackId = signal<string | null>(null);
  readonly stackBlocks = signal<Readonly<Record<string, StackBlockCode | null>>>({});
  readonly technologyBlocks = signal<Readonly<Record<string, TechnologyBlockCode | null>>>({});
  readonly stacksState = signal<StackCatalogState>('idle');
  /** How many times a screen asked for the stack catalog. */
  stackReads = 0;
  /** How many times a screen asked for the stack catalog again after a failure. */
  stackRetries = 0;
  readonly questions = computed(() => this.result()?.questions ?? []);
  readonly asksFunction = computed(() =>
    this.questions().some(question => question.id === 'execution_function'),
  );
  readonly resolved = computed(
    () => this.state() === 'answered' && this.result()?.status === 'RESOLVED',
  );
  /** Every pick and answer the screen sent, so a spec can tell what the user did. */
  readonly toggles: { id: string; checked: boolean }[] = [];
  readonly answers: ExecutionFunction[] = [];
  retries = 0;
  /** What a final check before creation answers; a spec sets it to refuse. */
  revalidation: Observable<boolean> = of(true);
  /** How many times a screen asked for the final check. */
  revalidations = 0;

  revalidate(): Observable<boolean> {
    this.revalidations += 1;
    return this.revalidation;
  }

  disabledReason(option: TechnologyOption): string | null {
    return unavailableReasonOf(option);
  }

  notStandaloneForType(option: TechnologyOption): boolean {
    return this.singleTechnology() && !isStandaloneLanguage(option);
  }

  toggle(id: string, checked: boolean): void {
    this.toggles.push({ id, checked });
    this.selection.update(ids => (checked ? [...ids, id] : ids.filter(item => item !== id)));
  }

  answerWithTechnology(id: string): void {
    this.toggle(id, true);
  }

  chooseFunction(value: ExecutionFunction): void {
    this.answers.push(value);
    this.chosenFunction.set(value);
  }

  replace(ids: readonly string[]): void {
    this.selection.set(ids);
  }

  retry(): void {
    this.retries += 1;
  }

  openStacks(): void {
    this.stackReads += 1;
  }

  retryStacks(): void {
    this.stackRetries += 1;
  }

  chooseStack(id: string | null): void {
    this.chosenStackId.set(id);
  }

  /** Makes the backend "answer" with a resolution for the current pick. */
  resolveAs(answer: SelectionResolution): void {
    this.selection.set(answer.selection);
    this.result.set(answer);
    this.state.set('answered');
  }
}

/** Replaces the page-level store of a screen under test with `FakeTechnologySelectionStore`. */
export function provideFakeTechnologySelection(): Provider {
  return { provide: TechnologySelectionStore, useClass: FakeTechnologySelectionStore };
}
