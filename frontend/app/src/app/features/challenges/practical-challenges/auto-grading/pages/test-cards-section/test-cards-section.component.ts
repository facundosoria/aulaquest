import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  GenericMenuItem,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TOAST_DURATION_MS } from '../../../../../../core/services/toast.service';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { WorkspaceFileDto } from '../../../data-access/practical-challenges.models';
import { AutoGradingStore } from '../../data-access/auto-grading.store';
import { TestCardPatch } from '../../data-access/cards/cards.store-slice';
import {
  AvailableClassInfo,
  calculateEvenClassPoints,
  findAvailableClassesWithFreeMethods,
  nameFromClass,
} from '../../data-access/cards/class-distribution';
import { countCardErrors } from '../../data-access/cards/card-validation';
import { filterCards } from '../../data-access/cards/filter-cards';
import {
  TestCard,
  TestCardDraft,
  TestCardScoring,
  TestCardVisibility,
} from '../../data-access/cards/test-card.model';
import { ImportRow } from '../../data-access/import/parse-import';
import {
  SelectorKind,
  selectorKindForLanguage,
} from '../../data-access/test-tree/class-methods-validation';
import { testTreeFromFiles } from '../../data-access/test-tree/test-tree-from-files';
import { TestTreeStatus } from '../../data-access/test-tree/test-tree.models';
import { MAX_TESTS } from '../../data-access/totals/grading-totals';
import {
  UndoEntry,
  captureSnapshot,
  popUndo,
  pushUndo,
  undoSignature,
} from '../../data-access/undo/undo-manager';
import { errorsForTarget } from '../../data-access/validation/field-error-map';
import {
  CardServerErrorField,
  ServerFieldError,
} from '../../data-access/validation/grading-validation.models';
import { AUTO_GRADING_HELP_TOPICS } from '../../help-topics';
import { BulkApplyDialogComponent } from '../../ui/bulk-apply-dialog/bulk-apply-dialog.component';
import { ByClassDialogComponent } from '../../ui/by-class-dialog/by-class-dialog.component';
import { ImportModalComponent } from '../../ui/import-modal/import-modal.component';
import { TestCardComponent } from '../../ui/test-card/test-card.component';
import { TestListFilterComponent } from '../../ui/test-list-filter/test-list-filter.component';
import { TestTotalsComponent } from '../../ui/test-totals/test-totals.component';
import { ValidationErrorsComponent } from '../../ui/validation-errors/validation-errors.component';

let nextSectionId = 0;

/** The undo notice closes by itself like the platform toasts, after the same time. */
export const UNDO_NOTICE_DURATION_MS = TOAST_DURATION_MS;

/** What can hold the countdown of the undo notice. */
type UndoCountdownHolder = 'pointer' | 'focus';

/** Card field whose Sandbox errors an edit of each patch key clears. */
const PATCH_FIELDS: Partial<Record<keyof TestCardPatch, CardServerErrorField>> = {
  name: 'name',
  id: 'id',
  points: 'points',
  scoring: 'scoring',
  className: 'classes',
  methods: 'methods',
};

/** Card type the by-class and import flows create: a test of chosen methods of one class. */
const METHODS_CARD_TYPE = 'methods';

/** Card type ids the front names itself through i18n (`autoGrading.cardTypes.<id>`). */
const KNOWN_CARD_TYPE_IDS: ReadonlySet<string> = new Set(['class', 'methods']);

/**
 * Container of the "Pruebas" section of the auto-grading page (HU-8.3-T5 to T7). It reads the
 * cards from `AutoGradingStore`, derives the test tree from the template files and turns the card
 * events into store calls. On top of the cards it offers the list tools of the screen: search and
 * "only with errors" filters, "apply to all", one test per class, import from a file, and an undo
 * for the actions that are hard to repeat (removing, applying to many, importing, creating many).
 * When the suites of `grading.yml` cannot be cards (HU-8.3-T13) it shows a warning and offers no
 * editing.
 */
