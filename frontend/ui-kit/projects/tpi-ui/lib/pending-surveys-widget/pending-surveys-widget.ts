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
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** One open survey waiting for the student, shown in {@link GenericPendingSurveysWidget}. */
export interface GenericPendingSurvey {
  /** Stable identifier emitted by `(respond)`. */
  readonly id: string;
  /** Course name for the survey. */
  readonly course: string;
  /** Closing date formatted according to `locale`. */
  readonly closesAt: Date;
  /** Whole days remaining until the survey closes. */
  readonly daysLeft: number;
  /** Displays the `"Anónima"` pill when true. */
  readonly anonymous: boolean;
}

const LOCALE_TAG: Readonly<Record<'es' | 'en' | 'pt', string>> = {
  es: 'es-AR',
  en: 'en-US',
  pt: 'pt-BR',
};

function normalizeSurveySize(value: '1x1' | GenericWidgetLayout | GenericWidgetSize): '1x1' {
  return value ? '1x1' : '1x1';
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
 * Student-home 1×1 bento widget for pending surveys (`API_WIDGETS.md` §5).
 *
 * Shows one survey at a time with remaining days (highlighted in `--accent-ink` when urgent),
 * optional `"Anónima"` pill, course name, closing date, and a right-aligned primary **Responder**
 * button. Cycles through multiple surveys with {@link GenericStoryBars}.
 *
 * @example
 * ```html
 * <generic-surveys-widget
 *   [surveys]="openSurveys()"
 *   (respond)="openSurvey($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-pending-surveys-widget, generic-surveys-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericStoryBars, GenericWidgetCard],
  templateUrl: './pending-surveys-widget.html',
  styleUrl: './pending-surveys-widget.css',
  host: {
    '(mouseenter)': 'hovered.set(true)',
    '(mouseleave)': 'hovered.set(false)',
    '(focusin)': 'focused.set(true)',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class GenericPendingSurveysWidget {
  /** Open surveys to cycle through, one at a time. */
  readonly surveys = input<readonly GenericPendingSurvey[]>([]);
  /** Bento footprint — always `'1x1'`. Accepts legacy size values for migration convenience. */
  readonly size = input<'1x1', '1x1' | GenericWidgetLayout | GenericWidgetSize>('1x1', {
    transform: normalizeSurveySize,
  });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Encuestas'`. */
  readonly title = input('Encuestas');
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Days threshold at or below which the countdown highlights in `--accent-ink`. Defaults to `2`. */
  readonly urgentDays = input(2);
  /** Locale used to format closing dates. */
  readonly locale = input<'es' | 'en' | 'pt'>('es');

  /** Emits the survey `id` when the user clicks **Responder**. */
  readonly respond = output<string>();
  /** Emits when the user clicks the ⋮ menu button. */
  readonly menu = output<void>();

  protected readonly activeIndex = signal(0);
  protected readonly hovered = signal(false);
  protected readonly focused = signal(false);

  protected readonly paused = computed(() => this.hovered() || this.focused());
  protected readonly isEmpty = computed(() => this.surveys().length === 0);
  protected readonly count = computed(() => {
    const total = this.surveys().length;
    return total > 0 ? total : null;
  });

  protected readonly safeIndex = computed(() => {
    const total = this.surveys().length;
    if (total === 0) return 0;
    return Math.min(Math.max(0, this.activeIndex()), total - 1);
  });

  protected readonly current = computed(() => this.surveys()[this.safeIndex()] ?? null);
  protected readonly daysValue = computed(() =>
    Math.max(0, Math.round(this.current()?.daysLeft ?? 0)),
  );
  protected readonly daysUnit = computed(() => (this.daysValue() === 1 ? 'día' : 'días'));
  protected readonly isUrgent = computed(() => this.daysValue() <= this.urgentDays());

  protected readonly closeLabel = computed(() => {
    const item = this.current();
    return item ? formatCloseDate(item.closesAt, this.locale()) : '';
  });

  protected readonly statAriaLabel = computed(() => {
    const days = this.daysValue();
    const unit = this.daysUnit();
    return `Faltan ${days} ${unit} para que cierre`;
  });

  protected readonly storyLabels = computed(() => {
    const list = this.surveys();
    const total = list.length;
    return list.map((item, idx) => {
      const days = Math.max(0, Math.round(item.daysLeft));
      const unit = days === 1 ? 'día' : 'días';
      return `Encuesta ${idx + 1} de ${total}: ${item.course}, cierra en ${days} ${unit}`;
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

/** Alias matching `API_WIDGETS.md` §5 naming. */
export { GenericPendingSurveysWidget as GenericSurveysWidget };
