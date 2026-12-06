import { computed, Injectable, signal } from '@angular/core';

import {
  adjustToTotal,
  criteriaBlock,
  criteriaChanges,
  criteriaOrderSignature,
  criteriaSignature,
  Criterion,
  rubricNameProblem,
  WEIGHT_TOTAL,
  weightTotal,
} from './authoring-criteria';
import { draftSignature } from './base-draft';
import {
  blankDraft,
  BundleDraft,
  CaseDraft,
  draftFromBundle,
  DimensionDraft,
  DraftProblem,
  draftProblems,
  I18nText,
  LevelDraft,
} from './bundle-draft';
import { AUTHORING_LIMITS, AuthoringOrigin, RubricBundle } from './rubric-authoring.models';
import { emptyHistory, recordChange, undoChange, UndoHistory } from './undo-history';

/** Who writes the first draft of the levels and the test cases. */
export type AuthoringMode = 'ai' | 'external' | 'manual';

/** The screens of the flow, in order. `request` is the prompt dialog or the copy-and-paste step. */
export type AuthoringStep = 'criteria' | 'request' | 'levels' | 'cases';

export const AUTHORING_STEPS: readonly AuthoringStep[] = ['criteria', 'request', 'levels', 'cases'];

/** A rubric the flow starts from: a template, a rubric of the course or the one being changed. */
export interface RubricStart {
  id: string;
  name: string;
  version: number;
  criteria: Criterion[];
  /** Dimension keys, in the order of the criteria (a pack's own keys). */
  keys?: string[];
  /** Levels of each criterion, in the order of the criteria. */
  levels?: DimensionDraft[];
}

interface CriteriaSnapshot {
  criteria: Criterion[];
  selected: number;
  /** What the change after this snapshot did, for the name of the undo button. */
  label: I18nText;
}

const blankCriterion = (weight: number): Criterion => ({ name: '', weight, description: '' });

const ORIGIN: Record<AuthoringMode, AuthoringOrigin> = {
  ai: 'AI_ASSISTED',
  external: 'EXTERNAL_AI',
  manual: 'MANUAL',
};

/**
 * State of one rubric being created, shared by every step of the flow so the teacher can go back
 * and forth without losing anything. Provided by the flow page: leaving the page drops it.
 */
@Injectable()
export class AuthoringFlowStore {
  readonly mode = signal<AuthoringMode>('ai');
  readonly step = signal<AuthoringStep>('criteria');
  /** The published rubric whose next version this is (P2); null for a new rubric. */
  readonly base = signal<RubricStart | null>(null);
  /** The template the criteria were loaded from, for a new rubric; '' when blank. */
  readonly templateId = signal('');
  private readonly templateCriteria = signal<Criterion[] | null>(null);
  /** The template may be used as it is: the platform template the admin proposes. */
  readonly templateReusable = signal(false);

  readonly rubricName = signal('');
  readonly nameLocked = signal(false);
  /** The teacher tried to confirm the name: show why it cannot be. */
  readonly nameTried = signal(false);
  readonly caseCount = signal<number>(AUTHORING_LIMITS.defaultCases);

  readonly criteria = signal<Criterion[]>([blankCriterion(WEIGHT_TOTAL)]);
  readonly selected = signal(0);
  private readonly history = signal<UndoHistory<CriteriaSnapshot>>(emptyHistory());

  /** Levels and cases under review, made for `draftFor`. */
  readonly draft = signal<BundleDraft | null>(null);
  private readonly draftFor = signal<string | null>(null);
  /**
   * Who made the levels and cases of the draft: the AI proposal, a pasted answer or the base they
   * were taken from (none). A prompt written later for a draft nobody generated does not change it.
   */
  private readonly draftOrigin = signal<AuthoringOrigin | null>(null);
  /**
   * The prompt the draft was made from, exactly as it was sent: it is saved with the rubric. Empty
   * when nothing was asked to an AI (by hand, or the levels and cases of the base as loaded).
   */
  readonly userPrompt = signal('');
  /**
   * The prompt saved with the base rubric: undefined while unknown (not read, failed, or the
   * platform, which cannot read it yet), null when the base has none.
   */
  readonly savedPrompt = signal<string | null | undefined>(undefined);
  /** One Idempotency-Key per reviewed draft, so a double click or a retry starts one run. */
  readonly confirmKey = signal(crypto.randomUUID());
  /** The teacher already accepted the list of changes of an existing rubric. */
  readonly changesAccepted = signal(false);
  /** Problems the server found when confirming (422), translated to places. */
  readonly serverProblems = signal<DraftProblem[]>([]);