@Component({
  selector: 'app-test-cards-section',
  standalone: true,
  imports: [
    BulkApplyDialogComponent,
    ByClassDialogComponent,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDropdown,
    GenericEmptyState,
    GenericIcon,
    GenericText,
    GenericTitle,
    HelpHintComponent,
    ImportModalComponent,
    TestCardComponent,
    TestListFilterComponent,
    TestTotalsComponent,
    TPipe,
    ValidationErrorsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './test-cards-section.component.html',
  styleUrl: './test-cards-section.component.css',
})
export class TestCardsSectionComponent {
  readonly store = inject(AutoGradingStore);
  protected readonly help = AUTO_GRADING_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);

  /** Id of the section title, unique per instance; focused after a card is removed. */
  readonly titleId = `test-cards-section-${nextSectionId++}-title`;

  /** Working copy of the template files; its private tests provide the classes and methods. */
  readonly testFiles = input<readonly WorkspaceFileDto[]>([]);
  /** Language of the challenge, which decides how a card names its class and methods. */
  readonly language = input<{
    readonly javaTestSelectors: boolean;
    readonly gradingProfile: string | null;
  } | null>(null);

  /**
   * Dialect of a card that selects outside a composition: the rule of the challenge language.
   * A card that selects inside a component uses the dialect of that component's own test file.
   */
  readonly selectorKind = computed<SelectorKind>(() => {
    const language = this.language();
    return language === null ? 'java' : selectorKindForLanguage(language);
  });

  readonly treeClasses = computed(() => testTreeFromFiles(this.testFiles()));

  /** Dialect of each component test class, by class selector. */
  private readonly selectorKindByClass = computed<ReadonlyMap<string, SelectorKind>>(() => {
    const kinds = new Map<string, SelectorKind>();
    for (const testClass of this.treeClasses()) {
      if (testClass.selectorKind !== undefined) {
        kinds.set(testClass.name, testClass.selectorKind);
      }
    }
    return kinds;
  });

  /**
   * Dialect the card validates with: the one of the component its class belongs to, so a mixed
   * composition never parses a Vitest title as a Java name (nor the other way round).
   * @param card card of the list
   * @returns its selector dialect
   */
  selectorKindFor(card: TestCard): SelectorKind {
    return this.selectorKindByClass().get(card.className) ?? this.selectorKind();
  }

  readonly treeStatus = computed<TestTreeStatus>(() =>
    this.treeClasses().length > 0 ? 'tree' : 'manual',
  );

  /** Methods of each test class of the repo, by class name. */
  readonly classMethods = computed<Readonly<Record<string, readonly string[]>>>(() =>
    Object.fromEntries(this.treeClasses().map(item => [item.name, item.methods])),
  );

  readonly cardTypes = computed(() => this.store.selectedProfile()?.cardTypes ?? []);

  /**
   * Name of each card type: the front names the known ids in the active language, with class or
   * file wording like the rest of the section; an unknown id keeps the label of the backend.
   */
  readonly typeLabels = computed(() => {
    this.i18n.lang();
    // The language decides it, not the test tree: a Java class typed by hand is still a class.
    const wording = this.selectorKind() === 'vitest' ? 'files' : 'classes';
    return new Map(
      this.cardTypes().map(cardType => [
        cardType.id,
        KNOWN_CARD_TYPE_IDS.has(cardType.id)
          ? this.i18n.t(`autoGrading.cardTypes.${cardType.id}.${wording}`)
          : cardType.label,
      ]),
    );
  });

  readonly addItems = computed<GenericMenuItem[]>(() =>
    this.cardTypes().map(cardType => ({
      id: cardType.id,
      label: this.typeLabels().get(cardType.id) ?? cardType.label,
    })),
  );

  /** Why a card cannot be added, or an empty string when it can. */
  readonly addDisabledReason = computed(() => {
    this.i18n.lang();
    if (this.store.cards().length >= MAX_TESTS) {
      return this.i18n.t('autoGrading.cards.addMaxReached');
    }
    return this.cardTypes().length === 0 ? this.i18n.t('autoGrading.cards.addNeedsProfile') : '';
  });

  // --- Filters ---------------------------------------------------------------------------------

  readonly query = signal('');
  readonly onlyErrors = signal(false);

  readonly isFiltering = computed(() => this.query().trim() !== '' || this.onlyErrors());

  /** Cards the filters let through, in list order. */
  readonly visibleCards = computed<readonly TestCard[]>(() =>
    filterCards(this.store.cards(), this.query(), this.onlyErrors(), card =>
      this.cardHasErrors(card),
    ),
  );

  // --- Errors ----------------------------------------------------------------------------------

  private readonly serverErrors = computed(() => this.store.validation().errors);

  /** Sandbox errors of each card, by card uid. */
  readonly cardServerErrors = computed(() => {
    const byCard = new Map<string, ServerFieldError[]>();
    for (const error of this.serverErrors()) {
      if (error.target.kind === 'card') {
        const errors = byCard.get(error.target.cardUid) ?? [];
        errors.push(error);
        byCard.set(error.target.cardUid, errors);
      }
    }
    return byCard;
  });

  readonly totalsServerErrors = computed(() =>
    errorsForTarget(this.serverErrors(), { kind: 'totals' }),
  );

  /**
   * Errors without their own control. While the suites cannot be cards the counters are hidden, so
   * their `suites` errors join this list and none is lost.
   */
  readonly generalServerErrors = computed(() => [
    ...errorsForTarget(this.serverErrors(), { kind: 'general' }),
    ...(this.store.suitesUnsupported() ? this.totalsServerErrors() : []),
  ]);

  readonly overlapCount = computed(
    () => this.serverErrors().filter(error => error.rule === 'OVERLAP').length,
  );

  /** How many tests the Sandbox flagged with at least one error. */
  readonly errorCardCount = computed(() => this.cardServerErrors().size);

  /** How many tests fail the local validation of the form. */
  readonly localErrorCount = computed(
    () =>
      Object.values(this.store.cardErrors()).filter(errors => countCardErrors(errors) > 0).length,
  );

  /** Errors the Sandbox counted but did not send (it sends at most 50). */
  readonly hiddenErrorCount = computed(() =>
    Math.max(0, this.store.validation().errorCount - this.serverErrors().length),
  );

  readonly hiddenErrorsText = computed(() => {
    this.i18n.lang();
    const count = this.hiddenErrorCount();
    return count === 1
      ? this.i18n.t('autoGrading.validation.moreErrorsOne')
      : this.i18n.t('autoGrading.validation.moreErrors', { n: count });
  });

  // --- Methods a test cannot take: another test already has them ---------------------------------

  /** For each card, the methods of its class that another test uses, with that test's name. */
  readonly usedMethodsByOther = computed(() => {
    const cards = this.store.cards();
    const result = new Map<string, ReadonlyMap<string, string>>();
    for (const card of cards) {
      const used = new Map<string, string>();
      for (const other of cards) {
        if (other.uid !== card.uid && other.className === card.className) {
          other.methods.forEach(method => used.set(method, other.name));
        }
      }
      result.set(card.uid, used);
    }
    return result;
  });

  // --- Dialogs ---------------------------------------------------------------------------------

  readonly bulkOpen = signal(false);
  readonly bulkKind = signal<'mode' | 'vis'>('mode');
  readonly byClassOpen = signal(false);
  readonly importOpen = signal(false);

  /** Classes with at least one method no test uses yet. */
  readonly availableClasses = computed<AvailableClassInfo[]>(() =>
    findAvailableClassesWithFreeMethods(this.classMethods(), this.store.cards()),
  );

  private noun(name: string): string {
    this.i18n.lang();
    return this.i18n.t(`autoGrading.listTools.nouns.${name}`);
  }

  /**
   * What the profile calls a test class and what it holds: classes and methods for a tree of Java
   * style selectors, files and tests otherwise. Vitest selects files and tests even with a tree.
   */
  private readonly namesClasses = computed(
    () => this.treeStatus() === 'tree' && this.selectorKind() === 'java',
  );
  readonly classNoun = computed(() => this.noun(this.namesClasses() ? 'classOne' : 'fileOne'));
  readonly classNounPlural = computed(() =>
    this.noun(this.namesClasses() ? 'classMany' : 'fileMany'),
  );
  readonly methodNoun = computed(() => this.noun(this.namesClasses() ? 'methodOne' : 'testOne'));
  readonly methodNounPlural = computed(() =>
    this.noun(this.namesClasses() ? 'methodMany' : 'testMany'),
  );

  /** Name of the class selector of a test, as the cards say it ("Clase de test"). */
  readonly classLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.cardUi.classLabel');
  });

  /** Used when a card has no other test on its class: nothing is taken. */
  protected readonly noUsedMethods: ReadonlyMap<string, string> = new Map();

  /** "Más formas de agregar": one test per class and import, each with its reason when blocked. */
  readonly moreItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const full = this.store.cards().length >= MAX_TESTS;
    const noTree = this.treeStatus() !== 'tree';
    const prefix = 'autoGrading.listTools.addMenu.';
    return [
      {
        id: 'by-class',
        label: this.i18n.t(prefix + (full ? 'byClassMax' : 'byClass'), {
          what: this.classNoun(),
        }),
        disabled: full || this.treeStatus() !== 'tree',
      },
      {
        id: 'import',
        label: this.i18n.t(prefix + (full ? 'importMax' : noTree ? 'importNoTree' : 'import')),
        disabled: full || noTree,
      },
    ];
  });

  // --- Undo ------------------------------------------------------------------------------------

  private readonly undoStack = signal<readonly UndoEntry[]>([]);

  /** The cards as the last undoable action left them; anything else that changes them is an edit. */
  private undoBaseline: string | null = null;

  /**
   * An undo step restores a whole snapshot, so it must not be offered once something else changed
   * the cards (an edit, a new YAML, another challenge): it would silently drop that change.
   */
  private readonly dropStaleUndo = effect(() => {
    const signature = undoSignature(
      this.store.cards(),
      this.store.retiredIds(),
      this.store.revision(),
    );
    untracked(() => {
      if (this.undoStack().length > 0 && signature !== this.undoBaseline) {
        this.undoStack.set([]);
      }
    });
  });

  /** The action that Deshacer would undo now, or null when there is none. */
  readonly pendingUndo = computed<UndoEntry | null>(() => this.undoStack().at(-1) ?? null);

  /** Pending close of the undo notice, or null while it waits or there is nothing to undo. */
  private undoTimer: ReturnType<typeof setTimeout> | null = null;
  /** When the running countdown started, to know what is left when it waits. */
  private undoTimerStartedAt = 0;
  /** Time the countdown has left when it starts or resumes. */
  private undoRemainingMs = UNDO_NOTICE_DURATION_MS;
  /** What is on the notice now, the pointer and/or the focus (WCAG 2.2.1: the countdown waits). */
  private readonly undoCountdownHolders = new Set<UndoCountdownHolder>();

  /**
   * Like the platform toasts, the notice closes by itself: every new action to undo starts the
   * countdown again, and closing it leaves nothing to undo.
   */
  private readonly undoCountdown = effect(() => {
    const entry = this.pendingUndo();
    untracked(() => {
      this.clearUndoTimer();
      this.undoRemainingMs = UNDO_NOTICE_DURATION_MS;
      if (entry !== null && this.undoCountdownHolders.size === 0) {
        this.startUndoTimer();
      }
    });
  });

  private readonly stopUndoCountdownOnDestroy = inject(DestroyRef).onDestroy(() =>
    this.clearUndoTimer(),
  );

  readonly undoText = computed(() => {
    this.i18n.lang();
    const entry = this.pendingUndo();
    if (entry === null) {
      return '';
    }
    const waiting = this.undoStack().length - 1;
    return waiting > 0
      ? `${entry.message}${this.i18n.t('autoGrading.listTools.undo.pendingCount', { count: waiting })}`
      : entry.message;
  });

  // --- Filter actions --------------------------------------------------------------------------

  onSearchChange(value: string): void {
    this.query.set(value);
  }

  onOnlyErrorsChange(value: boolean): void {
    this.onlyErrors.set(value);
  }

  clearFilters(): void {
    this.query.set('');
    this.onlyErrors.set(false);
  }

  // --- Card actions ----------------------------------------------------------------------------

  /**
   * Applies a card edit and drops the Sandbox errors of the fields it changed; an edit of the class
   * or methods also drops the errors of the whole selection.
   * @param uid edited card
   * @param patch changed fields
   */
  onPatch(uid: string, patch: TestCardPatch): void {
    this.store.updateCard(uid, patch);
    const fields = new Set<CardServerErrorField>();
    for (const key of Object.keys(patch)) {
      const field = PATCH_FIELDS[key as keyof TestCardPatch];
      if (field !== undefined) {
        fields.add(field);
      }
      if (key === 'className' || key === 'methods') {
        fields.add('select');
      }
    }
    for (const field of fields) {
      this.store.clearServerErrors({ kind: 'card', cardUid: uid, field });
    }
  }

  /**
   * Stores what the student sees of a card's suite and drops the Sandbox errors of that control.
   * @param uid edited card
   * @param visibility chosen visibility
   */
  onVisibilityChange(uid: string, visibility: TestCardVisibility): void {
    this.store.setVisibility(uid, visibility);
    this.store.clearServerErrors({ kind: 'card', cardUid: uid, field: 'visibility' });
  }

  /**
   * Opens or closes a card. The other cards keep their state, so several tests can be open at once.
   * @param uid card whose header was pressed
   */
  onToggleCollapsed(uid: string): void {
    if (this.store.cards().some(item => item.uid === uid)) {
      this.store.toggleCollapsed(uid);
    }
  }

  /** Appends a card of the only card type of the profile. */
  onAddSingle(): void {
    const types = this.cardTypes();
    if (types.length === 1) {
      this.addCardOfType(types[0].id);
    }
  }

  /**
   * Appends a card of the picked type, named after the new card count.
   * @param item picked card type
   */
  onAdd(item: GenericMenuItem): void {
    this.addCardOfType(item.id);
  }

  private addCardOfType(typeId: string): void {
    const name = this.i18n.t('autoGrading.cards.defaultName', {
      n: this.store.cards().length + 1,
    });
    this.store.addCard(typeId, name);
    this.clearFilters();
    const added = this.store.cards().at(-1);
    if (added !== undefined) {
      this.collapseAllExcept(added.uid);
    }
  }

  /**
   * Inserts a copy of the card right after it.
   * @param uid card to copy
   */
  onDuplicate(uid: string): void {
    this.store.duplicateCard(uid, this.i18n.t('autoGrading.cards.copySuffix'));
  }

  /** Card the teacher is about to remove, waiting for the yes; null when none. */
  readonly removalUid = signal<string | null>(null);

  /** Name of that card, for the question. */
  protected readonly removalName = computed(() => {
    const card = this.store.cards().find(item => item.uid === this.removalUid());
    return card ? card.name.trim() || this.i18n.t('autoGrading.cards.unnamed') : '';
  });

  /**
   * Asks before removing a test: the undo notice goes away with any later edit, so the question
   * comes first.
   * @param uid card the teacher wants to remove
   */
  askRemove(uid: string): void {
    if (!this.store.cards().some(item => item.uid === uid)) {
      return;
    }
    this.removalUid.set(uid);
  }

  confirmRemove(): void {
    const uid = this.removalUid();
    this.removalUid.set(null);
    if (uid !== null) {
      this.onRemove(uid);
    }
  }

  cancelRemove(): void {
    this.removalUid.set(null);
  }

  /**
   * Removes the card, offers to undo it and moves the focus to the section heading so it is not lost.
   * @param uid card to remove
   */
  onRemove(uid: string): void {
    const card = this.store.cards().find(item => item.uid === uid);
    if (card === undefined) {
      return;
    }
    const message = this.i18n.t('autoGrading.listTools.undo.deleted', {
      name: card.name.trim() || this.i18n.t('autoGrading.cards.unnamed'),
    });
    this.rememberForUndo(message);
    this.store.removeCard(uid);
    this.markUndoBaseline();
    this.focusAfterRender(() => this.document.getElementById(this.titleId));
  }

  /**
   * Overwrites the weight of every card with the even split.
   * @param points weight of each card in order
   */
  onSplit(points: readonly number[]): void {
    this.rememberForUndo(this.i18n.t('autoGrading.listTools.undo.split'));
    this.store.setPoints(points);
    this.markUndoBaseline();
  }

  // --- List tools ------------------------------------------------------------------------------

  /**
   * Opens the dialog that applies a scoring mode or a visibility to the tests the filters show.
   * @param kind what to change
   */
  onBulkAction(kind: 'mode' | 'vis'): void {
    this.bulkKind.set(kind);
    this.bulkOpen.set(true);
  }

  /**
   * Applies the chosen scoring mode or visibility to every test the filters show, as one step.
   * @param change what was chosen in the dialog
   */
  onBulkApplied(change: { kind: 'mode' | 'vis'; value: string }): void {
    const targets = this.visibleCards();
    if (targets.length === 0) {
      return;
    }
    this.rememberForUndo(
      this.i18n.t(
        change.kind === 'mode'
          ? 'autoGrading.listTools.undo.bulkMode'
          : 'autoGrading.listTools.undo.bulkVis',
        { count: targets.length },
      ),
    );
    const patch: TestCardPatch =
      change.kind === 'mode'
        ? { scoring: change.value as TestCardScoring }
        : { visibility: change.value as TestCardVisibility };
    this.store.batchUpdateCards(targets.map(card => ({ uid: card.uid, patch })));
    this.markUndoBaseline();
    this.bulkOpen.set(false);
  }

  /**
   * Picks what an item of the "more ways to add" menu opens.
   * @param item menu item
   */
  onMoreSelected(item: GenericMenuItem): void {
    if (item.id === 'by-class') {
      this.byClassOpen.set(true);
    } else if (item.id === 'import') {
      this.importOpen.set(true);
    }
  }

  /**
   * Creates one test per class with all its free methods and shares the points that are missing
   * up to 100, as one step that can be undone.
   * @param classNames classes marked in the dialog
   */
  onByClassCreated(classNames: readonly string[]): void {
    const infos = this.availableClasses().filter(item => classNames.includes(item.className));
    if (infos.length === 0) {
      return;
    }
    this.rememberForUndo(
      this.i18n.t('autoGrading.listTools.undo.created', { count: infos.length }),
    );
    const total = this.store.cards().reduce((sum, card) => sum + (card.points ?? 0), 0);
    const points = calculateEvenClassPoints(total, infos.length);
    const drafts: TestCardDraft[] = infos.map((info, index) => ({
      typeId: METHODS_CARD_TYPE,
      name: nameFromClass(info.className, this.i18n.t('autoGrading.cards.fallbackName')),
      id: '',
      idEdited: false,
      points: points[index],
      scoring: 'proportional',
      visibility: 'tests',
      className: info.className,
      methods: [...info.freeMethods],
      collapsed: true,
    }));
    this.store.batchAddCards(drafts);
    this.markUndoBaseline();
    this.clearFilters();
  }

  /**
   * Turns the valid rows of an imported file into tests: rows that point to an existing test
   * update it, the others are added. All as one step that can be undone.
   * @param rows valid rows of the preview
   */
  onImported(rows: readonly ImportRow[]): void {
    const updates = rows.filter(row => row.existingCardUid !== null);
    const additions = rows.filter(row => row.existingCardUid === null);
    this.rememberForUndo(
      this.i18n.t('autoGrading.listTools.undo.imported', {
        added: additions.length,
        updated: updates.length,
      }),
    );
    this.store.batchUpdateCards(
      updates.map(row => ({
        uid: row.existingCardUid!,
        patch: {
          typeId: METHODS_CARD_TYPE,
          name: row.name,
          className: row.className,
          methods: [...row.methods],
          points: row.points,
          scoring: row.scoring,
          visibility: row.visibility,
        },
      })),
    );
    this.store.batchAddCards(
      additions.map(row => ({
        typeId: METHODS_CARD_TYPE,
        name: row.name,
        id: '',
        idEdited: false,
        points: row.points,
        scoring: row.scoring,
        visibility: row.visibility,
        className: row.className,
        methods: [...row.methods],
        collapsed: true,
        ...(row.ref !== '' ? { ref: row.ref } : {}),
      })),
    );
    this.markUndoBaseline();
    this.clearFilters();
  }

  // --- Undo actions ----------------------------------------------------------------------------

  /** Brings back the state before the last action that offered to be undone. */
  undo(): void {
    const { entry, remaining } = popUndo(this.undoStack());
    if (entry === null) {
      return;
    }
    this.store.restoreSnapshot(entry.snapshot.cards, entry.snapshot.retiredIds);
    this.markUndoBaseline();
    this.undoStack.set(remaining);
  }

  /** Closes the notice: what it could undo is no longer offered. */
  dismissUndo(): void {
    this.undoStack.set([]);
  }

  /**
   * Holds the countdown while the pointer or the focus is on the notice.
   * @param holder what came onto the notice
   */
  holdUndoCountdown(holder: UndoCountdownHolder): void {
    this.undoCountdownHolders.add(holder);
    if (this.undoTimer !== null) {
      this.undoRemainingMs = Math.max(
        0,
        this.undoRemainingMs - (Date.now() - this.undoTimerStartedAt),
      );
      this.clearUndoTimer();
    }
  }

  /**
   * Restarts the countdown with the time it had left once the pointer and the focus have left.
   * @param holder what left the notice
   */
  releaseUndoCountdown(holder: UndoCountdownHolder): void {
    if (!this.undoCountdownHolders.delete(holder) || this.undoCountdownHolders.size > 0) {
      return;
    }
    if (this.pendingUndo() !== null) {
      this.startUndoTimer();
    }
  }

  private startUndoTimer(): void {
    this.undoTimerStartedAt = Date.now();
    this.undoTimer = setTimeout(() => {
      this.undoTimer = null;
      this.dismissUndo();
    }, this.undoRemainingMs);
  }

  private clearUndoTimer(): void {
    if (this.undoTimer !== null) {
      clearTimeout(this.undoTimer);
      this.undoTimer = null;
    }
  }

  private markUndoBaseline(): void {
    this.undoBaseline = undoSignature(
      this.store.cards(),
      this.store.retiredIds(),
      this.store.revision(),
    );
  }

  private rememberForUndo(message: string): void {
    this.undoStack.set(
      pushUndo(
        this.undoStack(),
        message,
        captureSnapshot(this.store.cards(), this.store.retiredIds()),
      ),
    );
  }

  // --- Helpers ---------------------------------------------------------------------------------

  private cardHasErrors(card: TestCard): boolean {
    const local = this.store.cardErrors()[card.uid];
    const hasLocal = local !== undefined && Object.keys(local).length > 0;
    return hasLocal || (this.cardServerErrors().get(card.uid)?.length ?? 0) > 0;
  }

  private collapseAllExcept(uid: string): void {
    for (const card of this.store.cards()) {
      if (card.uid !== uid && !card.collapsed) {
        this.store.toggleCollapsed(card.uid);
      }
    }
  }

  private focusAfterRender(target: () => HTMLElement | null): void {
    afterNextRender(() => target()?.focus(), { injector: this.injector });
  }
}
