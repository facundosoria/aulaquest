import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericInput, GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  ASSISTANT_TOKEN_CAP_LEVELS,
  ASSISTANT_TOKEN_CAP_MAX,
  ASSISTANT_TOKEN_CAP_MIN,
  AssistantTokenCapIssue,
  AssistantTokenCapLevel,
  AssistantTokenCaps,
  AssistantTokenCapsDraft,
  AssistantTokenCapsRequest,
  capIssueOf,
  capsDraftOf,
  capsRequestOf,
} from '../../data-access/assistant-token-caps.models';

const ISSUE_KEYS: Record<AssistantTokenCapIssue, string> = {
  'not-integer': 'assistantTokenCaps.errors.notInteger',
  'too-small': 'assistantTokenCaps.errors.tooSmall',
  'too-large': 'assistantTokenCaps.errors.tooLarge',
};

/**
 * Token limit of the AI assistant per assistance level, set by the teacher on the challenge. Each
 * field is a whole number of tokens or empty (no cap). Presentational: the page reads and saves.
 */
@Component({
  selector: 'app-assistant-token-caps-section',
  imports: [GenericButton, GenericCallout, GenericInput, GenericSkeleton, TPipe],
  template: `
    <section class="caps" [attr.aria-busy]="loading()" aria-labelledby="assistant-token-caps-title">
      <header class="heading">
        <h2 id="assistant-token-caps-title">{{ 'assistantTokenCaps.title' | t }}</h2>
        <p class="intro">{{ 'assistantTokenCaps.intro' | t }}</p>
      </header>

      @if (loading()) {
        <generic-skeleton variant="card" [lines]="3" />
      } @else if (loadFailed() && loadStatus() === 403) {
        <generic-callout
          class="load-forbidden"
          tone="warning"
          [title]="'assistantTokenCaps.errors.loadForbidden' | t"
        >
          <p>{{ 'assistantTokenCaps.errors.loadForbiddenBody' | t }}</p>
        </generic-callout>
      } @else if (loadFailed() && loadStatus() === 404) {
        <generic-callout
          class="load-not-found"
          tone="warning"
          [title]="'assistantTokenCaps.errors.loadNotFound' | t"
        >
          <p>{{ 'assistantTokenCaps.errors.loadNotFoundBody' | t }}</p>
        </generic-callout>
      } @else if (loadFailed()) {
        <generic-callout tone="danger" [title]="'assistantTokenCaps.errors.load' | t">
          <p>{{ 'assistantTokenCaps.errors.loadBody' | t }}</p>
          <generic-button action variant="secondary" size="sm" (click)="retry.emit()">
            {{ 'assistantTokenCaps.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else {
        <generic-callout
          tone="info"
          density="compact"
          [title]="'assistantTokenCaps.socraticNotice' | t"
        />
        <generic-callout
          class="context-note"
          tone="info"
          density="compact"
          [title]="'assistantTokenCaps.contextNote' | t"
        />

        <form class="fields" novalidate (submit)="submit($event)">
          @for (level of levels; track level) {
            <generic-input
              type="number"
              inputmode="numeric"
              [label]="labelKeys[level] | t"
              [hint]="'assistantTokenCaps.hint' | t"
              [placeholder]="'assistantTokenCaps.placeholder' | t"
              [unit]="'assistantTokenCaps.unit' | t"
              [value]="draft()[level]"
              [min]="min"
              [max]="max"
              [step]="1"
              [disabled]="saving()"
              [error]="messageFor(level)"
              (valueChange)="change(level, $event)"
            />
          }

          <div class="actions">
            <generic-button type="submit" variant="primary" [disabled]="!canSave()">
              {{ (saving() ? 'assistantTokenCaps.saving' : 'assistantTokenCaps.save') | t }}
            </generic-button>
          </div>
        </form>
      }
    </section>
  `,
  styleUrl: './assistant-token-caps-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AssistantTokenCapsSectionComponent {
  /** Stored caps, once loaded. */
  readonly caps = input<AssistantTokenCaps | undefined>();
  readonly loading = input(false);
  readonly loadFailed = input(false);
  /** HTTP status of the failed read (403 and 404 get their own message, no retry); null otherwise. */
  readonly loadStatus = input<number | null>(null);
  readonly saving = input(false);

  /** The teacher asked to save these three values. */
  readonly saveCaps = output<AssistantTokenCapsRequest>();
  /** The teacher asked to read the caps again. */
  readonly retry = output<void>();

  protected readonly levels = ASSISTANT_TOKEN_CAP_LEVELS;
  protected readonly min = ASSISTANT_TOKEN_CAP_MIN;
  protected readonly max = ASSISTANT_TOKEN_CAP_MAX;
  private readonly i18n = inject(I18nPort);
  protected readonly labelKeys: Record<AssistantTokenCapLevel, string> = {
    socraticTutor: 'assistantTokenCaps.levels.socraticTutor',
    assisted: 'assistantTokenCaps.levels.assisted',
    agent: 'assistantTokenCaps.levels.agent',
  };

  /** Text of the fields; it restarts from the stored caps whenever they change. */
  protected readonly draft = linkedSignal<AssistantTokenCapsDraft>(() => capsDraftOf(this.caps()));

  private readonly issues = computed(() => {
    const draft = this.draft();
    return Object.fromEntries(
      ASSISTANT_TOKEN_CAP_LEVELS.map(level => [level, capIssueOf(draft[level])]),
    ) as Record<AssistantTokenCapLevel, AssistantTokenCapIssue | null>;
  });

  private readonly changed = computed(() => {
    const saved = capsDraftOf(this.caps());
    const draft = this.draft();
    return ASSISTANT_TOKEN_CAP_LEVELS.some(level => saved[level] !== draft[level].trim());
  });

  /** The teacher edited a cap and has not saved it yet. */
  readonly dirty = this.changed;

  /** Saving needs valid fields, a change and no save in flight. */
  readonly canSave = computed(
    () =>
      !this.saving() &&
      this.changed() &&
      ASSISTANT_TOKEN_CAP_LEVELS.every(level => this.issues()[level] === null),
  );

  protected change(level: AssistantTokenCapLevel, value: string): void {
    this.draft.update(current => ({ ...current, [level]: value }));
  }

  protected messageFor(level: AssistantTokenCapLevel): string {
    const issue = this.issues()[level];
    return issue ? this.i18n.t(ISSUE_KEYS[issue]) : '';
  }

  protected submit(event: Event): void {
    event.preventDefault();
    if (this.canSave()) this.saveCaps.emit(capsRequestOf(this.draft()));
  }
}