  /**
   * What the next version starts from, to tell when nothing changed: the criteria and the levels
   * and cases of the base. `casesKnown` is false when the base has no Golden Set to compare.
   */
  private readonly baseSnapshot = signal<{
    criteria: string;
    draft: string;
    casesKnown: boolean;
  } | null>(null);

  readonly levelIndex = signal(0);
  readonly caseIndex = signal(0);

  /** Rubric names of the course (the one being changed excluded): a new name cannot repeat them. */
  readonly takenNames = signal<string[]>([]);
  /** Published rubrics of the course, to tell when the criteria repeat one of them. */
  readonly courseRubrics = signal<RubricStart[]>([]);

  /**
   * How the draft was made. Without a prompt nothing was asked to an AI (a next version that kept
   * the levels and cases of its base): it is saved as MANUAL, which the server takes without one.
   */
  readonly origin = computed<AuthoringOrigin>(() =>
    this.userPrompt() ? (this.draftOrigin() ?? 'MANUAL') : 'MANUAL',
  );
  readonly total = computed(() => weightTotal(this.criteria()));
  /**
   * What a draft of levels and cases depends on: the criteria (names and descriptions, in order)
   * and the number of cases. Weights are not part of it, so changing only a weight keeps the draft.
   */
  readonly signature = computed(
    () => `${criteriaOrderSignature(this.criteria())}#${this.caseCount()}`,
  );
  /** The draft still matches the criteria: levels and cases can be opened. */
  readonly draftReady = computed(() => !!this.draft() && this.draftFor() === this.signature());

  readonly nameProblem = computed(() =>
    this.base() ? null : rubricNameProblem(this.rubricName(), this.takenNames()),
  );
  readonly nameReady = computed(() => !!this.base() || this.nameLocked());

  readonly templateUnchanged = computed(() => {
    const template = this.templateCriteria();
    return (
      !this.base() &&
      !!template &&
      criteriaSignature(template) === criteriaSignature(this.criteria())
    );
  });

  /** The criteria are still those of a template that has to change to be a new rubric. */
  readonly templateBlocks = computed(() => this.templateUnchanged() && !this.templateReusable());

  /** The published rubric of the course with the same criteria, for a new rubric only. */
  readonly duplicateOf = computed<RubricStart | null>(() => {
    if (this.base()) return null;
    const mine = criteriaSignature(this.criteria());
    return this.courseRubrics().find(item => criteriaSignature(item.criteria) === mine) ?? null;
  });

  readonly block = computed(() =>
    criteriaBlock({
      nameReady: this.nameReady(),
      criteria: this.criteria(),
      templateUnchanged: this.templateBlocks(),
      duplicateOf: this.duplicateOf()?.name ?? null,
    }),
  );

  /** What changed against the rubric being changed, listed before moving on. */
  readonly changes = computed(() => {
    const base = this.base();
    return base ? criteriaChanges(base.criteria, this.criteria()) : [];
  });

  readonly canUndo = computed(() => this.history().entries.length > 0);
  readonly undoLabel = computed<I18nText | null>(() => {
    return this.history().entries.at(-1)?.snapshot.label ?? null;
  });

  /**
   * A next version whose criteria, levels and test cases are all those of its base: the server
   * refuses it, because it is the same rubric that already exists.
   */
  readonly unchangedFromBase = computed(
    () => !!this.base() && !!this.baseSnapshot()?.casesKnown && this.sameAsBase(),
  );

  /** The draft holds something the teacher made or changed, not just the base as it was loaded. */
  readonly draftEdited = computed(() => !!this.draft() && !this.sameAsBase());

  /** The draft and the criteria are still those of the base as it was loaded. */
  private readonly sameAsBase = computed(() => {
    const snapshot = this.baseSnapshot();
    const draft = this.draft();
    return (
      !!snapshot &&
      !!draft &&
      this.draftReady() &&
      criteriaSignature(this.criteria()) === snapshot.criteria &&
      draftSignature(draft) === snapshot.draft
    );
  });

