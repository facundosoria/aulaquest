import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericStat, type GenericIconName } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  AiUsageFeedback,
  AiUsageFeedbackItem,
  AiUsageFeedbackKind,
} from '../../data-access/ai-usage-feedback.models';

const MAX_PER_KIND = 3;
const PERCENT = 100;
const DECIMALS = 10;

/**
 * A figure of the attempt: icon, label key and value, and the kit tone of its number. What the
 * student spent of the AI (requests, turns) reads in `primary`; what it left in the code (own code,
 * verified changes) in `gold`. The tone colors the number only, through the kit's own input.
 */
interface UsageTile {
  readonly key: 'prompts' | 'turns' | 'ownCode' | 'verified';
  readonly icon: GenericIconName;
  readonly tone: 'primary' | 'gold';
  readonly label: string;
  readonly value: string | number;
}

/** A ratio from 0 to 1 as a whole percent, clamped; a dash when the backend sent none. */
const percentText = (ratio: number | null | undefined): string =>
  typeof ratio === 'number' && Number.isFinite(ratio)
    ? `${Math.min(PERCENT, Math.max(0, Math.round(ratio * PERCENT)))} %`
    : '—';

/**
 * How the student used the AI, in words they can act on: the numbers of the attempt, up to three
 * things done well and up to three to improve. The texts come from the dictionary by `code` and
 * `params`; a code this client does not know is left out instead of showing a raw key. It renders
 * only what the student's DTO carries and never says anything about the grade.
 */
@Component({
  selector: 'app-ai-usage-feedback',
  imports: [GenericIcon, GenericStat, TPipe],
  templateUrl: './ai-usage-feedback.component.html',
  styleUrls: ['../../../../../shared/ui/feedback-columns.css', './ai-usage-feedback.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiUsageFeedbackComponent {
  private readonly i18n = inject(I18nPort);

  readonly feedback = input.required<AiUsageFeedback>();

  /** The attempt had no AI: a neutral sentence replaces the numbers and the lists. */
  readonly noAiUsed = computed(() =>
    (this.feedback().feedback ?? []).some(item => item.code === 'NO_AI_USED'),
  );
  readonly summary = computed(() => this.feedback().summary ?? null);
  readonly ownCode = computed(() => percentText(this.summary()?.ownCodeRatio));
  readonly verified = computed(() => percentText(this.summary()?.verifiedChangesRatio));
  /** The four figures in the order of the professor's AI panel, each with its icon and tone. */
  readonly tiles = computed<readonly UsageTile[]>(() => {
    const summary = this.summary();
    return [
      {
        key: 'prompts',
        icon: 'chat',
        tone: 'primary',
        label: 'practicalReview.aiUsageFeedback.summary.prompts',
        value: summary?.promptsTotal ?? 0,
      },
      {
        key: 'turns',
        icon: 'bot',
        tone: 'primary',
        label: 'practicalReview.aiUsageFeedback.summary.turns',
        value: summary?.turnsTotal ?? 0,
      },
      {
        key: 'ownCode',
        icon: 'user',
        tone: 'gold',
        label: 'practicalReview.aiUsageFeedback.summary.ownCode',
        value: this.ownCode(),
      },
      {
        key: 'verified',
        icon: 'check',
        tone: 'gold',
        label: 'practicalReview.aiUsageFeedback.summary.verified',
        value: this.verified(),
      },
    ];
  });
  readonly strengths = computed(() => this.itemsOf('STRENGTH'));
  readonly improvements = computed(() => this.itemsOf('IMPROVE'));

  /** The item in the student's wording, with its params rounded to one decimal. */
  textOf(item: AiUsageFeedbackItem): string {
    this.i18n.lang();
    const params = Object.fromEntries(
      Object.entries(item.params ?? {}).map(([name, value]) => [
        name,
        typeof value === 'number' ? Math.round(value * DECIMALS) / DECIMALS : value,
      ]),
    );
    return this.i18n.t(`practicalReview.aiUsageFeedback.items.${item.code}`, params);
  }

  private itemsOf(kind: AiUsageFeedbackKind): AiUsageFeedbackItem[] {
    this.i18n.lang();
    return (this.feedback().feedback ?? [])
      .filter(
        item =>
          item.kind === kind && this.i18n.has(`practicalReview.aiUsageFeedback.items.${item.code}`),
      )
      .slice(0, MAX_PER_KIND);
  }
}
