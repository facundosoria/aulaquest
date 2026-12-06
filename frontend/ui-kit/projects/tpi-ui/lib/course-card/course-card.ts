import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { CourseStatus } from '../domain-types';
import { uniqueId } from '../a11y/ids';
import { GenericCourseStatusBadge } from '../course-status-badge/course-status-badge';
import { GenericIcon } from '../icon/icon';

/** Number of segments of the arcade progress bar; each one stands for 10%. */
const SEGMENT_COUNT = 10;

/**
 * Course card for student, professor or admin views: level, name, dates, progress and lives.
 * The arcade and sober looks come from the theme (`data-appearance`) and the colour tokens,
 * so there is no variant input.
 *
 * Arcade draws the progress as ten segments and the level box with square corners; sober draws a
 * continuous bar and a rounded level box. It fills the width and height of its container.
 *
 * When `level` or `progress` is `null`, the respective block is omitted. With `level`, `progress`
 * and `lives` all null, the card displays only title, dates, accent colour and link.
 *
 * `status` adds a course status badge under the title (for staff grids); `null` hides it.
 * When the card is stretched taller than its content (for example in a grid row), the dates and the
 * progress block stay at the bottom and the free space goes between the title and that footer.
 *
 * With `href` the whole card is the link (the title is its accessible name).
 *
 * @example
 * ```html
 * <generic-course-card
 *   title="Programación IV"
 *   dates="10 mar - 20 jul 2026"
 *   [level]="5"
 *   [progress]="45"
 *   progressLabel="45% · Faltan 550 XP"
 *   [lives]="3"
 *   [maxLives]="3"
 *   href="/courses/12"
 * />
 * ```
 */
@Component({
  selector: 'generic-course-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCourseStatusBadge, GenericIcon],
  templateUrl: './course-card.html',
  styleUrl: './course-card.css',
})
export class GenericCourseCard {
  /** Name of the course. */
  readonly title = input.required<string>();
  /** One line under the title, e.g. "10 mar - 20 jul 2026". Hidden when empty. */
  readonly dates = input('');
  /** Level of the student in the course. Hidden when `null`. */
  readonly level = input<number | null>(null);
  /** Progress from 0 to 100; values outside the range are clamped. Hidden when `null`. */
  readonly progress = input<number | null>(null);
  /** Caption under the bar, e.g. "45% · Faltan 550 XP". Also the value text read by assistive technology. */
  readonly progressLabel = input('');
  /** Lives held. The lives block shows only when `lives` and `maxLives` are both set. */
  readonly lives = input<number | null>(null);
  /** Total lives. */
  readonly maxLives = input<number | null>(null);
  /** Publication status of the course, shown as a badge under the title. Hidden when `null`. */
  readonly status = input<CourseStatus | null>(null);
  /** Visible text of the status badge, e.g. a translated label. Blank keeps the Spanish default. */
  readonly statusLabel = input('');
  /** Heading level of the title (aria-level), so it fits the page outline. */
  readonly headingLevel = input<2 | 3 | 4 | 5 | 6>(3);
  /** Makes the whole card a link to this URL. */
  readonly href = input<string | null>(null);
  /** Small label above the level number; shown in capitals. */
  readonly levelLabel = input('Nivel');
  /** Accessible name of the progress bar. */
  readonly progressAriaLabel = input('Progreso');
  /** Accessible name of the lives block, followed by "lives/maxLives". */
  readonly livesLabel = input('Vidas');
  /**
   * Emits the click on the card link, so a router can `preventDefault()` and navigate.
   * It also fires on Ctrl/Cmd/Shift/middle clicks: let those through to open a new tab.
   */
  readonly opened = output<MouseEvent>();

  /** Progress clamped to `[0, 100]`; not a number or null counts as 0. */
  protected readonly percent = computed(() => {
    const value = this.progress();
    if (value === null) return 0;
    return Number.isFinite(value) ? Math.min(Math.max(value, 0), 100) : 0;
  });

  /** Filled segments of the arcade bar: the percentage in tens, rounded to the nearest (45% is 5). */
  protected readonly filledSegments = computed(() =>
    Math.round(this.percent() / (100 / SEGMENT_COUNT)),
  );

  /** One entry per segment: `true` when filled. */
  protected readonly segments = computed(() =>
    Array.from({ length: SEGMENT_COUNT }, (_, i) => i < this.filledSegments()),
  );

  /** Whether the progress bar (and its caption) is drawn. */
  protected readonly hasProgress = computed(() => this.progress() !== null);

  /** Whether the bottom block (dates, progress bar and caption) is drawn. */
  protected readonly hasFooter = computed(() => !!this.dates() || this.hasProgress());

  /**
   * Id of the status badge. With `href` the link points to it with `aria-describedby`, so the
   * status is announced with the link (after its name) without changing the heading or the
   * copied text.
   */
  protected readonly statusId = uniqueId('generic-course-card-status');

  /** Whether the lives block is drawn. */
  protected readonly hasLives = computed(() => this.lives() !== null && this.maxLives() !== null);
}
