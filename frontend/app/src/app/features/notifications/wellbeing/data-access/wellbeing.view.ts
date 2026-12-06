import { formatAmount, formatInstant } from '../../../../core/format/regional-format';
import { formatRelativeTime } from '../../../../core/format/relative-time';
import type {
  WellbeingComponent,
  WellbeingEvolution,
  WellbeingFeedback,
  WellbeingState,
} from './wellbeing.models';

export type WellbeingTone = 'primary' | 'secondary' | 'success' | 'danger';
export type WellbeingIconName = 'check' | 'fire' | 'heart' | 'bot';

export interface WellbeingStateView {
  labelKey: string;
  descriptorKey: string;
  tone: Exclude<WellbeingTone, 'secondary'>;
  index: 0 | 1 | 2;
}

export interface WellbeingDetailLine {
  key: string;
  params: Record<string, string | number>;
}

export interface WellbeingFeedbackView {
  metricKey: string | null;
  title: string | null;
  text: string;
  action: { label: string; route: string } | null;
  comparison: { key: string; params: Record<string, string | number> } | null;
}

export interface WellbeingChartPoint {
  label: string;
  value: number;
}

export interface WellbeingRadarValue {
  key: string;
  labelKey: string;
  value: number;
  excluded: boolean;
}

export interface WellbeingMessage {
  key: string;
  params: Record<string, string | number>;
}

const STATE_VIEWS: Record<WellbeingState, WellbeingStateView> = {
  triste: {
    labelKey: 'wellbeing.state.triste',
    descriptorKey: 'wellbeing.stateDescriptor.triste',
    tone: 'danger',
    index: 0,
  },
  neutro: {
    labelKey: 'wellbeing.state.neutro',
    descriptorKey: 'wellbeing.stateDescriptor.neutro',
    tone: 'primary',
    index: 1,
  },
  feliz: {
    labelKey: 'wellbeing.state.feliz',
    descriptorKey: 'wellbeing.stateDescriptor.feliz',
    tone: 'success',
    index: 2,
  },
};

const COMPONENT_ICONS: Record<string, WellbeingIconName> = {
  AVANCE: 'check',
  XP: 'fire',
  VIDAS_CONSTANCIA: 'heart',
  IA: 'bot',
};

const COMPONENT_TONES: Record<string, WellbeingTone> = {
  AVANCE: 'success',
  XP: 'secondary',
  VIDAS_CONSTANCIA: 'danger',
  IA: 'primary',
};

const ACTION_ROUTES: Record<string, string> = {
  ir_a_desafios: '/courses',
  ir_al_tutor: '/ai-tutor',
};

const METRIC_KEYS: Record<string, string> = {
  avance: 'wellbeing.metric.avance',
  xp: 'wellbeing.metric.xp',
  vidas_constancia: 'wellbeing.metric.vidasConstancia',
  vidasconstancia: 'wellbeing.metric.vidasConstancia',
  ia: 'wellbeing.metric.ia',
};

const RADAR_LABELS: Record<string, string> = {
  AVANCE: 'wellbeing.radar.avance',
  XP: 'wellbeing.radar.xp',
  VIDAS_CONSTANCIA: 'wellbeing.radar.lives',
  IA: 'wellbeing.radar.ia',
};

function normalizedKey(key: string): string {
  return key.trim().toUpperCase();
}

/** Locale used by the formatting helpers, derived from the active i18n language. */
export function localeOf(lang: string): string {
  if (lang === 'pt') return 'pt-BR';
  return lang === 'en' ? 'en' : 'es-AR';
}

export function stateView(state: WellbeingState | null): WellbeingStateView | null {
  return state ? STATE_VIEWS[state] : null;
}

export function weakestComponentKey(weakest: string | null): string | null {
  if (!weakest) {
    return null;
  }
  const key = normalizedKey(weakest);
  return key === 'VIDAS' || key === 'CONSTANCIA' ? 'VIDAS_CONSTANCIA' : key;
}

export function componentIsWeak(component: WellbeingComponent, weakest: string | null): boolean {
  return weakestComponentKey(weakest) === normalizedKey(component.key);
}

