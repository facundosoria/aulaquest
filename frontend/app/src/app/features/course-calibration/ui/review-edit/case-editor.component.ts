import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ReviewCase } from '../../data-access/bundle-review';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { Level } from '../../data-access/calibration.models';
import {
  addTurn,
  CaseDraft,
  caseFromItem,
  casePayload,
  FieldErrors,
  levelOfScore,
  moveTurn,
  pointsAway,
  removeTurn,
  REVIEW_LIMITS,
  saveFailure,
  serverFieldErrors,
  validateCase,
} from '../../data-access/review-edit';
import { EditSession } from '../../data-access/review-edit-session';
import { ReviewDimension } from '../review-case-card/review-case-card.component';
import { AutoGrowDirective } from './auto-grow.directive';
import { SaveProblem } from './criteria-editor.component';
import { ReviewSaveBarComponent } from './save-bar.component';
import { GlossaryHintComponent } from '../glossary-hint/glossary-hint.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';

/** One row of the scores: the criterion, the typed score and what it is compared with. */
interface ScoreRow {
  key: string;
  name: string;
  value: string;
  level: Level | null;
  saved: number | null;
  changeFromSaved: number | null;
  ai: number | null;
  awayFromAi: number | null;
}

/**
 * Edits one test case of the draft before calibrating: the score of each criterion (0 to 100,
 * with the level it is closest to and the gap with the model's rehearsal recalculated as it is
 * typed), the justification of each score, and the conversation turn by turn in a wide drawer. One
 * save per case; Ctrl+S saves and Esc discards. The card above it stays as it is.
 */
