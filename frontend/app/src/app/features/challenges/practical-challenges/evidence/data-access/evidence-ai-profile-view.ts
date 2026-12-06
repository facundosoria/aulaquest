import type { Tone } from '@2026-p4-fe/ui';

import { AiProfileIndicators } from './evidence-ai-usage-profile';

/** How a key metric reads at a glance: good, worth a look, critical, or not measurable. */
export type MetricState = 'good' | 'warning' | 'critical' | 'neutral';

/** Thresholds, as whole percents of the share that reads as good or as worth a look. */
const GOOD_PERCENT = 60;
const WARNING_PERCENT = 30;
/** Solution requests: up to a quarter of the prompts is fine, over 60 % is critical. */
const SOLUTION_GOOD_RATIO = 0.25;
const SOLUTION_WARNING_RATIO = 0.6;
/** Minutes of working alone before the first prompt that stop reading as critical. */
const TRIED_WARNING_MINUTES = 2;
const PERCENT = 100;

export interface PercentMetric {
  readonly percent: number | null;
  readonly state: MetricState;
}

export interface SolutionMetric {
  readonly count: number;
  readonly total: number;
  readonly state: MetricState;
}

export interface TriedMetric {
  readonly minutes: number | null;
  readonly ownEdits: number;
  readonly ownRuns: number;
  readonly state: MetricState;
}

/** The four numbers the professor reads first. */
export interface ProfileMetrics {
  readonly ownCode: PercentMetric;
  readonly verified: PercentMetric;
  readonly solution: SolutionMetric;
  readonly tried: TriedMetric;
}

function count(value: number | null | undefined): number {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : 0;
}

function numberOrNull(value: number | null | undefined): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function percentState(percent: number | null): MetricState {
  if (percent === null) return 'neutral';
  if (percent >= GOOD_PERCENT) return 'good';
  return percent >= WARNING_PERCENT ? 'warning' : 'critical';
}

/** Human lines over the lines whose origin is known; null when none is known. */
function ownCodePercent(indicators: AiProfileIndicators | null | undefined): number | null {
  const origin = indicators?.ownership?.codeOrigin;
  if (!origin) return null;
  const human = count(origin.humanLines);
  const known =
    human +
    count(origin.agentAppliedLines) +
    count(origin.agentAppliedThenEditedLines) +
    count(origin.aiPastedLines);
  return known === 0 ? null : Math.round((human * PERCENT) / known);
}

/**
 * Que la IA escriba la mayor parte del código no es una falta: el indicador se muestra, pero un
 * porcentaje bajo nunca se marca como crítico (queda en atención, sin rojo).
 */
function ownCodeState(percent: number | null): MetricState {
  if (percent === null) return 'neutral';
  return percent >= GOOD_PERCENT ? 'good' : 'warning';
}

function solutionState(total: number, asks: number): MetricState {
  if (total === 0) return 'neutral';
  const ratio = asks / total;
  if (ratio <= SOLUTION_GOOD_RATIO) return 'good';
  return ratio <= SOLUTION_WARNING_RATIO ? 'warning' : 'critical';
}

function triedState(minutes: number | null, ownWork: number, measured: boolean): MetricState {
  if (!measured) return 'neutral';
  if (ownWork > 0) return 'good';
  return (minutes ?? 0) >= TRIED_WARNING_MINUTES ? 'warning' : 'critical';
}

/** Reads the four key metrics from the indicators; whatever is missing reads as neutral. */
export function profileMetrics(indicators: AiProfileIndicators | null | undefined): ProfileMetrics {
  const verifiedRatio = numberOrNull(indicators?.verification?.aiChangesFollowedByOwnRunRatio);
  const verifiedPercent =
    verifiedRatio === null
      ? null
      : Math.min(PERCENT, Math.max(0, Math.round(verifiedRatio * PERCENT)));
  const total = count(indicators?.promptsTotal);
  const asks = count(indicators?.intents?.asksSolution);
  const first = indicators?.beforeFirstPrompt;
  const minutes = numberOrNull(first?.minutes);
  const ownEdits = count(first?.ownEdits);
  const ownRuns = count(first?.ownRuns);
  const ownCode = ownCodePercent(indicators);
  return {
    ownCode: { percent: ownCode, state: ownCodeState(ownCode) },
    verified: { percent: verifiedPercent, state: percentState(verifiedPercent) },
    solution: { count: asks, total, state: solutionState(total, asks) },
    tried: {
      minutes,
      ownEdits,
      ownRuns,
      state: triedState(minutes, ownEdits + ownRuns, !!first),
    },
  };
}

/** One part of a stacked breakdown; `labelKey` is the i18n key of its legend entry. */
export interface BreakdownPart {
  readonly key: string;
  readonly labelKey: string;
  readonly value: number;
  readonly tone: Tone;
}

function breakdownPart(
  group: string,
  key: string,
  value: number | null | undefined,
  tone: Tone,
): BreakdownPart {
  return {
    key,
    labelKey: `evidencePanel.aiProfile.breakdown.${group}.${key}`,
    value: count(value),
    tone,
  };
}

/** The kinds of request, from the most worrying to the most formative. */
export function intentParts(indicators: AiProfileIndicators | null | undefined): BreakdownPart[] {
  const intents = indicators?.intents;
  return [
    breakdownPart('intents', 'asksSolution', intents?.asksSolution, 'danger'),
    breakdownPart('intents', 'asksHowTo', intents?.asksHowTo, 'gold'),
    breakdownPart('intents', 'asksExplanation', intents?.asksExplanation, 'success'),
    breakdownPart('intents', 'asksDebug', intents?.asksDebug, 'primary'),
    breakdownPart('intents', 'offTopic', intents?.offTopic, 'neutral'),
    breakdownPart('intents', 'other', intents?.other, 'secondary'),
  ];
}

/** What happened to the changes the agent proposed; empty when it proposed none. */
export function changeParts(indicators: AiProfileIndicators | null | undefined): BreakdownPart[] {
  const changes = indicators?.ownership?.agentChanges;
  if (count(changes?.proposed) === 0) return [];
  return [
    breakdownPart('changes', 'accepted', changes?.accepted, 'secondary'),
    breakdownPart('changes', 'modified', changes?.modified, 'success'),
    breakdownPart('changes', 'rejected', changes?.rejected, 'primary'),
    breakdownPart('changes', 'reverted', changes?.reverted, 'gold'),
  ];
}