export function componentHelpKey(key: string): string | null {
  switch (normalizedKey(key)) {
    case 'AVANCE':
      return 'wellbeing.info.pillars.avance';
    case 'XP':
      return 'wellbeing.info.pillars.xp';
    case 'VIDAS_CONSTANCIA':
      return 'wellbeing.info.pillars.vidas';
    case 'IA':
      return 'wellbeing.info.pillars.ia';
    default:
      return null;
  }
}

export function componentNameKey(key: string): string | null {
  switch (normalizedKey(key)) {
    case 'AVANCE':
      return 'wellbeing.components.names.avance';
    case 'XP':
      return 'wellbeing.components.names.xp';
    case 'VIDAS_CONSTANCIA':
      return 'wellbeing.components.names.vidasConstancia';
    case 'IA':
      return 'wellbeing.components.names.ia';
    default:
      return null;
  }
}

export function componentIcon(key: string): WellbeingIconName {
  return COMPONENT_ICONS[normalizedKey(key)] ?? 'check';
}

export function componentTone(key: string): WellbeingTone {
  return COMPONENT_TONES[normalizedKey(key)] ?? 'primary';
}

export function weightPercent(weight: number): number {
  return Math.max(0, Math.min(100, Math.round(weight * 100)));
}

export function scorePercent(score: number): number {
  return Math.max(0, Math.min(100, score));
}

export function formatNumber(value: number, locale: string, maximumFractionDigits = 0): string {
  return formatAmount(value, locale, `1.0-${maximumFractionDigits}`);
}

export function formatScore(value: number | null, locale: string): string {
  return value === null ? '—' : formatNumber(value, locale, 1);
}

export function formatSignedNumber(value: number, locale: string): string {
  const text = formatAmount(Math.abs(value), locale, '1.0-0');
  if (value > 0) return `+${text}`;
  if (value < 0) return `-${text}`;
  return text;
}

export function qualityKey(quality: string | null): string | null {
  return quality ? `wellbeing.quality.${quality.toLowerCase()}` : null;
}

export function componentDetailLines(
  component: WellbeingComponent,
  locale: string,
  qualityLabel: string | null,
): WellbeingDetailLine[] {
  const key = normalizedKey(component.key);
  const detail = component.detail;
  const lines: WellbeingDetailLine[] = [];

  if (key === 'AVANCE') {
    if (detail.passed !== null && detail.available !== null) {
      lines.push({
        key: 'wellbeing.components.details.progress',
        params: {
          passed: formatNumber(detail.passed, locale),
          available: formatNumber(detail.available, locale),
        },
      });
    }
    if (detail.optionalAvailable !== null && detail.optionalAvailable > 0) {
      lines.push({
        key: 'wellbeing.components.details.unlocked',
        params: { count: formatNumber(detail.optionalAvailable, locale) },
      });
    }
  }

  if (key === 'XP') {
    if (detail.percentile !== null) {
      lines.push({
        key: 'wellbeing.components.details.xpPercentile',
        params: { percentile: formatNumber(detail.percentile, locale) },
      });
    }
    if (detail.totalXp !== null) {
      lines.push({
        key: 'wellbeing.components.details.xpTotal',
        params: { xp: formatNumber(detail.totalXp, locale) },
      });
    }
    if (detail.recentXp !== null && detail.courseMedian !== null) {
      lines.push({
        key: 'wellbeing.components.details.xpSmallCourse',
        params: {
          recent: formatNumber(detail.recentXp, locale),
          median: formatNumber(detail.courseMedian, locale),
        },
      });
    }
  }

  if (key === 'VIDAS_CONSTANCIA') {
    if (detail.lives !== null && detail.maxLives !== null) {
      lines.push({
        key: 'wellbeing.components.details.lives',
        params: {
          lives: formatNumber(detail.lives, locale),
          max: formatNumber(detail.maxLives, locale),
        },
      });
    }
    if (detail.currentStreak !== null) {
      lines.push({
        key: 'wellbeing.components.details.constancy',
        params: { weeks: formatNumber(detail.currentStreak, locale) },
      });
    } else if (detail.activeWeeks !== null && detail.windowWeeks !== null) {
      lines.push({
        key: 'wellbeing.components.details.constancyWindow',
        params: {
          active: formatNumber(detail.activeWeeks, locale),
          window: formatNumber(detail.windowWeeks, locale),
        },
      });
    }
  }

  if (key === 'IA') {
    if (detail.evaluations !== null) {
      lines.push({
        key: 'wellbeing.components.details.aiEvaluations',
        params: { count: formatNumber(detail.evaluations, locale) },
      });
    }
    if (qualityLabel) {
      lines.push({
        key: 'wellbeing.components.details.aiQuality',
        params: { quality: qualityLabel },
      });
    }
  }

  return lines;
}