  readonly problems = computed<DraftProblem[]>(() => {
    const draft = this.draft();
    if (!draft || !this.draftReady()) return [];
    return [...draftProblems(this.criteria(), draft), ...this.serverProblems()];
  });

  /** Starts the flow from scratch, or from the rubric whose next version this will be. */
  start(mode: AuthoringMode, base: RubricStart | null): void {
    this.mode.set(mode);
    this.step.set('criteria');
    this.base.set(base);
    this.templateId.set('');
    this.templateCriteria.set(null);
    this.templateReusable.set(false);
    this.rubricName.set(base?.name ?? '');
    this.nameLocked.set(!!base);
    this.nameTried.set(false);
    this.criteria.set(base ? structuredClone(base.criteria) : [blankCriterion(WEIGHT_TOTAL)]);
    this.selected.set(0);
    this.history.set(emptyHistory());
    this.clearDraft();
    this.baseSnapshot.set(null);
    this.savedPrompt.set(undefined);
    this.changesAccepted.set(false);
  }

  /**
   * Loads the levels and test cases of the base version as a draft the teacher can edit, instead of
   * asking for new ones. Without `cases` (the base has no Golden Set to read) the levels are kept
   * and the cases start blank.
   */
  loadBaseDraft(levels: DimensionDraft[], cases: CaseDraft[] | null): void {
    const list = cases ?? [];
    const known = list.length > 0;
    if (known) this.setCaseCount(list.length);
    const draft: BundleDraft = {
      dimensions: structuredClone(levels),
      cases: known ? structuredClone(list) : blankDraft(levels.length, this.caseCount()).cases,
    };
    this.draft.set(draft);
    this.draftFor.set(this.signature());
    this.draftOrigin.set(null);
    this.userPrompt.set('');
    this.confirmKey.set(crypto.randomUUID());
    this.serverProblems.set([]);
    this.levelIndex.set(0);
    this.caseIndex.set(0);
    this.baseSnapshot.set({
      criteria: criteriaSignature(this.criteria()),
      draft: draftSignature(draft),
      casesKnown: known,
    });
  }

  /** Rebuilds a new rubric left with a platform AI request running (resumed from the hub). */
  restore(saved: {
    rubricName: string;
    criteria: Criterion[];
    caseCount: number;
    templateId: string;
  }): void {
    this.start('ai', null);
    this.rubricName.set(saved.rubricName);
    this.nameLocked.set(true);
    this.criteria.set(structuredClone(saved.criteria));
    this.templateId.set(saved.templateId);
    this.setCaseCount(saved.caseCount);
  }

  /**
   * A template is a new starting point: its criteria are loaded and the undo history restarts.
   *
   * @param reusable the teacher may keep it unchanged (the platform template); a rubric of the
   *   course has to change, or it would repeat that rubric
   */
  applyTemplate(template: RubricStart | null, reusable = false): void {
    this.templateId.set(template?.id ?? '');
    this.templateCriteria.set(template ? structuredClone(template.criteria) : null);
    this.templateReusable.set(!!template && reusable);
    this.criteria.set(
      template ? structuredClone(template.criteria) : [blankCriterion(WEIGHT_TOTAL)],
    );
    this.selected.set(0);
    this.history.set(emptyHistory());
  }

  setName(name: string): void {
    this.rubricName.set(name.slice(0, AUTHORING_LIMITS.rubricNameMax));
  }

  /** @returns whether the name could be confirmed */
  lockName(): boolean {
    if (this.nameProblem()) {
      this.nameTried.set(true);
      return false;
    }
    this.rubricName.update(name => name.trim());
    this.nameLocked.set(true);
    this.nameTried.set(false);
    return true;
  }

  editName(): void {
    this.nameLocked.set(false);
    this.nameTried.set(false);
  }

  setCaseCount(count: number): void {
    this.caseCount.set(
      Math.max(AUTHORING_LIMITS.minCases, Math.min(AUTHORING_LIMITS.maxCases, count)),
    );
    this.caseIndex.set(0);
  }

  selectCriterion(index: number): void {
    this.selected.set(Math.max(0, Math.min(index, this.criteria().length - 1)));
  }

