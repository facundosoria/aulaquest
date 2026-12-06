import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { COURSE_COLOR_NAMES, CourseColorName } from '../types';

/**
 * Course colour indicator always paired with the course name, so colour is never the sole signal.
 *
 * Accepts either one of the six named course palette tokens (`lila`, `petroleo`, `rosa`, `menta`,
 * `lima`, `pizarra`) or a CSS colour/variable string.
 *
 * @example
 * ```html
 * <generic-course-dot name="Base de Datos I" color="petroleo" />
 * ```
 */
@Component({
  selector: 'generic-course-dot',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="cd-dot" [style.background]="resolvedColor()" aria-hidden="true"></span>
    <span class="cd-name t-meta" [attr.title]="name()">{{ name() }}</span>
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2, 8px);
      min-width: 0;
      max-width: 100%;
    }

    .cd-dot {
      width: 10px;
      height: 10px;
      flex: none;
      border-radius: var(--radius-pill, 999px);
    }

    :host-context([data-appearance='arcade']) .cd-dot {
      border-radius: 2px;
    }

    .cd-name {
      color: var(--muted);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
  `,
})
export class GenericCourseDot {
  /** Visible course name (always required alongside the colour dot). */
  readonly name = input.required<string>();
  /** Course colour role name or CSS variable (e.g. `'lila'` or `'var(--course-lila)'`). */
  readonly color = input<CourseColorName | string>('lila');

  protected readonly resolvedColor = computed(() => {
    const raw = this.color().trim();
    if ((COURSE_COLOR_NAMES as readonly string[]).includes(raw)) {
      return `var(--course-${raw})`;
    }
    return raw || 'var(--course-lila)';
  });
}
