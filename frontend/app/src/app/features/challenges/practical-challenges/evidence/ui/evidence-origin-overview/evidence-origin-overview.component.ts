import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { HttpGenericService } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { httpStatusOf } from '../../../../../../core/models/problem-details.model';
import { aiSpend } from '../../data-access/evidence-ai-spend';
import {
  AI_POLICIES,
  AiUsage,
  evidenceAiUsageEndpoint,
  evidenceAiUsageProfileEndpoint,
  hasAiActivity,
} from '../../data-access/evidence-ai-usage';
import { AiUsageProfile, isProfileAvailable } from '../../data-access/evidence-ai-usage-profile';
import { CodeProvenance, evidenceProvenanceEndpoint } from '../../data-access/evidence-integrity';
import { EvidenceAiProfileComponent } from '../evidence-ai-profile/evidence-ai-profile.component';
import { EvidenceInfoHintComponent } from '../evidence-info-hint/evidence-info-hint.component';
import { EvidenceProvenanceComponent } from '../evidence-provenance/evidence-provenance.component';

/**
 * The top of Origen y proceso: two panels side by side, the same height. The first is how the AI was used:
 * the policy, what it spent (messages, turns of the limit, steps and tokens), the patterns of use, what the
 * student asked and the feedback. The second is where the code came from: the key metrics, how the text
 * appeared, how the lines of the final code appeared and what became of the agent's changes. It reads the AI
 * usage, the usage profile and the provenance once each and hands them to the two panels. It describes
 * activity; it never says whether the student did anything wrong.
 */
@Component({
  selector: 'app-evidence-origin-overview',
  imports: [
    EvidenceAiProfileComponent,
    EvidenceInfoHintComponent,
    EvidenceProvenanceComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericSkeleton,
    GenericStat,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-card fill stack data-testid="ai-panel">
      <div class="panel">
        <header class="panel__head">
          <h3>{{ 'evidencePanel.aiUsage.title' | t }}</h3>
          <app-evidence-info-hint [text]="'evidencePanel.aiProfile.note' | t" />
          @if (usageData(); as value) {
            @if (value.aiPolicy) {
              <generic-badge tone="primary" size="sm" data-testid="ai-policy">
                {{ policyText(value.aiPolicy) }}
              </generic-badge>
            }
            @if (value.attemptMode) {
              <generic-badge tone="neutral" size="sm" data-testid="attempt-mode">
                {{ modeText(value.attemptMode) }}
              </generic-badge>
            }
          }
        </header>
        @if (usage.isLoading()) {
          <generic-skeleton variant="text" [lines]="4" />
        } @else if (usage.error()) {
          <generic-empty-state
            [title]="'evidencePanel.aiUsage.loadError.title' | t"
            [description]="'evidencePanel.aiUsage.loadError.description' | t"
          >
            <generic-button action variant="secondary" (click)="usage.reload()">
              {{ 'evidencePanel.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (!active()) {
          <generic-empty-state
            [title]="'evidencePanel.aiUsage.empty.title' | t"
            [description]="'evidencePanel.aiUsage.empty.description' | t"
          />
        } @else {
          @if (spend(); as used) {
            <section class="stats" [attr.aria-label]="'evidencePanel.aiUsage.stats.label' | t">
              <generic-stat
                class="stat stat--sky"
                icon="chat"
                data-testid="ai-messages"
                [label]="'evidencePanel.aiUsage.stats.messages' | t"
                [value]="totalMessages()"
                [hint]="messagesHint()"
              />
              @if (used.turnsUsed !== null) {
                <generic-stat
                  class="stat stat--lime"
                  icon="bot"
                  data-testid="ai-budget-turns"
                  [label]="'evidencePanel.aiUsage.stats.budgetTurns' | t"
                  [value]="used.turnsUsed"
                  [of]="turnsAllowed(used.turnsMax)"
                  [bar]="used.turnsPercent"
                />
              }
              <generic-stat
                class="stat stat--pink"
                icon="terminal"
                data-testid="ai-steps"
                [label]="'evidencePanel.aiUsage.stats.steps' | t"
                [value]="used.steps"
              />
              <generic-stat
                class="stat stat--orange"
                icon="numeric"
                data-testid="ai-tokens"
                [label]="'evidencePanel.aiUsage.stats.tokens' | t"
                [value]="number(used.tokens)"
                [hint]="tokensHint()"
              />
            </section>
          }
          @if (profileFailed()) {
            <generic-callout tone="warning" data-testid="ai-profile-error">
              {{ 'evidencePanel.aiProfile.loadError' | t }}
              <generic-button action variant="secondary" size="sm" (click)="profile.reload()">
                {{ 'evidencePanel.retry' | t }}
              </generic-button>
            </generic-callout>
          } @else if (profileData(); as read) {
            <app-evidence-ai-profile data-testid="ai-profile" [profile]="read" part="usage" />
          }
          @if ((usageData()?.policyDenials ?? 0) > 0) {
            <generic-callout tone="warning">
              {{ 'evidencePanel.aiUsage.denials' | t: { count: usageData()?.policyDenials ?? 0 } }}
            </generic-callout>
          }
        }
      </div>
    </generic-card>

    <generic-card fill stack data-testid="origin-panel">
      <div class="panel">
        <header class="panel__head">
          <h3>{{ 'evidencePanel.integrity.provenance.title' | t }}</h3>
          <app-evidence-info-hint [text]="originHint()" />
        </header>
        @if (provenance.isLoading()) {
          <generic-skeleton variant="text" [lines]="4" />
        } @else {
          @if (provenance.error()) {
            <generic-empty-state
              [title]="'evidencePanel.integrity.loadError.title' | t"
              [description]="'evidencePanel.integrity.loadError.description' | t"
            >
              <generic-button action variant="secondary" (click)="provenance.reload()">
                {{ 'evidencePanel.retry' | t }}
              </generic-button>
            </generic-empty-state>
          }
          @if (profileData(); as read) {
            <app-evidence-ai-profile [profile]="read" part="origin" />
          }
          @if (!provenance.error()) {
            <app-evidence-provenance
              [provenance]="provenanceData() ?? null"
              [lines]="usageData()?.codeOriginBreakdown"
            />
          }
        }
      </div>
    </generic-card>
  `,
  styles: `
    /* Two panels side by side when they fit, stretched to the taller one; one under the other otherwise. */
    :host {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 30rem), 1fr));
      gap: var(--space-4);
      align-items: stretch;
      min-width: 0;
    }
    .panel {
      display: grid;
      align-content: start;
      gap: var(--space-4);
      min-width: 0;
    }
    .panel__head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .panel__head h3 {
      margin: 0;
    }
    .stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(11rem, 100%), 1fr));
      gap: var(--space-3);
    }
    /* Each figure framed and tinted in a color of the process screen, as in its summary band. */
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
export class EvidenceOriginOverviewComponent {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** The attempt whose AI use and code origin are read. */
  readonly attemptId = input.required<string>();