  /**
   * Changes one field of a criterion. Consecutive edits of the same field undo as one step.
   *
   * @param field `name`, `weight` or `description`
   */
  editCriterion(index: number, field: keyof Criterion, value: string | number): void {
    const current = this.criteria()[index];
    if (!current) return;
    const limits: Partial<Record<keyof Criterion, number>> = {
      name: AUTHORING_LIMITS.criterionNameMax,
      description: AUTHORING_LIMITS.descriptionMax,
    };
    const next =
      field === 'weight'
        ? Math.max(0, Math.min(WEIGHT_TOTAL, Number(value) || 0))
        : String(value).slice(0, limits[field]);
    if (current[field] === next) return;
    this.record(
      { key: `calibrationFlow.undo.${field}`, params: { name: current.name } },
      `${field}-${index}`,
    );
    this.criteria.update(list =>
      list.map((item, position) => (position === index ? { ...item, [field]: next } : item)),
    );
  }

  addCriterion(): void {
    const list = this.criteria();
    if (list.length >= AUTHORING_LIMITS.maxCriteria) return;
    this.record({ key: 'calibrationFlow.undo.add' }, null);
    this.criteria.set([...list, blankCriterion(0)]);
    this.selected.set(list.length);
  }

  removeCriterion(index: number): void {
    const list = this.criteria();
    if (list.length <= AUTHORING_LIMITS.minCriteria || !list[index]) return;
    this.record({ key: 'calibrationFlow.undo.remove', params: { name: list[index].name } }, null);
    this.criteria.set(list.filter((_, position) => position !== index));
    this.selected.set(Math.max(0, index - 1));
  }

  adjustWeights(): void {
    this.record({ key: 'calibrationFlow.undo.adjust' }, null);
    this.criteria.update(adjustToTotal);
  }

  undo(): void {
    const result = undoChange(this.history());
    if (!result) return;
    this.history.set(result.history);
    this.criteria.set(result.snapshot.criteria);
    this.selected.set(result.snapshot.selected);
  }

  private record(label: I18nText, field: string | null): void {
    const snapshot = {
      criteria: structuredClone(this.criteria()),
      selected: this.selected(),
      label,
    };
    this.history.update(history => recordChange(history, snapshot, label.key, field));
    this.changesAccepted.set(false);
  }

  /** Keeps the levels and cases the server proposed or validated for the current criteria. */
  setDraft(
    bundle: RubricBundle,
    userPrompt: string,
    origin: AuthoringOrigin = ORIGIN[this.mode()],
  ): void {
    this.draft.set(draftFromBundle(bundle, this.criteria()));
    this.draftFor.set(this.signature());
    this.draftOrigin.set(origin);
    this.userPrompt.set(userPrompt);
    this.confirmKey.set(crypto.randomUUID());
    this.serverProblems.set([]);
    this.levelIndex.set(0);
    this.caseIndex.set(0);
  }

  /**
   * By hand: blank levels and cases for the current criteria, unless there is already a draft for
   * them (changing only weights or scores keeps it).
   */
  startManualDraft(): void {
    if (this.draftReady()) return;
    this.draft.set(blankDraft(this.criteria().length, this.caseCount()));
    this.draftFor.set(this.signature());
    this.draftOrigin.set(null);
    this.userPrompt.set('');
    this.confirmKey.set(crypto.randomUUID());
    this.serverProblems.set([]);
    this.levelIndex.set(0);
    this.caseIndex.set(0);
  }

  clearDraft(): void {
    this.draft.set(null);
    this.draftFor.set(null);
    this.draftOrigin.set(null);
    this.userPrompt.set('');
    this.serverProblems.set([]);
  }

  updateLevel(criterion: number, level: number, patch: Partial<LevelDraft>): void {
    this.editDraft(draft => {
      const levels = draft.dimensions[criterion].levels;
      levels[level] = { ...levels[level], ...patch };
    });
  }

  updateCase(index: number, next: CaseDraft): void {
    this.editDraft(draft => {
      draft.cases[index] = next;
    });
  }

  private editDraft(change: (draft: BundleDraft) => void): void {
    const draft = this.draft();
    if (!draft) return;
    const copy = structuredClone(draft);
    change(copy);
    this.draft.set(copy);
    this.confirmKey.set(crypto.randomUUID());
    // An edit may fix what the server pointed out; it checks again on the next confirmation.
    this.serverProblems.set([]);
  }
}
