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
  GenericCard,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { Level, LEVELS } from '../../data-access/calibration.models';
import {
  adjustWeights,
  criteriaPayload,
  criteriaShares,
  criteriaTotal,
  CriterionDraft,
  FieldErrors,
  REVIEW_LIMITS,
  saveFailure,
  serverFieldErrors,
  validateCriteria,
  weightsWereAdjusted,
} from '../../data-access/review-edit';
import { EditSession } from '../../data-access/review-edit-session';
import { AutoGrowDirective } from './auto-grow.directive';
import { ReviewSaveBarComponent } from './save-bar.component';
import { GlossaryHintComponent } from '../glossary-hint/glossary-hint.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';

/** What went wrong saving, in words by the save button. */
export type SaveProblem = 'stale' | 'calibrated' | 'invalid' | 'forbidden' | 'failed';

/**
 * Edits the criteria of the draft before calibrating: name, description and weight in line, and the
 * three levels of each criterion in a wide drawer (not squeezed into the card). One save for the
 * whole section: it sends the criteria and the draft makes a new revision. While there are unsaved
 * changes the page does not let the teacher calibrate (it asks this component through
 * `pendingChange`). Ctrl+S saves and Esc discards.
 */
@Component({
  selector: 'app-review-criteria-editor',
  imports: [
    GlossaryHintComponent,
    AutoGrowDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDrawer,
    OverlayFocusDirective,
    GenericInput,
    GenericTextarea,
    ReviewSaveBarComponent,
    TPipe,
  ],
  templateUrl: './criteria-editor.component.html',
  styleUrl: './criteria-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(keydown.control.s)': 'saveFromKeyboard($event)',
    '(keydown.meta.s)': 'saveFromKeyboard($event)',
    '(keydown.escape)': 'discardFromKeyboard()',
  },
})
export class ReviewCriteriaEditorComponent {
  private readonly api = inject(CourseCalibrationBundleService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly draftId = input.required<string>();
  /** The revision of the draft the page knows; a save sends it. */
  readonly revision = input<number | null>(null);
  /** The criteria as the server has them. */
  readonly criteria = input.required<readonly CriterionDraft[]>();
  readonly canWrite = input(true);
  /** Another section is saving: the revision is about to change, so this one waits. */
  readonly otherBusy = input(false);

  /** The save went through: the new revision of the draft. */
  readonly saved = output<number>();
  /** Whether this section has changes that are not saved. */
  readonly pendingChange = output<boolean>();
  /** Whether this section is saving right now. */
  readonly savingChange = output<boolean>();
  /** The save failed with a revision or a state the page has to refresh. */
  readonly conflict = output<'stale' | 'calibrated'>();

  protected readonly limits = REVIEW_LIMITS;
  protected readonly levels = LEVELS;
  protected readonly session = new EditSession<CriterionDraft[]>([]);
  protected readonly problem = signal<SaveProblem | null>(null);
  /** The criterion whose levels are open in the drawer (its position), or null. */
  protected readonly editing = signal<number | null>(null);
  protected readonly drawerOpen = signal(false);

  protected readonly drafts = this.session.draft;
  private readonly clientErrors = computed<FieldErrors>(() => validateCriteria(this.drafts()));
  protected readonly errors = computed<FieldErrors>(() => ({
    ...this.clientErrors(),
    ...this.session.serverErrors(),
  }));
  protected readonly valid = computed(() => Object.keys(this.clientErrors()).length === 0);
  /** Valid, with the revision known and no other section saving. */
  protected readonly saveReady = computed(
    () => this.valid() && !this.otherBusy() && !this.session.inflight() && this.revision() !== null,
  );
  protected readonly total = computed(() => criteriaTotal(this.drafts()));
  /** How much each criterion counts, in percent, as the copilot shows it. */
  protected readonly shares = computed(() => criteriaShares(this.drafts()));
  /** A note from the last save, as an i18n key: the server adjusted the weights to add up to 100. */
  protected readonly notice = signal<string | null>(null);
  protected readonly editedCriterion = computed(() => {
    const index = this.editing();
    return index === null ? null : (this.drafts()[index] ?? null);
  });

  constructor() {
    effect(() => this.session.sync(this.criteria().map(item => structuredClone(item))));
    effect(() => this.pendingChange.emit(this.session.pending()));
    effect(() => this.savingChange.emit(this.session.inflight()));
  }

  /** @returns the message of a field, as the form shows it, or an empty string */
  protected message(path: string): string {
    this.i18n.lang();
    const error = this.errors()[path];
    return error ? this.i18n.t(error.key, error.params) : '';
  }

  protected hasLevelProblem(index: number): boolean {
    return Object.keys(this.errors()).some(path => path.startsWith(`/dimensions/${index}/levels`));
  }

  protected setText(index: number, field: 'name' | 'description', value: string): void {
    this.update(index, { [field]: value }, field === 'name' ? 'editName' : 'editDescription');
  }

  protected setWeight(index: number, value: string): void {
    const weight = value.trim() === '' ? null : Number(value);
    this.update(index, { weight }, 'editWeight');
  }

  protected setLevelText(
    index: number,
    level: Level,
    field: 'behavior' | 'example',
    value: string,
  ): void {
    this.updateLevel(index, level, { [field]: value }, `${field}-${level}`);
  }

  protected setLevelScore(index: number, level: Level, value: string): void {
    this.updateLevel(
      index,
      level,
      { score: value.trim() === '' ? null : Number(value) },
      `score-${level}`,
    );
  }

  protected adjust(): void {
    this.notice.set(null);
    this.session.edit(adjustWeights(this.drafts()), 'adjustWeights', null);
  }

  protected openLevels(index: number): void {
    this.editing.set(index);
    this.drawerOpen.set(true);
  }

  protected save(): void {
    const revision = this.revision();
    if (!this.canSave() || revision === null) return;
    const sent = this.drafts();
    this.session.saving();
    this.problem.set(null);
    this.notice.set(null);
    this.api
      .saveRubric(this.courseId(), this.draftId(), revision, criteriaPayload(sent))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: answer => {
          this.session.succeeded(sent);
          if (weightsWereAdjusted(answer.warnings))
            this.notice.set('calibrationFlow.edit.criteria.weightsAdjusted');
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

  private update(index: number, change: Partial<CriterionDraft>, label: string): void {
    this.notice.set(null);
    this.session.edit(
      this.drafts().map((item, at) => (at === index ? { ...item, ...change } : item)),
      label,
      `${label}-${index}`,
    );
  }

  private updateLevel(
    index: number,
    level: Level,
    change: Partial<CriterionDraft['levels'][Level]>,
    field: string,
  ): void {
    this.session.edit(
      this.drafts().map((item, at) =>
        at === index
          ? { ...item, levels: { ...item.levels, [level]: { ...item.levels[level], ...change } } }
          : item,
      ),
      'editLevel',
      `${field}-${index}`,
    );
  }
}
