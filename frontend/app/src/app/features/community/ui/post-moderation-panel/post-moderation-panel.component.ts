import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericCombobox,
  GenericSearchField,
  GenericSectionCard,
  GenericSpinner,
  GenericTextarea,
  type CurrentButtonVariant,
  type GenericComboboxOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  MAX_MODERATION_REASON_LENGTH,
  type FeedItem,
  type ModerationSubmission,
  type PostModerationPanelAction,
} from '../../data-access/community.models';
import { reasonIsOptional } from '../../data-access/community.view';

export type { ModerationSubmission, PostModerationPanelAction };

/** Milliseconds the moderator stops typing before the search runs. */
export const DUPLICATE_SEARCH_DEBOUNCE_MS = 300;

/** Fewest characters worth searching for. */
export const DUPLICATE_SEARCH_MIN_LENGTH = 2;

/**
 * Inline panel of a moderation action on a question (close, reopen, lock, unlock, feature,
 * unfeature, mark as duplicate). The backend records the reason in the audit log: closing,
 * locking and marking a duplicate need one, while reopening, unlocking and featuring may go
 * without it («Sin motivo»). Marking a
 * duplicate adds a search over the questions of the cohort to pick the original. The panel
 * moves the focus to its first field when it opens and asks the host to close on Esc or
 * Cancel; the host runs the search and the action and decides where the focus goes next.
 */