@Component({
  selector: 'app-review-case-editor',
  imports: [
    GlossaryHintComponent,
    AutoGrowDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    OverlayFocusDirective,
    GenericInput,
    GenericRadioGroup,
    GenericTextarea,
    ReviewSaveBarComponent,
    TPipe,
  ],
  templateUrl: './case-editor.component.html',
  styleUrl: './case-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(keydown.control.s)': 'saveFromKeyboard($event)',
    '(keydown.meta.s)': 'saveFromKeyboard($event)',
    '(keydown.escape)': 'discardFromKeyboard()',
  },
})
export class ReviewCaseEditorComponent {
  private readonly api = inject(CourseCalibrationBundleService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly draftId = input.required<string>();
  readonly revision = input<number | null>(null);
  /** The case as the server has it. */
  readonly item = input.required<ReviewCase>();
  /** Position of the case in the draft, from 1. */
  readonly number = input.required<number>();
  readonly dimensions = input.required<readonly ReviewDimension[]>();
  readonly canWrite = input(true);
  readonly otherBusy = input(false);

  readonly saved = output<number>();
  readonly pendingChange = output<boolean>();
  /** Whether this section is saving right now. */
  readonly savingChange = output<boolean>();
  readonly conflict = output<'stale' | 'calibrated'>();

  protected readonly limits = REVIEW_LIMITS;
  protected readonly roleChoices = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return (['STUDENT', 'TUTOR'] as const).map(role => ({
      value: role,
      label: this.i18n.t(`calibrationFlow.review.role.${role}`),
    }));
  });
  protected readonly session = new EditSession<CaseDraft>({ turns: [], scores: {}, reasons: {} });
  protected readonly problem = signal<SaveProblem | null>(null);
  protected readonly drawerOpen = signal(false);
  protected readonly expanded = signal(false);
  /** Open while the teacher asked for it, and always while there are changes not saved. */
  protected readonly open = computed(() => this.expanded() || this.session.pending());

  protected readonly draft = this.session.draft;
  private readonly keys = computed(() => this.dimensions().map(dimension => dimension.key));
  private readonly clientErrors = computed<FieldErrors>(() =>
    validateCase(this.draft(), this.keys()),
  );
  protected readonly errors = computed<FieldErrors>(() => ({
    ...this.clientErrors(),
    ...this.session.serverErrors(),
  }));
  protected readonly valid = computed(() => Object.keys(this.clientErrors()).length === 0);
  /** Valid, with the revision known and no other section saving. */
  protected readonly saveReady = computed(
    () => this.valid() && !this.otherBusy() && !this.session.inflight() && this.revision() !== null,
  );
  protected readonly canAddTurn = computed(
    () => this.draft().turns.length < REVIEW_LIMITS.maxTurns,
  );
  protected readonly canRemoveTurn = computed(
    () => this.draft().turns.length > REVIEW_LIMITS.minTurns,
  );

  protected readonly rows = computed<ScoreRow[]>(() => {
    const draft = this.draft();
    const item = this.item();
    return this.dimensions().map(dimension => {
      const typed = draft.scores[dimension.key];
      const saved = item.reference_scores[dimension.key] ?? null;
      const anchors: Partial<Record<Level, number | null>> = {};
      for (const level of dimension.levels ?? []) anchors[level.level as Level] = level.score;
      const ai =
        item.rehearsal_scores?.[dimension.key] ??
        item.rehearsal_team?.dimensions.find(row => row.key === dimension.key)?.final ??
        null;
      return {
        key: dimension.key,
        name: dimension.name,
        value: typed === null || typed === undefined ? '' : `${typed}`,
        level: levelOfScore(typed, anchors),
        saved,
        changeFromSaved: pointsAway(typed, saved),
        ai,
        awayFromAi: pointsAway(typed, ai),
      };
    });
  });

  constructor() {
    effect(() => this.session.sync(caseFromItem(this.item(), this.keys())));
    effect(() => this.pendingChange.emit(this.session.pending()));
    effect(() => this.savingChange.emit(this.session.inflight()));
  }

  protected message(path: string): string {
    this.i18n.lang();
    const error = this.errors()[path];
    return error ? this.i18n.t(error.key, error.params) : '';
  }

  protected setScore(key: string, value: string): void {
    const score = value.trim() === '' ? null : Number(value);
    this.session.edit(
      { ...this.draft(), scores: { ...this.draft().scores, [key]: score } },
      'editScore',
      `score-${key}`,
    );
  }

  protected setReason(key: string, value: string): void {
    this.session.edit(
      { ...this.draft(), reasons: { ...this.draft().reasons, [key]: value } },
      'editReason',
      `reason-${key}`,
    );
  }

  protected setTurnText(id: number, content: string): void {
    this.session.edit(
      {
        ...this.draft(),
        turns: this.draft().turns.map(turn => (turn.id === id ? { ...turn, content } : turn)),
      },
      'editTurn',
      `turn-${id}`,
    );
  }

  protected setTurnRole(id: number, role: 'STUDENT' | 'TUTOR'): void {
    this.session.edit(
      {
        ...this.draft(),
        turns: this.draft().turns.map(turn => (turn.id === id ? { ...turn, role } : turn)),
      },
      'editRole',
      null,
    );
  }

  protected add(): void {
    this.session.edit(addTurn(this.draft()), 'addTurn', null);
  }

  protected remove(id: number): void {
    this.session.edit(removeTurn(this.draft(), id), 'removeTurn', null);
  }

  protected move(id: number, step: -1 | 1): void {
    this.session.edit(moveTurn(this.draft(), id, step), 'moveTurn', null);
  }

  protected save(): void {
    const revision = this.revision();
    if (!this.canSave() || revision === null) return;
    const sent = this.draft();
    this.session.saving();
    this.problem.set(null);
    this.api
      .saveCase(
        this.courseId(),
        this.draftId(),
        this.item().id,
        revision,
        casePayload(sent, this.keys()),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: answer => {
          this.session.succeeded(sent);
          this.saved.emit(answer.revision);
        },
        error: (failure: unknown) => {
          const kind = saveFailure(failure);
          this.problem.set(kind);
          this.session.failed(serverFieldErrors(failure));
          if (kind === 'stale' || kind === 'calibrated') this.conflict.emit(kind);
        },
      });
  }

  protected canSave(): boolean {
    return (
      this.canWrite() &&
      this.valid() &&
      this.session.dirty() &&
      !this.session.inflight() &&
      !this.otherBusy() &&
      this.revision() !== null
    );
  }

  protected reason(): string | null {
    if (!this.valid()) return 'calibrationFlow.edit.reason.invalid';
    if (this.otherBusy()) return 'calibrationFlow.edit.reason.otherSaving';
    return null;
  }

  protected discard(): void {
    this.session.discard();
    this.problem.set(null);
  }

  protected saveFromKeyboard(event: Event): void {
    event.preventDefault();
    this.save();
  }

  protected discardFromKeyboard(): void {
    if (this.drawerOpen() || !this.session.dirty()) return;
    this.discard();
  }
}
