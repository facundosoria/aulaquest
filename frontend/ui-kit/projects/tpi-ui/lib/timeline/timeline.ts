import { NgTemplateOutlet } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import { Tone } from '../types';

/** Represents a single milestone or event in the timeline. */
export interface GenericTimelineItem {
  readonly id: string;
  readonly title: string;
  readonly timestamp: string | Date;
  readonly description?: string;
  readonly tone?: Tone;
  readonly icon?: GenericIconName;
  readonly statusText?: string;
  readonly expanded?: boolean;
}

/** How a timeline groups its items under headings. */
export type GenericTimelineGroupBy =
  'none' | 'day' | 'month' | ((item: GenericTimelineItem) => string);

/** Row density of a timeline. */
export type GenericTimelineDensity = 'comfortable' | 'compact';

/** A run of items sharing a heading. */
export interface GenericTimelineGroup {
  /** Stable key of the group. */
  readonly key: string;
  /** Heading text. */
  readonly label: string;
  readonly items: readonly GenericTimelineItem[];
}

/** Icon shown for a tone when `toneIcons` is on and the item has no `icon` of its own. */
const TONE_ICONS: Partial<Record<Tone, GenericIconName>> = {
  success: 'check',
  danger: 'close',
  gold: 'alert',
  primary: 'clock',
};

/**
 * Format a timestamp into an ISO string for the datetime attribute. An invalid `Date` gives `''`.
 */
export function toIsoDatetime(val: string | Date): string {
  if (val instanceof Date) return Number.isNaN(val.getTime()) ? '' : val.toISOString();
  return val;
}

/**
 * Format a timestamp into human-readable text.
 */
export function toDisplayDate(val: string | Date): string {
  if (val instanceof Date) {
    return val.toLocaleDateString(undefined, {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  }
  return val;
}

/**
 * GenericTimeline
 *
 * Displays ordered chronological milestones, evidence activity feeds, and audit transitions
 * with responsive vertical and horizontal layouts, semantic `<ol>` / `<li>` markup,
 * explicit non-color status cues (WCAG 1.4.1), and keyboard navigation. Items can be grouped under
 * day/month (or custom) headings and shown in a compact density.
 */
@Component({
  selector: 'generic-timeline',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericBadge, NgTemplateOutlet],
  templateUrl: './timeline.html',
  styleUrl: './timeline.css',
})
export class GenericTimeline {
  /** Array of timeline events in chronological or reverse-chronological order. */
  readonly items = input.required<readonly GenericTimelineItem[]>();

  /** Layout orientation: 'vertical' | 'horizontal'. Default 'vertical'. */
  readonly orientation = input<'vertical' | 'horizontal'>('vertical');

  /** Accessible label describing the timeline sequence. */
  readonly ariaLabel = input.required<string>();

  /**
   * Whether items act as buttons (focusable, `role="button"`, emit `itemSelect`). Turn it off
   * for a read-only history, so screen readers do not announce buttons that do nothing.
   */
  readonly selectable = input(true, { transform: booleanAttribute });

  /**
   * Groups items under headings: `day` or `month` (by timestamp), or a function returning the
   * heading of each item. Groups keep the order in which they first appear. Default `none`.
   */
  readonly groupBy = input<GenericTimelineGroupBy>('none');

  /** Row spacing: `comfortable` (default) or `compact` for dense feeds. */
  readonly density = input<GenericTimelineDensity>('comfortable');

  /**
   * Shows a glyph per tone (check, close, alert, clock) in the indicator of items without their own
   * `icon`, so the status does not rely on colour alone.
   */
  readonly toneIcons = input(false, { transform: booleanAttribute });

  /** Heading of items whose timestamp cannot be grouped by day or month. */
  readonly undatedLabel = input('Sin fecha');

  /** Locale of the day and month headings. `undefined` uses the browser locale. */
  readonly locale = input<string | undefined>(undefined);

  private readonly uid = uniqueId('generic-timeline');

  /** Items split into headed groups. A single unheaded group when `groupBy` is `none`. */
  protected readonly groups = computed<readonly GenericTimelineGroup[]>(() => {
    const by = this.groupBy();
    const items = this.items();
    if (by === 'none') return [{ key: '', label: '', items }];
    const groups = new Map<string, GenericTimelineItem[]>();
    for (const item of items) {
      const label = typeof by === 'function' ? by(item) : this.dateHeading(item.timestamp, by);
      const bucket = groups.get(label);
      if (bucket) bucket.push(item);
      else groups.set(label, [item]);
    }
    return [...groups].map(([label, grouped]) => ({ key: label, label, items: grouped }));
  });

  protected groupId(index: number): string {
    return `${this.uid}-group-${index}`;
  }

  protected indicatorIcon(item: GenericTimelineItem): GenericIconName | null {
    if (item.icon) return item.icon;
    return this.toneIcons() ? (TONE_ICONS[item.tone ?? 'neutral'] ?? null) : null;
  }

  private dateHeading(value: string | Date, by: 'day' | 'month'): string {
    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) return this.undatedLabel();
    return date.toLocaleDateString(
      this.locale(),
      by === 'day'
        ? { year: 'numeric', month: 'long', day: 'numeric' }
        : { year: 'numeric', month: 'long' },
    );
  }

  /** Emits when an interactive item node is clicked/selected. */
  readonly itemSelect = output<GenericTimelineItem>();

  protected selectItem(item: GenericTimelineItem): void {
    if (this.selectable()) this.itemSelect.emit(item);
  }

  protected isoDate(val: string | Date): string {
    return toIsoDatetime(val);
  }

  protected displayDate(val: string | Date): string {
    return toDisplayDate(val);
  }
}
