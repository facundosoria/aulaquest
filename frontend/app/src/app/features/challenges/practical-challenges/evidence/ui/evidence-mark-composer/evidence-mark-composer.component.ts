import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericIcon,
  GenericSegmented,
  GenericSelect,
  GenericText,
  GenericTextarea,
  type GenericSegmentedOption,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import type { EvidenceMoment } from '../../data-access/evidence-moments.models';
import {
  CreateReviewMark,
  REVIEW_MOTIVES,
  REVIEW_SEVERITIES,
  ReviewMotive,
  ReviewSeverity,
} from '../../data-access/review-marks.models';
import { momentKindLabel, momentTitle } from '../evidence-moment-list/evidence-moment-presentation';

/** The bounds the review-mark contract puts on a rationale and on the events it cites. */
export const MARK_RATIONALE_MIN = 20;
export const MARK_RATIONALE_MAX = 2000;
export const MARK_MAX_EVENTS = 100;

const MARKS = 'evidencePanel.explorer.marks';

/** One cited moment as the drawer lists it. */
interface CitedFactView {
  readonly id: string;
  readonly time: string;
  readonly kind: string;
  readonly subject: string;
}

/**
 * The tray that counts the cited moments and the drawer with the review-mark form (mockup `#tray`,
 * `openMark`, `saveMark`). It validates what the backend enforces, emits the mark and keeps what
 * the teacher wrote until `reset()`; saving is the container's job.
 */
@Component({
  selector: 'app-evidence-mark-composer',
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericIcon,
    GenericSegmented,
    GenericSelect,
    GenericText,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './evidence-mark-composer.component.html',
  styleUrl: './evidence-mark-composer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceMarkComposerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The moments cited for the mark, in any order. */
  readonly cited = input.required<readonly EvidenceMoment[]>();
  /** Whether the container is storing the mark. */
  readonly saving = input(false);
  /** Whether the last attempt to store it failed; what was written stays. */
  readonly failed = input(false);
  /** Whether the drawer is open. */
  readonly open = model(false);

  /** Emitted with the mark, as the backend takes it (`confirm: false`). */
  readonly submitted = output<CreateReviewMark>();
  /** Emitted when the professor removes every citation. */
  readonly cleared = output<void>();

  readonly motive = signal<string>(REVIEW_MOTIVES[0]);
  readonly severity = signal<string>(REVIEW_SEVERITIES[0]);
  readonly rationale = signal('');
  private readonly attempted = signal(false);

  readonly maxLength = MARK_RATIONALE_MAX;

  readonly motiveOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return REVIEW_MOTIVES.map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.review.motive.${value}`),
    }));
  });

  readonly severityOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return REVIEW_SEVERITIES.map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.review.severity.${value}`),
    }));
  });

  /** The event of each cited moment, once: a gap has none. */
  readonly evidenceEventIds = computed<readonly string[]>(() => [
    ...new Set(
      [...this.cited()]
        .sort((a, b) => a.startMs - b.startMs)
        .flatMap(moment => (moment.primary ? [moment.primary.eventId] : [])),
    ),
  ]);

  /** The cited moments in time order, told for the drawer. */
  readonly citedFacts = computed<readonly CitedFactView[]>(() => {
    this.i18n.lang();
    return [...this.cited()]
      .sort((a, b) => a.startMs - b.startMs)
      .map(moment => ({
        id: moment.id,
        time: this.format.timeWithSeconds(moment.startMs),
        kind: momentKindLabel(this.i18n, moment),
        subject: momentTitle(this.i18n, moment),
      }));
  });

  /** What is wrong with the mark; empty while it is valid. */
  readonly problem = computed(() => {
    this.i18n.lang();
    const length = this.rationale().trim().length;
    if (length < MARK_RATIONALE_MIN) {
      return this.i18n.t('evidencePanel.review.quickMark.tooShort', { min: MARK_RATIONALE_MIN });
    }
    if (length > MARK_RATIONALE_MAX) {
      return this.i18n.t(`${MARKS}.tooLong`, { max: MARK_RATIONALE_MAX });
    }
    const events = this.evidenceEventIds().length;
    if (events > MARK_MAX_EVENTS) return this.i18n.t(`${MARKS}.tooMany`, { max: MARK_MAX_EVENTS });
    if (this.severity() !== REVIEW_SEVERITIES[0] && events < 2) {
      return this.i18n.t('evidencePanel.review.marks.fieldErrors.citations');
    }
    return '';
  });

  /** Shown once the professor tried to save, then kept live while they fix it. */
  readonly error = computed(() => (this.attempted() ? this.problem() : ''));

  /** The count text of the tray. */
  readonly trayText = computed(() => {
    this.i18n.lang();
    const count = this.cited().length;
    return this.i18n.t(`${MARKS}.cited${count === 1 ? 'One' : 'Many'}`, { count });
  });

  /** Opens the drawer on the form. */
  openForm(): void {
    this.open.set(true);
  }

  /** Closes the drawer; what was written stays. */
  cancel(): void {
    if (!this.saving()) this.open.set(false);
  }

  /** Validates and emits the mark. */
  submit(): void {
    if (this.saving()) return;
    this.attempted.set(true);
    if (this.problem() !== '') return;
    this.submitted.emit({
      motive: this.motive() as ReviewMotive,
      severity: this.severity() as ReviewSeverity,
      rationale: this.rationale().trim(),
      evidenceEventIds: this.evidenceEventIds(),
      confirm: false,
    });
  }

  /** Clears the form after the mark was saved, and closes the drawer. */
  reset(): void {
    this.motive.set(REVIEW_MOTIVES[0]);
    this.severity.set(REVIEW_SEVERITIES[0]);
    this.rationale.set('');
    this.attempted.set(false);
    this.open.set(false);
  }
}
