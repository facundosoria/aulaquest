import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericAvatar, GenericBadge, GenericTitle } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { StatusFamily, StatusView, statusView } from '../../../../../../core/ui/status/status-tone';
import { EVIDENCE_HELP_TOPICS } from '../../help-topics';
import { EvidenceFlag, EvidenceSummary } from '../../evidence-panel.models';
import { evidenceValueText } from '../../evidence-catalog';
import { EvidenceTelemetryRange } from '../../data-access/evidence-telemetry.models';

/** Session states mapped to the shared status families; an unknown state reads as idle. */
const SESSION_FAMILIES: Readonly<Record<string, StatusFamily>> = {
  ACTIVE: 'running',
  ENDED: 'done',
  EXPIRED: 'attention',
  REVOKED: 'failed',
};

/** Who is reviewed and when: the identity line of the process screen. Charts own the aggregates. */
@Component({
  selector: 'app-evidence-summary-header',
  imports: [GenericAvatar, GenericBadge, GenericTitle, HelpHintComponent, TPipe],
  template: `
    <section class="summary" [attr.aria-label]="'evidencePanel.summary.ariaLabel' | t">
      <div class="summary__identity">
        @if (!embedded()) {
          <div class="summary__title-row">
            <generic-title [level]="1">{{ 'evidencePanel.summary.title' | t }}</generic-title>
            <app-help-hint [topic]="help.capture" />
          </div>
          <span class="summary__palette" aria-hidden="true"></span>
        }
        <div class="summary__meta">
          @if (attemptLabel()) {
            <span class="summary__attempt">{{ attemptLabel() }}</span>
          }
          <ul
            class="summary__sessions"
            [attr.aria-label]="'evidencePanel.summary.sessions.title' | t"
          >
            @for (session of visibleSessions(); track session.sessionId) {
              <li class="summary__session">
                @let view = sessionView(session.state);
                <generic-badge [tone]="view.tone" [appearance]="view.appearance" size="sm">
                  @if (visibleSessions().length > 1) {
                    {{
                      'evidencePanel.summary.sessionNumber'
                        | t: { number: sessionNumber(session.sessionId) }
                    }}
                    ·
                  }
                  {{ valueText('session', session.state) }}
                </generic-badge>
                @if (sessionDevices()[session.sessionId]; as device) {
                  <span class="summary__device">{{ device }}</span>
                }
              </li>
            } @empty {
              <li>{{ 'evidencePanel.summary.sessions.empty' | t }}</li>
            }
          </ul>
        </div>
      </div>
      @if (!embedded()) {
        <div class="summary__student">
          <generic-avatar [name]="studentLabel()" size="md" />
          <p class="summary__student-text">
            <strong>{{ studentLabel() }}</strong>
            @if (windowLabel()) {
              <span>{{ windowLabel() }}</span>
            }
          </p>
        </div>
      }
    </section>
  `,
  styles: `
    .summary {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-4) var(--space-6);
    }
    .summary__identity {
      display: grid;
      gap: var(--space-2);
      min-width: 0;
    }
    .summary__title-row {
      display: flex;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }
    .summary__title-row generic-title {
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .summary__title-row app-help-hint {
      flex-shrink: 0;
    }
    /* The screen palette (declared by the evidence page) as the title's underline. */
    .summary__palette {
      display: block;
      width: 4.5rem;
      height: 4px;
      border-radius: var(--radius-pill);
      background: linear-gradient(
        90deg,
        var(--evidence-sky) 0 25%,
        var(--evidence-pink) 25% 50%,
        var(--evidence-lime) 50% 75%,
        var(--evidence-orange) 75% 100%
      );
    }
    .summary__meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2) var(--space-3);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .summary__sessions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .summary__session {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
    }
    .summary__device {
      overflow-wrap: anywhere;
    }
    .summary__student {
      display: flex;
      align-items: center;
      gap: var(--space-3);
      min-width: 0;
    }
    .summary__student-text {
      display: grid;
      gap: var(--space-1);
      margin: 0;
      min-width: 0;
    }
    .summary__student-text strong {
      color: var(--tpi-text);
      font-size: var(--fs-ui);
      overflow-wrap: anywhere;
    }
    .summary__student-text span {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      font-variant-numeric: tabular-nums;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceSummaryHeaderComponent {
  protected readonly help = EVIDENCE_HELP_TOPICS;
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  readonly summary = input.required<EvidenceSummary>();
  readonly timeRange = input<EvidenceTelemetryRange | null>(null);
  readonly visibleSessions = computed(() => {
    const range = this.timeRange();
    return this.summary().sessions.filter(
      session =>
        !range ||
        (Date.parse(session.startedAt) < Date.parse(range.toTs) &&
          (!session.endedAt || Date.parse(session.endedAt) >= Date.parse(range.fromTs))),
    );
  });
  /** Supplied only by an authorized identity read; never inferred from the viewer. */
  readonly studentName = input<string | null>(null);
  /** Inside the teacher review, whose header already names the attempt and the student. */
  readonly embedded = input(false);
  /** Human-readable device metadata, when an authorized session read provides it. */
  readonly sessionDevices = input<Readonly<Record<string, string>>>({});
  /** The challenge and attempt this evidence belongs to, when the grades named them. */
  readonly attemptLabel = input('');
  readonly flagClicked = output<EvidenceFlag>();

  readonly studentLabel = computed(() => {
    this.i18n.lang();
    const name = this.studentName()?.trim() ?? '';
    return name.length > 0 ? name : this.i18n.t('evidencePanel.summary.studentUnavailable');
  });

  /** The day and the hours the sessions span, e.g. "19 oct 2026, 20:12–20:43". */
  readonly windowLabel = computed(() => {
    this.i18n.lang();
    const sessions = this.summary().sessions;
    const starts = sessions.map(session => Date.parse(session.startedAt)).filter(Number.isFinite);
    if (!starts.length) return '';
    const start = Math.min(...starts);
    const startLabel = this.regionalFormat.dateTime(start);
    if (sessions.some(session => session.state === 'ACTIVE')) {
      return `${startLabel} · ${this.i18n.t('evidencePanel.summary.ongoing')}`;
    }
    const ends = sessions.map(session => Date.parse(session.endedAt ?? '')).filter(Number.isFinite);
    return ends.length
      ? `${startLabel} – ${this.regionalFormat.dateTime(Math.max(start, ...ends))}`
      : startLabel;
  });

  sessionNumber(id: string): number {
    return this.summary().sessions.findIndex(session => session.sessionId === id) + 1;
  }

  sessionView(state: string): StatusView {
    return statusView(SESSION_FAMILIES[state] ?? 'idle');
  }

  valueText(family: string, code: string): string {
    return evidenceValueText(this.i18n, family, code);
  }
}