export function contributionLabel(
  component: WellbeingComponent,
  locale: string,
): { points: string; max: string } | null {
  if (component.contribution === null) {
    return null;
  }
  return {
    points: formatNumber(component.contribution, locale, 1),
    max: formatNumber(component.weight * 100, locale),
  };
}

export function nextStateMessage(
  state: WellbeingState | null,
  points: number | null,
): WellbeingMessage | null {
  if (!state) {
    return null;
  }
  if (state === 'feliz') {
    return { key: 'wellbeing.summary.next.happy', params: {} };
  }
  if (points === null) {
    return null;
  }
  const base = state === 'triste' ? 'wellbeing.summary.next.sad' : 'wellbeing.summary.next.neutral';
  return {
    key: points === 1 ? `${base}One` : base,
    params: { points },
  };
}

export function feedbackView(
  items: readonly WellbeingFeedback[],
  actionsEnabled: boolean,
  locale: string,
): WellbeingFeedbackView[] {
  return items.map(item => {
    const action = actionsEnabled ? item.action : null;
    const route = action ? ACTION_ROUTES[action.type] : undefined;
    const comparisonUnit = item.comparison?.unit?.toUpperCase();
    const comparison =
      item.comparison && (comparisonUnit === 'PORCENTAJE' || comparisonUnit === 'PERCENTAGE')
        ? {
            key: 'wellbeing.feedback.comparison',
            params: { value: formatNumber(item.comparison.value, locale, 1) },
          }
        : null;
    return {
      metricKey: METRIC_KEYS[item.metric.trim().toLowerCase()] ?? null,
      title: item.title,
      text: item.text,
      action: action && route ? { label: action.label, route } : null,
      comparison,
    };
  });
}

export function chartPoints(
  evolution: WellbeingEvolution | null,
  locale: string,
): WellbeingChartPoint[] {
  if (!evolution) {
    return [];
  }
  return evolution.days.map(point => {
    // A calendar day is formatted as it is: built as a local Date and read in another zone, it
    // would move to the day before in a browser that is east of the platform zone.
    const day = /^\d{4}-\d{2}-\d{2}/.exec(point.date)?.[0];
    const label = day ? formatInstant(day, 'EEE d', locale, 'UTC', 'd') : point.date;
    return {
      label: label.charAt(0).toUpperCase() + label.slice(1),
      value: point.score,
    };
  });
}

export function radarValues(components: readonly WellbeingComponent[]): WellbeingRadarValue[] {
  return components
    .map(component => {
      const key = normalizedKey(component.key);
      const labelKey = RADAR_LABELS[key];
      if (!labelKey) {
        return null;
      }
      const excluded = component.excluded || component.note === null;
      return {
        key,
        labelKey,
        value: excluded ? 0 : Math.max(0, Math.min(100, component.note!)),
        excluded,
      };
    })
    .filter((value): value is WellbeingRadarValue => value !== null);
}

export function averagePillars(components: readonly WellbeingComponent[]): number | null {
  const notes = components
    .filter(component => !component.excluded && component.note !== null)
    .map(component => component.note!);
  if (notes.length === 0) {
    return null;
  }
  return Math.round((notes.reduce((total, note) => total + note, 0) / notes.length) * 10) / 10;
}

export function relativeTime(
  value: string | null,
  locale: string,
  now = new Date(),
): string | null {
  if (!value) {
    return null;
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return null;
  }
  const text = formatRelativeTime(value, { locale, now });
  return text || null;
}

export function variationPercentage(value: number | null, locale: string): string | null {
  return value === null ? null : formatSignedNumber(value, locale) + '%';
}