  readonly usage = this.http.resource<AiUsage>(() => ({
    url: evidenceAiUsageEndpoint(this.attemptId()),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  }));

  readonly provenance = this.http.resource<CodeProvenance>(() => ({
    url: evidenceProvenanceEndpoint(this.attemptId()),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  }));

  readonly usageData = computed(() =>
    this.usage.status() === 'error' ? undefined : this.usage.value(),
  );
  readonly active = computed(() => hasAiActivity(this.usageData()));

  /** The profile is only asked for once the attempt shows AI activity. */
  readonly profile = this.http.resource<AiUsageProfile>(() =>
    this.active()
      ? {
          url: evidenceAiUsageProfileEndpoint(this.attemptId()),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined,
  );

  /** A missing profile (404) is not a failure: its parts are simply not shown. */
  readonly profileFailed = computed(() => {
    const error = this.profile.error();
    return !!error && httpStatusOf(error) !== 404;
  });
  readonly profileData = computed(() => {
    if (this.profile.status() === 'error') return undefined;
    const value = this.profile.value();
    return isProfileAvailable(value) ? value : undefined;
  });

  readonly provenanceData = computed(() =>
    this.provenance.status() === 'error' ? undefined : this.provenance.value(),
  );

  /** Tokens, steps and turns against the limit; null without AI activity. */
  readonly spend = computed(() => aiSpend(this.usageData()));

  readonly totalMessages = computed(() => {
    const profiles = this.usageData()?.messagesByProfile;
    return (profiles?.tutor ?? 0) + (profiles?.ask ?? 0) + (profiles?.agent ?? 0);
  });

  readonly messagesHint = computed(() => {
    this.i18n.lang();
    const profiles = this.usageData()?.messagesByProfile;
    return this.i18n.t('evidencePanel.aiUsage.stats.messagesHint', {
      tutor: profiles?.tutor ?? 0,
      ask: profiles?.ask ?? 0,
      agent: profiles?.agent ?? 0,
    });
  });

  readonly tokensHint = computed(() => {
    this.i18n.lang();
    const value = this.usageData();
    return this.i18n.t('evidencePanel.aiUsage.stats.tokensHint', {
      prompt: this.number(value?.promptTokens ?? 0),
      completion: this.number(value?.completionTokens ?? 0),
    });
  });

  /** The estimate disclaimer and what each way of appearing means, for the "i" next to the title. */
  readonly originHint = computed(() => {
    this.i18n.lang();
    const meanings = (['typed', 'pasted', 'aiSimilar', 'unexplained', 'agentApplied'] as const).map(
      key =>
        `${this.i18n.t(`evidencePanel.integrity.provenance.origins.${key}.label`)}: ${this.i18n.t(`evidencePanel.integrity.provenance.origins.${key}.help`)}`,
    );
    return [
      `${this.i18n.t('evidencePanel.integrity.provenance.estimate')}: ${this.i18n.t('evidencePanel.integrity.provenance.note')}`,
      ...meanings,
    ].join(' ');
  });

  /** A count in the regional format of the user. */
  number(value: number): string {
    return this.regionalFormat.number(value);
  }

  /** The allowed part of the turns stat: the maximum, or empty when the turns are unlimited. */
  turnsAllowed(max: number | null | undefined): string {
    this.i18n.lang();
    return max === null || max === undefined
      ? ''
      : this.i18n.t('evidencePanel.aiUsage.stats.budgetOf', { max });
  }

  /** The policy in words; a value this screen does not know is shown as the backend sent it. */
  policyText(policy: string): string {
    this.i18n.lang();
    return (AI_POLICIES as readonly string[]).includes(policy)
      ? this.i18n.t(`evidencePanel.aiUsage.policy.${policy}`)
      : policy;
  }

  modeText(mode: string): string {
    this.i18n.lang();
    return mode === 'PRACTICE' || mode === 'ASSESSMENT'
      ? this.i18n.t(`evidencePanel.aiUsage.mode.${mode}`)
      : mode;
  }
}
