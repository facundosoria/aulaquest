import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

import { livesHeartsView } from '../../data-access/teacher-panel.view';

/** Heart size in px for each density: `sm` in table cells, `md` in the detail and the comparator. */
const HEART_PX: Readonly<Record<'sm' | 'md', number>> = { sm: 14, md: 18 };

/**
 * Lives of one student as hearts (HU24): `current` filled hearts and the rest of the PAR-12 maximum
 * empty. Lives above the maximum are never cut: the maximum is drawn full and the rest is counted
 * as "+N". A maximum too large to draw is shown as one heart and the numbers.
 *
 * The hearts are decorative for assistive technology: the group is read as one sentence ("3 de 5
 * vidas"). Filled and empty hearts differ in shape, not only in color.
 *
 * It composes `GenericIcon` instead of the hearts of `GenericProgress` because the kit's version
 * clamps the value to the maximum (lives above it cannot be shown as "+N"), would then report an
 * `aria-valuenow` above `aria-valuemax`, defaults to a hard-coded Spanish 'Vidas' label, and marks a
 * lost heart only by opacity. Move it to `GenericProgress` if the kit adds those.
 */
@Component({
  selector: 'app-teacher-panel-lives-hearts',
  imports: [GenericIcon, TPipe],
  templateUrl: './lives-hearts.component.html',
  styleUrl: './lives-hearts.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelLivesHeartsComponent {
  /** Lives the student has now; it may exceed `max`. */
  readonly current = input.required<number>();

  /** Effective PAR-12 maximum of the cohort. */
  readonly max = input.required<number>();

  /** Density: `sm` for table cells, `md` for the detail and the comparator. */
  readonly size = input<'sm' | 'md'>('sm');

  /** Also prints the numbers next to the hearts ("3/5 vidas"). */
  readonly showValue = input(false);

  /** Hearts to draw and what does not fit in them. */
  readonly view = computed(() => livesHeartsView(this.current(), this.max()));

  /** Pixel size of every heart. */
  readonly heartPx = computed(() => HEART_PX[this.size()]);
}
