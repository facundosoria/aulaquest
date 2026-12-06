import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericButtonStyle } from '../button/button-style';
import { GenericStoryBars } from '../story-bars/story-bars';
import { CourseColorName } from '../types';
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetSize } from '../widget/widget.models';

/** Supported bento sizes for {@link GenericPendingChallengesWidget}. */
export type GenericPendingChallengesSize = '1x1' | '2x1' | '1x2';

/** One open challenge waiting for the student, shown in {@link GenericPendingChallengesWidget}. */
export interface GenericPendingChallenge {
  /** Stable identifier emitted by `(start)`. */
  readonly id: string;
  /** Challenge title (clamped to 2 lines with tooltip on overflow). */
  readonly title: string;
  /** Course name shown alongside the challenge. */
  readonly course: string;
  /** Optional course colour token (`lila`, `petroleo`, …) or CSS variable. */
  readonly courseColor?: CourseColorName | string;
  /** Closing date and time formatted in the widget's locale. */
  readonly closesAt: Date;
  /** Whole days remaining until the challenge closes. */
  readonly daysLeft: number;
  /** Highlights the challenge with the `"Urgente"` tag when true. */
  readonly urgent: boolean;
}

const LOCALE_TAG: Readonly<Record<'es' | 'en' | 'pt', string>> = {
  es: 'es-AR',
  en: 'en-US',
  pt: 'pt-BR',
};

function normalizeChallengeSize(
  value: GenericPendingChallengesSize | GenericWidgetSize,
): GenericPendingChallengesSize {
  if (value === '1x1' || value === '2x1' || value === '1x2') return value;
  if (value === 'mini') return '1x1';
  return '2x1';
}

function formatCloseDate(date: Date, locale: 'es' | 'en' | 'pt'): string {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) return '';
  const tag = LOCALE_TAG[locale];
  const weekday = new Intl.DateTimeFormat(tag, { weekday: 'short' })
    .format(date)
    .replace(/\.$/, '');
  const day = new Intl.DateTimeFormat(tag, { day: 'numeric' }).format(date);
  const month = new Intl.DateTimeFormat(tag, { month: 'short' }).format(date).replace(/\.$/, '');
  const prefix = locale === 'en' ? 'Closes' : locale === 'pt' ? 'Fecha' : 'Cierra';
  return `${prefix} ${weekday} ${day} ${month}`;
}

/**
 * Student-home bento widget for open challenges (`API_WIDGETS.md` §1).
 *
 * Displays one challenge at a time with its remaining days, closing date, urgency badge, course,
 * title (max 2 lines), and a single right-aligned primary **Empezar** action. When more than one
 * challenge is present, renders {@link GenericStoryBars} in automatic 6s mode (pausing on hover
 * or focus inside the card, and supporting ← → keyboard navigation).
 *
 * @example
 * ```html
 * <generic-pending-challenges-widget
 *   [challenges]="openChallenges()"
 *   size="2x1"
 *   (start)="openChallenge($event)"
 *   (viewAll)="goToChallenges()"
 * />
 * ```
 */
@Component({
  selector: 'generic-pending-challenges-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericStoryBars, GenericWidgetCard],
  templateUrl: './pending-challenges-widget.html',
  styleUrl: './pending-challenges-widget.css',
  host: {
    '[attr.data-size]': 'size()',
    '(mouseenter)': 'hovered.set(true)',
    '(mouseleave)': 'hovered.set(false)',
    '(focusin)': 'focused.set(true)',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class GenericPendingChallengesWidget {
  /** Open challenges to cycle through, one at a time. */
  readonly challenges = input<readonly GenericPendingChallenge[]>([]);
  /** Bento footprint: `'2x1'` (default), `'1x1'`, or `'1x2'`. */
  readonly size = input<
    GenericPendingChallengesSize,
    GenericPendingChallengesSize | GenericWidgetSize
  >('2x1', { transform: normalizeChallengeSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Optional custom title; defaults to `"Desafíos pendientes"` in `2x1` and `"Desafíos"` in 1-col sizes. */
  readonly title = input<string | null>(null);
  /** Text of the header link (shown only from 2 columns). */
  readonly actionLabel = input('Ver desafíos');
  /** Shows the header link when the widget is at least 2 columns wide. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Locale used to format closing dates. */
  readonly locale = input<'es' | 'en' | 'pt'>('es');

  /** Emits the challenge `id` when the user clicks **Empezar**. */
  readonly start = output<string>();
  /** Emits when the user clicks **"Ver desafíos"** in the header. */
  readonly viewAll = output<void>();
  /** Emits when the user clicks the ⋮ menu button in the header. */
  readonly menu = output<void>();

  protected readonly activeIndex = signal(0);
  protected readonly hovered = signal(false);
  protected readonly focused = signal(false);

  protected readonly paused = computed(() => this.hovered() || this.focused());
  protected readonly isEmpty = computed(() => this.challenges().length === 0);

  protected readonly resolvedTitle = computed(() => {
    const custom = this.title();
    if (custom) return custom;
    return this.size() === '2x1' ? 'Desafíos pendientes' : 'Desafíos';
  });

  protected readonly count = computed(() => {
    const total = this.challenges().length;
    return total > 0 ? total : null;
  });

  protected readonly safeIndex = computed(() => {
    const total = this.challenges().length;
    if (total === 0) return 0;
    return Math.min(Math.max(0, this.activeIndex()), total - 1);
  });

  protected readonly current = computed(() => this.challenges()[this.safeIndex()] ?? null);

  protected readonly daysValue = computed(() =>
    Math.max(0, Math.round(this.current()?.daysLeft ?? 0)),
  );

  protected readonly daysUnit = computed(() => (this.daysValue() === 1 ? 'día' : 'días'));

  protected readonly closeLabel = computed(() => {
    const item = this.current();
    return item ? formatCloseDate(item.closesAt, this.locale()) : '';
  });

  protected readonly statAriaLabel = computed(() => {
    const item = this.current();
    if (!item) return '';
    const days = this.daysValue();
    const unit = this.daysUnit();
    const close = this.closeLabel();
    return close ? `Faltan ${days} ${unit}, ${close}` : `Faltan ${days} ${unit}`;
  });

  protected readonly storyLabels = computed(() => {
    const list = this.challenges();
    const total = list.length;
    return list.map((item, idx) => {
      const days = Math.max(0, Math.round(item.daysLeft));
      const unit = days === 1 ? 'día' : 'días';
      return `Desafío ${idx + 1} de ${total}: ${item.title}, cierra en ${days} ${unit}`;
    });
  });

  protected onFocusOut(event: FocusEvent): void {
    const currentTarget = event.currentTarget as HTMLElement | null;
    const next = event.relatedTarget as Node | null;
    if (!currentTarget || !next || !currentTarget.contains(next)) {
      this.focused.set(false);
    }
  }
}
