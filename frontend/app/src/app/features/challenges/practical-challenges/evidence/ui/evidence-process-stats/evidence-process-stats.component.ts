import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  viewChildren,
} from '@angular/core';

import { GenericIconName, GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import {
  EvidenceMomentCategoryFilter,
  EvidenceProcessStats,
} from '../../data-access/evidence-moments.models';

const I18N = 'evidencePanel.explorer.stats';
const SESSION_I18N = 'evidencePanel.process.stats.duration';

/** One pressable figure of the reading strip. */
interface StatCard {
  readonly key: 'session' | 'away' | 'ai' | 'code' | 'runs';
  /** The category the card filters the explorer by; `all` for the session card. */
  readonly category: EvidenceMomentCategoryFilter;
  readonly icon: GenericIconName;
  readonly label: string;
  readonly value: string;
  readonly of: string;
  readonly hint: string;
}

/**
 * The reading strip of the process explorer: five figures that read the attempt at a glance.
 * Pressing a figure filters the explorer by its category; pressing the active one clears it.
 */
@Component({
  selector: 'app-evidence-process-stats',
  imports: [GenericStat, TPipe],
  templateUrl: './evidence-process-stats.component.html',
  styleUrl: './evidence-process-stats.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceProcessStatsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The figures to show. */
  readonly stats = input.required<EvidenceProcessStats>();
  /** The category the explorer is filtered by; its figure shows as pressed. */
  readonly activeCategory = input<EvidenceMomentCategoryFilter>('all');
  /** The category the person chose by pressing a figure; `all` clears the filter. */
  readonly categorySelected = output<EvidenceMomentCategoryFilter>();

  private readonly statRefs = viewChildren(GenericStat);

  protected readonly cards = computed<readonly StatCard[]>(() => {
    this.i18n.lang();
    const s = this.stats();
    return [
      this.sessionCard(s),
      this.awayCard(s),
      this.aiCard(s),
      this.codeCard(s),
      this.runsCard(s),
    ];
  });

  /** Whether the card shows as pressed: the session card never does (it only clears). */
  protected isPressed(card: StatCard): boolean {
    return card.category !== 'all' && this.activeCategory() === card.category;
  }

  /**
   * Handles the toggle of one card. The session card clears the filter and stays unpressed.
   * @param card the card that was toggled
   * @param index its position in the strip
   * @param pressed the new pressed state the kit reports
   */
  protected onPressedChange(card: StatCard, index: number, pressed: boolean): void {
    if (card.category === 'all') {
      if (pressed) {
        this.categorySelected.emit('all');
        this.statRefs()[index]?.pressed.set(false);
      }
      return;
    }
    this.categorySelected.emit(pressed ? card.category : 'all');
  }

  private sessionCard(s: EvidenceProcessStats): StatCard {
    const sessions = s.sessionOngoing
      ? this.i18n.t(`${SESSION_I18N}.ongoing`)
      : s.sessionCount === 1
        ? this.i18n.t(`${SESSION_I18N}.sessionsOne`)
        : this.i18n.t(`${SESSION_I18N}.sessionsMany`, { count: s.sessionCount });
    const hasRange = s.firstStartMs !== null && s.lastEndMs !== null;
    return {
      key: 'session',
      category: 'all',
      icon: 'clock',
      label: this.i18n.t(`${SESSION_I18N}.label`),
      value: this.duration(s.sessionMs),
      of: '',
      hint: hasRange
        ? this.i18n.t(`${I18N}.session.hint`, {
            from: this.format.time(s.firstStartMs),
            to: this.format.time(s.lastEndMs),
            sessions,
          })
        : sessions,
    };
  }

  private awayCard(s: EvidenceProcessStats): StatCard {
    return {
      key: 'away',
      category: 'focus',
      icon: 'logout',
      label: this.i18n.t(`${I18N}.away.label`),
      value: this.duration(s.awayMs),
      of: this.plural(`${I18N}.away.of`, s.awayCount),
      hint:
        s.sessionMs > 0
          ? this.i18n.t(`${I18N}.away.hint`, {
              percent: this.format.number(Math.round((s.awayMs / s.sessionMs) * 100)),
            })
          : '',
    };
  }

  private aiCard(s: EvidenceProcessStats): StatCard {
    const parts: string[] = [];
    if (s.aiRequests > 0) {
      if (s.aiSteps !== null) parts.push(this.plural(`${I18N}.ai.steps`, s.aiSteps));
      if (s.aiFailedTurns > 0) parts.push(this.plural(`${I18N}.ai.failed`, s.aiFailedTurns));
    }
    return {
      key: 'ai',
      category: 'ai',
      icon: 'bot',
      label: this.i18n.t(`${I18N}.ai.label`),
      value: this.format.number(s.aiRequests),
      of: this.plural(`${I18N}.ai.of`, s.aiRequests),
      hint: parts.join(' · '),
    };
  }

  private codeCard(s: EvidenceProcessStats): StatCard {
    const label = this.i18n.t(`${I18N}.code.label`);
    if (s.submittedAddedLines === null || s.submittedRemovedLines === null) {
      return {
        key: 'code',
        category: 'files',
        icon: 'folder',
        label,
        value: this.i18n.t(`${I18N}.code.none`),
        of: '',
        hint: '',
      };
    }
    const parts = [this.plural(`${I18N}.code.accepted`, s.acceptedAgentEdits)];
    if (s.humanLines !== null) parts.push(this.plural(`${I18N}.code.ownLines`, s.humanLines));
    return {
      key: 'code',
      category: 'files',
      icon: 'folder',
      label,
      value: `+${this.format.number(s.submittedAddedLines)} −${this.format.number(s.submittedRemovedLines)}`,
      of: '',
      hint: parts.join(' · '),
    };
  }

  private runsCard(s: EvidenceProcessStats): StatCard {
    const parts: string[] = [];
    if (s.runsByAgent > 0) parts.push(this.plural(`${I18N}.runs.byAgent`, s.runsByAgent));
    if (s.buildRuns > 0) parts.push(this.plural(`${I18N}.runs.build`, s.buildRuns));
    if (s.testRuns > 0) parts.push(this.i18n.t(`${I18N}.runs.test`, { count: s.testRuns }));
    if (s.serverRuns > 0) parts.push(this.i18n.t(`${I18N}.runs.server`, { count: s.serverRuns }));
    return {
      key: 'runs',
      category: 'terminal',
      icon: 'terminal',
      label: this.i18n.t(`${I18N}.runs.label`),
      value: this.format.number(s.runs),
      of: '',
      hint: parts.join(' · '),
    };
  }

  /** `<key>One` for 1, `<key>Many` otherwise, with `{{ count }}`. */
  private plural(key: string, count: number): string {
    return this.i18n.t(count === 1 ? `${key}One` : `${key}Many`, {
      count: this.format.number(count),
    });
  }

  /** A span as hours and minutes, minutes and seconds, or seconds; reuses the page's texts. */
  private duration(ms: number): string {
    const seconds = Math.max(0, Math.round(ms / 1000));
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    const unit = hours > 0 ? 'hours' : minutes > 0 ? 'minutes' : 'seconds';
    return this.i18n.t(`${SESSION_I18N}.${unit}`, { hours, minutes, seconds: seconds % 60 });
  }
}
