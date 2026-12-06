import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericProgress, GenericTooltip } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  StudentCourseStats,
  hasXpMetrics,
  xpPercent,
} from '../../data-access/student-courses.models';

/**
 * Compact gamification metrics (lives, coins, level, and XP).
 * Used inside student cards in "Mis Cursos" and "Home".
 */
@Component({
  selector: 'app-student-course-hud',
  standalone: true,
  imports: [GenericIcon, GenericProgress, GenericTooltip, TPipe],
  templateUrl: './student-course-hud.component.html',
  styleUrl: './student-course-hud.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class.grid]': 'layout() === "grid"',
    '[class.row]': 'layout() === "row"',
  },
})
export class StudentCourseHudComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly stats = input.required<StudentCourseStats>();
  readonly courseId = input.required<string>();
  readonly layout = input<'grid' | 'row'>('grid');

  protected readonly iconSize = computed(() => (this.layout() === 'row' ? 14 : 16));
  protected readonly formattedCoins = computed(() =>
    this.regionalFormat.number(this.stats().coins),
  );

  protected readonly hasXpMetrics = computed(() => hasXpMetrics(this.stats()));
  protected readonly xpPercent = computed(() => xpPercent(this.stats()));

  protected readonly displayXp = computed(
    () =>
      `${this.regionalFormat.number(this.stats().xp ?? 0)} ${this.i18n.t('courses.studentCard.xp')}`,
  );
}
