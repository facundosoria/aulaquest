import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDisclosure,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  GenericSpinner,
  GenericStatusIcon,
  GenericTextarea,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { evidenceEventText } from '../../evidence-catalog';
import { TimelineItem } from '../../evidence-panel.models';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';
import { EVIDENCE_HELP_TOPICS, EVIDENCE_REVIEW_FIELD_HELP } from '../../help-topics';
import { EvidenceLinkedEventsComponent } from '../../ui/evidence-linked-events/evidence-linked-events.component';
import { ReviewMarksService } from '../../data-access/review-marks.service';
import {
  REVIEW_MOTIVES,
  REVIEW_SEVERITIES,
  ReviewMark,
  ReviewMotive,
  ReviewSeverity,
  ReviewState,
} from '../../data-access/review-marks.models';

/**
 * The review marks of an attempt (teacher side).
 *
 * <p>A mark is a signed decision, not a signal: the professor picks a motive and a severity,
 * writes the argument the student will read, cites the facts it rests on and affirms it. The
 * panel never writes the attempt score, and it shows the marks apart from the automatic
 * signals so the two are never read as the same thing.
 */
@Component({
  selector: 'app-evidence-review-marks',
  imports: [
    NgTemplateOutlet,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDisclosure,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericPopover,
    GenericSearchField,
    GenericSelect,
    GenericSpinner,
    GenericStatusIcon,
    GenericTextarea,
    HelpHintComponent,
    EvidenceLinkedEventsComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <section class="marks" [attr.aria-label]="'evidencePanel.review.marks.title' | t">
      <div class="marks__title-row">
        <h2>{{ 'evidencePanel.review.marks.title' | t }}</h2>
        <app-help-hint [topic]="help.reviewMarks" />
      </div>
      <p class="marks__notice" role="note">{{ 'evidencePanel.review.marks.notice' | t }}</p>

      <section aria-labelledby="review-mark-form-title">
        <h3 id="review-mark-form-title">{{ 'evidencePanel.review.marks.formTitle' | t }}</h3>
        <div class="marks__form">
          <div class="marks__field">
            <div class="marks__field-label">
              <label [attr.for]="motiveControl.selectId">{{ fieldHelp.motive.titleKey | t }}</label>
              <ng-container
                [ngTemplateOutlet]="fieldExplanation"
                [ngTemplateOutletContext]="{ $implicit: fieldHelp.motive }"
              />
            </div>
            <generic-select
              #motiveControl
              [options]="motiveOptions()"
              [value]="motive()"
              [error]="motiveError()"
              (valueChange)="setMotive($event)"
            />
          </div>
          <div class="marks__field">
            <div class="marks__field-label">
              <label [attr.for]="severityControl.selectId">
                {{ fieldHelp.severity.titleKey | t }}
              </label>
              <ng-container
                [ngTemplateOutlet]="fieldExplanation"
                [ngTemplateOutletContext]="{ $implicit: fieldHelp.severity }"
              />
            </div>
            <generic-select
              #severityControl
              [options]="severityOptions()"
              [value]="severity()"
              [error]="severityError()"
              (valueChange)="setSeverity($event)"
            />
          </div>
          <div class="marks__field">
            <div class="marks__field-label">
              <label [attr.for]="rationaleControl.textareaId">
                {{ fieldHelp.rationale.titleKey | t }}
              </label>
              <ng-container
                [ngTemplateOutlet]="fieldExplanation"
                [ngTemplateOutletContext]="{ $implicit: fieldHelp.rationale }"
              />
            </div>
            <generic-textarea
              #rationaleControl
              [hint]="'evidencePanel.review.marks.rationaleHint' | t"
              [rows]="4"
              [showCount]="true"
              [maxLength]="2000"
              [error]="rationaleError()"
              [(value)]="rationale"
            />
          </div>
          <div class="marks__cite">
            <p class="marks__hint">{{ 'evidencePanel.review.marks.citeHint' | t }}</p>
            <generic-button
              variant="secondary"
              size="sm"
              [disabled]="submitting()"
              [ariaExpanded]="pickerOpen()"
              ariaControls="review-citation-picker"
              (click)="togglePicker()"
            >
              {{ 'evidencePanel.review.marks.cite' | t: { count: cited().length } }}
            </generic-button>
          </div>
          <p class="marks__hint" role="status" aria-live="polite">
            {{ 'evidencePanel.review.marks.selectedCount' | t: { count: cited().length } }}
          </p>
          @if (citationsError(); as message) {
            <p class="marks__error">{{ message }}</p>
          }
          <p class="marks__hint">{{ 'evidencePanel.review.marks.validationHint' | t }}</p>
          <div class="marks__submit">
            <!-- Enabled while the form is incomplete: pressing it shows what is missing. -->
            <generic-button
              variant="primary"
              size="sm"
              [disabled]="submitting()"
              (click)="submit()"
            >
              {{
                (submitting()
                  ? 'evidencePanel.review.marks.saving'
                  : 'evidencePanel.review.marks.submit'
                ) | t
              }}
            </generic-button>
          </div>
        </div>
      </section>
      <ng-template #fieldExplanation let-field>
        <generic-popover
          [triggerLabel]="'evidencePanel.catalog.helpFor' | t: { name: (field.titleKey | t) }"
          [panelLabel]="field.titleKey | t"
          placement="top"
          alignment="center"
          [viewportMargin]="24"
          [gap]="10"
          [width]="360"
        >
          <span popoverTrigger aria-hidden="true">
            <generic-status-icon tone="info" [size]="16" />
          </span>
          <div class="marks__field-explanation">
            <strong>{{ field.titleKey | t }}</strong>
            <p>{{ field.bodyKey | t }}</p>
          </div>
        </generic-popover>
      </ng-template>
      <generic-drawer
        id="review-citation-picker"
        [(open)]="pickerOpen"
        side="right"
        size="lg"
        [title]="'evidencePanel.review.marks.pickerTitle' | t"
        [closeLabel]="'common.actions.close' | t"
      >
        <div class="marks__picker">
          <generic-search-field
            [label]="'evidencePanel.review.marks.search' | t"
            [showLabel]="true"
            [clearLabel]="'evidencePanel.review.marks.clearSearch' | t"
            [(value)]="citationSearch"
          />
          <generic-select
            [label]="'evidencePanel.review.marks.eventType' | t"
            [options]="eventTypeOptions()"
            [value]="citationType()"
            (valueChange)="citationType.set($event)"
          />
          <generic-checkbox
            [label]="'evidencePanel.review.marks.selectedOnly' | t"
            [(checked)]="selectedOnly"
          />
          <p class="marks__hint">{{ 'evidencePanel.review.marks.pickerHint' | t }}</p>
          <p class="marks__hint" role="status" aria-live="polite">
            {{
              'evidencePanel.review.marks.matchCount' | t: { count: filteredCandidates().length }
            }}
          </p>
          <ul class="marks__choices">
            @for (fact of filteredCandidates(); track fact.eventId) {
              <li>
                <generic-checkbox
                  [label]="factSummary(fact)"
                  [description]="timestamp(fact.serverTs)"
                  [checked]="isCited(fact.eventId)"
                  [disabled]="submitting() || (!isCited(fact.eventId) && cited().length >= 100)"
                  (checkedChange)="toggleFact(fact, $event)"
                />
              </li>
            } @empty {
              <li>{{ 'evidencePanel.review.marks.noCandidates' | t }}</li>
            }
          </ul>
          @if (hasMoreCandidates()) {
            <generic-button
              variant="secondary"
              [disabled]="candidatesLoading()"
              (click)="moreCandidates.emit()"
            >
              {{ 'evidencePanel.review.marks.loadMore' | t }}
            </generic-button>
          }
        </div>
        <div footer class="marks__picker-footer">
          <p role="status" aria-live="polite">
            {{ 'evidencePanel.review.marks.selectedCount' | t: { count: cited().length } }}
          </p>
          <generic-button variant="primary" (click)="pickerOpen.set(false)">
            {{ 'evidencePanel.review.marks.done' | t }}
          </generic-button>
        </div>
      </generic-drawer>

      @if (failed()) {
        <generic-callout tone="danger" [title]="'evidencePanel.review.marks.error' | t">
          <p>{{ 'evidencePanel.review.marks.errorDetail' | t }}</p>
        </generic-callout>
      }
      @if (loading()) {
        <generic-spinner size="sm" [label]="'evidencePanel.review.marks.loading' | t" />
      } @else if (loadFailed()) {
        <generic-empty-state role="status" [title]="'evidencePanel.review.marks.error' | t" />
        <generic-button variant="secondary" (click)="reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      } @else if (marks().length === 0) {
        <generic-empty-state
          [title]="'evidencePanel.review.marks.emptyTitle' | t"
          [description]="'evidencePanel.review.marks.emptyBody' | t"
        />
      } @else {
        <ul class="marks__list">
          @for (mark of marks(); track mark.markId) {
            <li class="marks__item">
              <div class="marks__head">
                <h3 class="marks__motive">{{ motiveLabel(mark.motive) }}</h3>
                <time class="marks__date" [attr.datetime]="mark.createdAt">
                  {{ timestamp(mark.createdAt) }}
                </time>
              </div>
              <div class="marks__status">
                <span class="marks__status-pair">
                  <span>{{ 'evidencePanel.review.marks.severity' | t }}</span>
                  <generic-badge [tone]="toneOf(mark.severity)">
                    {{ severityLabel(mark.severity) }}
                  </generic-badge>
                </span>
                <span class="marks__status-pair">
                  <span>{{ 'evidencePanel.review.marks.stateLabel' | t }}</span>
                  <generic-badge [tone]="stateTone(mark.state)">
                    {{ stateLabel(mark.state) }}
                  </generic-badge>
                </span>
                <span class="marks__visibility">
                  {{
                    'evidencePanel.review.marks.' +
                      (studentVisible(mark.state) ? 'visibleToStudent' : 'teacherOnly') | t
                  }}
                </span>
              </div>
              <div class="marks__body">
                <strong class="marks__rationale-label">
                  {{ 'evidencePanel.review.marks.rationale' | t }}
                </strong>
                <p class="marks__rationale">{{ mark.rationale }}</p>
              </div>
              <div class="marks__footer">
                <generic-disclosure
                  class="marks__citations"
                  [title]="
                    (mark.evidenceEventIds.length === 1
                      ? 'evidencePanel.review.marks.factOne'
                      : 'evidencePanel.review.marks.factMany'
                    ) | t: { count: mark.evidenceEventIds.length }
                  "
                  [summary]="'evidencePanel.review.marks.citedEventsHint' | t"
                >
                  <app-evidence-linked-events
                    [eventIds]="mark.evidenceEventIds"
                    [metadata]="eventMetadata()"
                    (eventSelected)="eventSelected.emit($event)"
                  />
                </generic-disclosure>
                <div class="marks__actions">
                  @if (mark.evidenceEventIds[0]; as firstFact) {
                    <generic-button
                      variant="link"
                      size="sm"
                      (click)="eventSelected.emit(firstFact)"
                    >
                      {{ 'evidencePanel.review.marks.viewEvidence' | t }}
                      <generic-icon name="arrow-right" [size]="16" aria-hidden="true" />
                    </generic-button>
                  }
                  @if (canConfirm(mark.state)) {
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="submitting()"
                      (click)="move(mark, 'CONFIRMED')"
                    >
                      {{ 'evidencePanel.review.marks.confirm' | t }}
                    </generic-button>
                  }
                  @if (canDiscard(mark.state)) {
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="submitting()"
                      (click)="discardMark.set(mark)"
                    >
                      {{ 'evidencePanel.review.marks.discard' | t }}
                    </generic-button>
                  }
                </div>
              </div>
            </li>
          }
        </ul>
      }
    </section>

    <generic-confirm-modal
      [open]="discardMark() !== null"
      [title]="'evidencePanel.review.marks.discardConfirm.title' | t"
      [message]="'evidencePanel.review.marks.discardConfirm.body' | t"
      [confirmLabel]="'evidencePanel.review.marks.discardConfirm.confirm' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmDiscard()"
      (cancelled)="discardMark.set(null)"
    />
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
      container-type: inline-size;
    }
    .marks__notice {
      margin: 0 0 var(--space-3);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .marks__title-row {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }
    .marks__title-row h2 {
      margin: 0;
    }
    .marks__title-row app-help-hint {
      flex-shrink: 0;
    }
    .marks__field {
      min-width: 0;
    }
    .marks__field-label {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      margin-bottom: var(--space-1);
    }
    .marks__field-label label {
      font-size: var(--fs-small);
      font-weight: 600;
    }
    .marks__field-explanation {
      padding: var(--space-4);
      max-width: 70ch;
      overflow-wrap: anywhere;
    }
    .marks__field-explanation p {
      margin: var(--space-2) 0 0;
      color: var(--tpi-text-secondary);
    }
    .marks__form {
      display: grid;
      gap: var(--space-3);
    }
    .marks__cite,
    .marks__submit {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-3);
    }
    .marks__cite {
      justify-content: space-between;
    }
    .marks__cite generic-button {
      margin-inline-start: auto;
    }
    .marks__submit {
      justify-content: flex-end;
      margin-block-end: var(--space-4);
    }
    .marks__picker {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
      margin: 0;
      padding: 0;
    }
    .marks__choices {
      display: grid;
      gap: var(--space-2);
      list-style: none;
      margin: 0;
      padding: 0;
      overflow-wrap: anywhere;
      max-height: min(42dvh, 24rem);
      overflow-y: auto;
      overscroll-behavior: contain;
      scrollbar-color: var(--tpi-border) var(--tpi-surface);
      padding: var(--space-1);
    }
    .marks__choices li {
      padding-block: var(--space-2);
      border-bottom: 1px solid var(--tpi-border);
    }
    .marks__picker-footer {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
    }
    .marks__hint,
    .marks__facts {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .marks__error {
      margin: 0;
      color: var(--tpi-danger);
      font-size: var(--fs-small);
    }
    .marks__list {
      display: grid;
      gap: var(--space-3);
      margin: var(--space-3) 0 0;
      padding: 0;
      list-style: none;
    }
    .marks__item {
      display: grid;
      gap: var(--space-3);
      padding-block: var(--space-5);
      border-top: 1px solid var(--tpi-border);
      min-width: 0;
      font-family: var(--font-ui);
    }
    .marks__head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2) var(--space-3);
    }
    .marks__motive {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-h3);
      font-weight: 600;
      overflow-wrap: anywhere;
    }
    .marks__date {
      margin-inline-start: auto;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      font-variant-numeric: tabular-nums;
    }
    .marks__status {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-5);
    }
    .marks__status-pair {
      display: inline-flex;
      align-items: center;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
    .marks__status-pair > span,
    .marks__visibility,
    .marks__rationale-label {
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }
    .marks__body {
      display: grid;
      gap: var(--space-1);
      max-width: 70ch;
    }
    .marks__rationale {
      margin: 0;
      overflow-wrap: anywhere;
      white-space: pre-wrap;
      line-height: 1.6;
    }
    .marks__footer {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      align-items: start;
      gap: var(--space-4);
    }
    .marks__citations {
      min-width: 0;
    }
    .marks__actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-2);
    }
    @container (width <= 42rem) {
      .marks__date {
        margin-inline-start: 0;
      }
      .marks__footer {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceReviewMarksComponent {
  protected readonly help = EVIDENCE_HELP_TOPICS;
  protected readonly fieldHelp = EVIDENCE_REVIEW_FIELD_HELP;
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly reviewMarks = inject(ReviewMarksService);
  private readonly destroyRef = inject(DestroyRef);

  /** The attempt whose marks are shown. */
  readonly attemptId = input.required<string>();

  /** The facts highlighted in the list, offered as the cited ones. */
  readonly selectedFact = input<TimelineItem | null>(null);
  /** All authorized metadata matching the page filters, not only the rendered slice. */
  readonly candidates = input<readonly TimelineItem[]>([]);
  readonly eventMetadata = input<readonly TimelineItem[]>([]);
  readonly eventSelected = output<string>();
  readonly hasMoreCandidates = input(false);
  readonly candidatesLoading = input(false);
  readonly moreCandidates = output<void>();
  /** How many marks the attempt has once they load, for the count beside the tab. */
  readonly countChanged = output<number>();
  readonly pickerOpen = linkedSignal(() => {
    this.attemptId();
    return false;
  });
  readonly citationType = linkedSignal(() => {
    this.attemptId();
    return '';
  });
  readonly citationSearch = linkedSignal(() => {
    this.attemptId();
    return '';
  });
  readonly selectedOnly = linkedSignal(() => {
    this.attemptId();
    return false;
  });
  readonly filteredCandidates = computed(() => {
    const query = this.citationSearch().trim().toLocaleLowerCase(this.i18n.locale());
    const facts = this.selectedOnly() ? this.cited() : this.candidates();
    return facts.filter(
      fact =>
        fact.recordKind !== 'TUTOR_INTERACTION' &&
        (!this.citationType() || fact.type === this.citationType()) &&
        (!query || this.factSummary(fact).toLocaleLowerCase(this.i18n.locale()).includes(query)),
    );
  });
  readonly eventTypeOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('evidencePanel.review.marks.allEventTypes') },
    ...[
      ...new Set(
        [...this.candidates(), ...this.cited()]
          .filter(fact => fact.recordKind !== 'TUTOR_INTERACTION')
          .map(fact => fact.type),
      ),
    ].map(type => ({ value: type, label: evidenceEventText(this.i18n, type) })),
  ]);

  private readonly marksResource = this.reviewMarks.marks(computed(() => this.attemptId()));

  readonly marks = computed<readonly ReviewMark[]>(() =>
    this.marksResource.hasValue() ? (this.marksResource.value() ?? []) : [],
  );
  readonly loading = computed(() => this.marksResource.isLoading());
  readonly loadFailed = computed(() => Boolean(this.marksResource.error()));

  constructor() {
    effect(() => this.countChanged.emit(this.marks().length));
  }

  readonly motive = linkedSignal<ReviewMotive | ''>(() => {
    this.attemptId();
    return '';
  });
  readonly severity = linkedSignal<ReviewSeverity | ''>(() => {
    this.attemptId();
    return '';
  });
  readonly rationale = linkedSignal(() => {
    this.attemptId();
    return '';
  });
  readonly cited = linkedSignal<readonly TimelineItem[]>(() => {
    this.attemptId();
    return [];
  });
  readonly submitting = signal(false);
  /** The mark waiting for its discard confirmation, or null. */
  readonly discardMark = signal<ReviewMark | null>(null);
  readonly failed = signal(false);
  /** Set by the first press of "Mark and affirm": from then on the fields say what is missing. */
  readonly attempted = linkedSignal(() => {
    this.attemptId();
    return false;
  });
  readonly motiveError = computed(() =>
    this.fieldError(this.motive() === '', 'evidencePanel.review.marks.fieldErrors.motive'),
  );
  readonly severityError = computed(() =>
    this.fieldError(this.severity() === '', 'evidencePanel.review.marks.fieldErrors.severity'),
  );
  readonly rationaleError = computed(() => {
    const length = this.rationale().trim().length;
    return this.fieldError(
      length < 20 || length > 2000,
      'evidencePanel.review.marks.fieldErrors.rationale',
    );
  });
  readonly citationsError = computed(() =>
    this.fieldError(
      this.severity() !== '' && this.severity() !== 'OBSERVATION' && this.cited().length < 2,
      'evidencePanel.review.marks.fieldErrors.citations',
    ),
  );

  readonly canSubmit = computed(
    () =>
      this.motive() !== '' &&
      this.severity() !== '' &&
      this.rationale().trim().length >= 20 &&
      this.rationale().trim().length <= 2000 &&
      (this.severity() === 'OBSERVATION' || this.cited().length >= 2) &&
      !this.submitting(),
  );

  readonly motiveOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return REVIEW_MOTIVES.map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.review.motive.${value}`),
    }));
  });

  readonly severityOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return REVIEW_SEVERITIES.map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.review.severity.${value}`),
    }));
  });

  togglePicker(): void {
    if (!this.pickerOpen()) this.citationType.set(this.selectedFact()?.type ?? '');
    this.pickerOpen.update(open => !open);
  }

  isCited(eventId: string): boolean {
    return this.cited().some(fact => fact.eventId === eventId);
  }

  toggleFact(fact: TimelineItem, checked: boolean): void {
    if (this.submitting()) return;
    if (!checked) {
      this.removeFact(fact.eventId);
      return;
    }
    if (
      this.isCited(fact.eventId) ||
      this.cited().length >= 100 ||
      !this.candidates().some(
        candidate =>
          candidate.eventId === fact.eventId && candidate.recordKind !== 'TUTOR_INTERACTION',
      )
    )
      return;
    this.cited.update(values => [...values, fact]);
  }

  factSummary(fact: TimelineItem): string {
    const name = this.factLabel(fact);
    return fact.preview?.subject ? `${name} · ${fact.preview.subject}` : name;
  }

  setMotive(value: string): void {
    this.motive.set(REVIEW_MOTIVES.find(motive => motive === value) ?? '');
  }

  setSeverity(value: string): void {
    this.severity.set(REVIEW_SEVERITIES.find(severity => severity === value) ?? '');
  }

  factLabel(fact: TimelineItem): string {
    return evidenceEventText(this.i18n, fact.type, 'name');
  }

  removeFact(eventId: string): void {
    this.cited.update(values => values.filter(value => value.eventId !== eventId));
  }

  reload(): void {
    this.marksResource.reload();
  }

  private fieldError(invalid: boolean, key: string): string {
    this.i18n.lang();
    return this.attempted() && invalid ? this.i18n.t(key) : '';
  }

  /** Writes and affirms the mark, then reloads the list. */
  submit(): void {
    const attemptId = this.attemptId();
    const motive = this.motive();
    const severity = this.severity();
    if (this.submitting()) return;
    if (!this.canSubmit() || attemptId === '' || motive === '' || severity === '') {
      this.attempted.set(true);
      return;
    }
    this.submitting.set(true);
    this.failed.set(false);
    // ownError: the "could not save the mark" callout is the one message of a failure.
    this.reviewMarks
      .create(
        attemptId,
        {
          motive,
          severity,
          rationale: this.rationale().trim(),
          evidenceEventIds: this.cited().map(fact => fact.eventId),
          confirm: true,
        },
        true,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.rationale.set('');
          this.cited.set([]);
          this.marksResource.reload();
        },
        error: () => {
          this.submitting.set(false);
          this.failed.set(true);
        },
      });
  }

  /**
   * Moves one mark through the documented states.
   * @param mark the mark
   * @param state the target state
   */
  move(mark: ReviewMark, state: ReviewState): void {
    if (this.submitting()) return;
    this.submitting.set(true);
    this.failed.set(false);
    this.reviewMarks
      .changeState(this.attemptId(), mark.markId, state)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.marksResource.reload();
        },
        error: () => {
          this.submitting.set(false);
          this.failed.set(true);
        },
      });
  }

  canConfirm(state: string): boolean {
    return state === 'OPEN' || state === 'APPEALED';
  }

  confirmDiscard(): void {
    const mark = this.discardMark();
    this.discardMark.set(null);
    if (mark) this.move(mark, 'DISMISSED');
  }

  canDiscard(state: string): boolean {
    return state !== 'DISMISSED';
  }

  toneOf(severity: string): 'neutral' | 'gold' | 'danger' {
    if (severity === 'SERIOUS') {
      return 'danger';
    }
    return severity === 'SUSPICION' ? 'gold' : 'neutral';
  }

  studentVisible(state: string): boolean {
    return state === 'CONFIRMED' || state === 'APPEALED';
  }

  stateTone(state: string): 'neutral' | 'primary' | 'gold' {
    if (state === 'CONFIRMED') return 'primary';
    return state === 'APPEALED' ? 'gold' : 'neutral';
  }

  severityLabel(severity: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.review.severity.${severity}`);
  }

  motiveLabel(motive: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.review.motive.${motive}`);
  }

  stateLabel(state: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.review.state.${state}`);
  }

  timestamp(value: string | null): string {
    return value ? formatEvidenceTimestamp(value, this.regionalFormat) : '';
  }
}
