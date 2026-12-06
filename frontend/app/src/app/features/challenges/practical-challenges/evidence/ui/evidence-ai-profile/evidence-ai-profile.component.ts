import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericStat, type GenericIconName } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  changeParts,
  intentParts,
  type MetricState,
  profileMetrics,
} from '../../data-access/evidence-ai-profile-view';
import {
  AiProfileFeedback,
  AiUsageProfile,
  feedbackOfKind,
  feedbackParams,
} from '../../data-access/evidence-ai-usage-profile';
import { EvidenceAiBreakdownComponent } from '../evidence-ai-breakdown/evidence-ai-breakdown.component';

/** Icon and tint of each key metric, framed as the figures of the AI use beside it. */
const TILE_LOOK: Readonly<
  Record<string, { readonly icon: GenericIconName; readonly tint: string }>
> = {
  ownCode: { icon: 'user', tint: 'sky' },
  verified: { icon: 'check', tint: 'lime' },
  solution: { icon: 'key', tint: 'pink' },
  tried: { icon: 'clock', tint: 'orange' },
};

/** A key metric ready to paint: the figure, what it measures and how it reads. */
interface MetricTile {
  readonly key: string;
  readonly icon: GenericIconName;
  readonly tint: string;
  readonly label: string;
  readonly value: string;
  readonly hint: string;
  readonly state: MetricState;
}

/**
 * Which half of the profile to paint: how the AI was used (what the student asked and the
 * feedback) or what it left in the code (the key metrics and what became of the agent's changes).
 */
export type AiProfilePart = 'usage' | 'origin';

const DECIMALS = 10;

/**
 * One half of the usage profile of an attempt, for the professor. The profile is read once by the
 * overview of Origen y proceso and painted in its two panels: `usage` next to the AI spend, `origin` next
 * to where the code came from. It describes how the AI was used; it never grades.
 */
@Component({
  selector: 'app-evidence-ai-profile',
  imports: [EvidenceAiBreakdownComponent, GenericIcon, GenericStat, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The strengths and improvements columns are shared with the student's AI-use feedback.
  styleUrls: ['../../../../../../shared/ui/feedback-columns.css'],
  template: `
    @if (part() === 'usage') {
      <app-evidence-ai-breakdown
        data-testid="ai-intents"
        [heading]="'evidencePanel.aiProfile.breakdown.intents.title' | t"
        [parts]="intents()"
      />
      @if (strengths().length > 0 || improvements().length > 0) {
        <div class="feedback-columns">
          @if (strengths().length > 0) {
            <section class="feedback-column" data-testid="ai-strengths">
              <h5 class="feedback-heading">
                {{ 'evidencePanel.aiProfile.feedback.strengths' | t }}
              </h5>
              <ul role="list">
                @for (item of strengths(); track item.code) {
                  <li>
                    <generic-icon class="feedback-good" name="check" [size]="16" />
                    <span>{{ feedbackText(item) }}</span>
                  </li>
                }
              </ul>
            </section>
          }
          @if (improvements().length > 0) {
            <section class="feedback-column" data-testid="ai-improvements">
              <h5 class="feedback-heading">
                {{ 'evidencePanel.aiProfile.feedback.improvements' | t }}
              </h5>
              <ul role="list">
                @for (item of improvements(); track item.code) {
                  <li>
                    <generic-icon class="feedback-warn" name="alert" [size]="16" />
                    <span>{{ feedbackText(item) }}</span>
                  </li>
                }
              </ul>
            </section>
          }
        </div>
      }
    } @else {
      <section
        class="profile__block"
        [attr.aria-label]="'evidencePanel.aiProfile.metrics.title' | t"
      >
        <div class="metrics" data-testid="ai-metrics">
          @for (tile of tiles(); track tile.key) {
            <generic-stat
              [attr.data-metric]="tile.key"
              [attr.data-state]="tile.state"
              [class]="'stat stat--' + tile.tint"
              [icon]="tile.icon"
              [label]="tile.label"
              [value]="tile.value"
              [hint]="tile.hint"
            />
          }
        </div>
      </section>
      <app-evidence-ai-breakdown
        data-testid="ai-changes"
        [heading]="'evidencePanel.aiProfile.breakdown.changes.title' | t"
        [parts]="changes()"
      />
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-4);
      min-width: 0;
    }
    .metrics {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(11rem, 100%), 1fr));
      gap: var(--space-3);
    }
    /* Each figure framed and tinted as the figures of the AI use in the panel beside it. */
    .stat--sky {
      --stat-color: var(--evidence-sky);
    }
    .stat--pink {
      --stat-color: var(--evidence-pink);
    }
    .stat--lime {
      --stat-color: var(--evidence-lime);
    }
    .stat--orange {
      --stat-color: var(--evidence-orange);
    }
    .stat[class*='stat--'] {
      --border-subtle: color-mix(in srgb, var(--stat-color) 70%, var(--tpi-text));
      --bg-surface: color-mix(in srgb, var(--stat-color) 9%, var(--tpi-surface));
    }
  `,
})
export class EvidenceAiProfileComponent {
  private readonly i18n = inject(I18nPort);

  /** The usage profile of the attempt, already read and available. */
  readonly profile = input.required<AiUsageProfile>();
  /** The half of the profile to paint. */
  readonly part = input<AiProfilePart>('usage');

  readonly strengths = computed(() => feedbackOfKind(this.profile(), 'STRENGTH'));
  readonly improvements = computed(() => feedbackOfKind(this.profile(), 'IMPROVE'));

  readonly intents = computed(() => intentParts(this.profile().indicators));
  readonly changes = computed(() => changeParts(this.profile().indicators));

  /** The four key metrics, each one with the state it reads in. */
  readonly tiles = computed<MetricTile[]>(() => {
    this.i18n.lang();
    const metrics = profileMetrics(this.profile().indicators);
    const text = (key: string, params?: Record<string, number | string>): string =>
      this.i18n.t(`evidencePanel.aiProfile.metrics.${key}`, params);
    const tile = (key: string, value: string, hint: string, state: MetricState): MetricTile => ({
      key,
      icon: TILE_LOOK[key].icon,
      tint: TILE_LOOK[key].tint,
      label: text(`${key}.label`),
      value,
      hint: `${text(`states.${state}`)} · ${hint}`,
      state,
    });
    const percent = (value: number | null): string => (value === null ? '—' : `${value} %`);
    const minutes = metrics.tried.minutes;
    return [
      tile(
        'ownCode',
        percent(metrics.ownCode.percent),
        text('ownCode.hint'),
        metrics.ownCode.state,
      ),
      tile(
        'verified',
        percent(metrics.verified.percent),
        text('verified.hint'),
        metrics.verified.state,
      ),
      tile(
        'solution',
        metrics.solution.total === 0
          ? '—'
          : text('solution.value', {
              count: metrics.solution.count,
              total: metrics.solution.total,
            }),
        text('solution.hint'),
        metrics.solution.state,
      ),
      tile(
        'tried',
        minutes === null
          ? '—'
          : text('tried.value', { minutes: Math.round(minutes * DECIMALS) / DECIMALS }),
        text('tried.hint', { edits: metrics.tried.ownEdits, runs: metrics.tried.ownRuns }),
        metrics.tried.state,
      ),
    ];
  });

  /** The feedback in the professor's wording, with its params; an unknown code reads verbatim. */
  feedbackText(item: AiProfileFeedback): string {
    this.i18n.lang();
    const key = `evidencePanel.aiProfile.feedback.teacher.${item.code}`;
    return this.i18n.has(key) ? this.i18n.t(key, feedbackParams(item.params)) : item.code;
  }
}