@Component({
  selector: 'app-community-post-moderation-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericCombobox,
    GenericSearchField,
    GenericSectionCard,
    GenericSpinner,
    GenericTextarea,
    TPipe,
  ],
  template: `
    <generic-section-card
      [title]="titleKey() | t"
      [description]="bodyKey() | t"
      [headingLevel]="2"
      (keydown.escape)="onEscape($event)"
    >
      <div class="moderation-panel">
        @if (errorKey(); as key) {
          <generic-callout tone="danger" [live]="true">{{ key | t }}</generic-callout>
        }

        @if (isDuplicate()) {
          <generic-search-field
            [label]="'community.duplicate.searchLabel' | t"
            [placeholder]="'community.duplicate.searchPlaceholder' | t"
            [clearLabel]="'community.duplicate.searchClear' | t"
            [disabled]="submitting()"
            [(value)]="query"
          />

          <div class="moderation-panel-results" aria-live="polite">
            @if (searching()) {
              <generic-spinner size="sm" [label]="'community.duplicate.searching' | t" />
            } @else if (searchFailed()) {
              <generic-callout tone="danger" density="compact">
                {{ 'community.duplicate.searchError' | t }}
              </generic-callout>
            } @else if (!canSearch()) {
              <p class="moderation-panel-hint">{{ 'community.duplicate.searchHint' | t }}</p>
            } @else if (results().length === 0) {
              <p class="moderation-panel-hint">
                {{ 'community.duplicate.noResults' | t }}
              </p>
            }
          </div>

          @if (!searching() && !searchFailed() && results().length > 0) {
            <generic-combobox
              [label]="'community.duplicate.originalLabel' | t"
              [options]="options()"
              [disabled]="submitting()"
              [(value)]="selected"
            />
          }

          @if (originalError()) {
            <generic-callout tone="danger" density="compact">{{ originalError() }}</generic-callout>
          }
        }

        <generic-textarea
          [label]="'community.postModeration.reasonLabel' | t"
          [hint]="
            (reasonOptional()
              ? 'community.postModeration.reasonOptionalHint'
              : 'community.postModeration.reasonHint'
            ) | t
          "
          [required]="!reasonOptional()"
          [maxLength]="maxReasonLength"
          [showCount]="true"
          [rows]="3"
          [disabled]="submitting()"
          [error]="reasonError()"
          [(value)]="reason"
        />

        <div class="moderation-panel-actions">
          <button
            genericButton
            type="button"
            variant="ghost"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'community.postModeration.cancel' | t }}
          </button>
          <button
            genericButton
            type="button"
            [variant]="confirmVariant()"
            [disabled]="submitting()"
            (click)="confirm()"
          >
            {{ confirmKey() | t }}
          </button>
        </div>
      </div>
    </generic-section-card>
  `,
  styleUrl: './post-moderation-panel.component.css',
})
export class PostModerationPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Action the moderator is confirming. */
  readonly action = input.required<PostModerationPanelAction>();

  /** Whether the action is being sent. */
  readonly submitting = input(false);

  /** i18n key of a failure the backend answered, or `null` when there is none. */
  readonly errorKey = input<string | null>(null);

  /** Questions the last duplicate search found, without the one being marked. */
  readonly results = input<FeedItem[]>([]);

  /** Whether a duplicate search is running. */
  readonly searching = input(false);

  /** Whether the last duplicate search failed. */
  readonly searchFailed = input(false);

  /** The moderator typed; the query is already trimmed and debounced (`''` when cleared). */
  readonly searched = output<string>();

  /** The moderator confirmed; the host runs the action with what was written. */
  readonly confirmed = output<ModerationSubmission>();

  /** The moderator dismissed the panel (Cancel or Esc). */
  readonly cancelled = output<void>();

  protected readonly maxReasonLength = MAX_MODERATION_REASON_LENGTH;
  protected readonly query = signal('');
  protected readonly selected = signal('');
  protected readonly reason = signal('');

  /** Set on the first confirm; from then on the errors follow what is in the form. */
  private readonly attempted = signal(false);

  protected readonly isDuplicate = computed(() => this.action() === 'DUPLICATE');

  protected readonly titleKey = computed(() =>
    this.isDuplicate()
      ? 'community.duplicate.title'
      : `community.postModeration.title.${this.action()}`,
  );

  protected readonly bodyKey = computed(() =>
    this.isDuplicate()
      ? 'community.duplicate.subtitle'
      : `community.postModeration.body.${this.action()}`,
  );

  protected readonly confirmKey = computed(() => {
    if (!this.isDuplicate()) return `community.postModeration.confirm.${this.action()}`;
    return this.submitting() ? 'community.duplicate.submitting' : 'community.duplicate.submit';
  });

  protected readonly confirmVariant = computed<CurrentButtonVariant>(() =>
    this.action() === 'LOCK' ? 'danger' : 'primary',
  );

  /** Whether the query is long enough for the host to have searched. */
  protected readonly canSearch = computed(
    () => this.query().trim().length >= DUPLICATE_SEARCH_MIN_LENGTH,
  );

  /** The results as combobox options; the first one is the prompt, which picks nothing. */
  protected readonly options = computed<GenericComboboxOption[]>(() => [
    { value: '', label: this.message('community.duplicate.originalPlaceholder') },
    ...this.results().map(item => ({ value: item.id, label: item.title })),
  ]);

  protected readonly originalError = computed(() =>
    this.isDuplicate() && this.attempted() && !this.selected()
      ? this.message('community.duplicate.originalRequired')
      : '',
  );

  /** Reopening, unlocking and featuring go without a reason; closing, locking and duplicates need one. */
  protected readonly reasonOptional = computed(() => reasonIsOptional(this.action()));

  protected readonly reasonError = computed(() =>
    this.attempted() && !this.reasonOptional() && !this.reason().trim()
      ? this.message('community.postModeration.reasonRequired')
      : '',
  );

  constructor() {
    // Typing restarts the timer, so only the pause after the last key reaches the host.
    let lastEmitted = '';
    effect(onCleanup => {
      if (!this.isDuplicate()) return;
      const text = this.query().trim();
      const query = text.length >= DUPLICATE_SEARCH_MIN_LENGTH ? text : '';
      const timer = setTimeout(() => {
        if (query === lastEmitted) return;
        lastEmitted = query;
        this.searched.emit(query);
      }, DUPLICATE_SEARCH_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });
    // The host keeps this instance when the moderator picks another action, so a new action
    // starts from an empty form and takes the focus.
    effect(() => {
      this.action();
      untracked(() => {
        this.reset();
        this.focusFirstField();
      });
    });
    // A pick that no longer appears in the results (new search) is not a pick.
    effect(() => {
      const ids = this.results().map(item => item.id);
      const current = untracked(() => this.selected());
      if (current && !ids.includes(current)) untracked(() => this.selected.set(''));
    });
  }

  /** Validates the form and hands it to the host. */
  protected confirm(): void {
    this.attempted.set(true);
    if (this.reasonError() || this.originalError()) return;
    const reason = this.reason().trim();
    this.confirmed.emit(
      this.isDuplicate() ? { reason, canonicalPostId: this.selected() } : { reason },
    );
  }

  /** Esc dismisses the panel, unless the combobox used it to close its own list. */
  protected onEscape(event: Event): void {
    if (event.defaultPrevented || this.submitting()) return;
    this.cancelled.emit();
  }

  private reset(): void {
    this.attempted.set(false);
    this.query.set('');
    this.selected.set('');
    this.reason.set('');
  }

  /** Puts the focus on the search box of a duplicate, or on the reason of any other action. */
  private focusFirstField(): void {
    afterNextRender(
      () => {
        this.host.nativeElement
          .querySelector<HTMLElement>(this.isDuplicate() ? 'input' : 'textarea')
          ?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Translates with the active language as the reactivity anchor of the computed. */
  private message(key: string): string {
    this.i18n.lang();
    return this.i18n.t(key);
  }
}
