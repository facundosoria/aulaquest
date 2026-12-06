import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericDisclosure,
  GenericEmptyState,
  GenericSubtitle,
  GenericText,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { badgeDescription, badgeName } from '../../data-access/badges/badge-text';
import type { BadgeCatalog, BadgeStat } from '../../data-access/badges/badges.models';

/** A badge earned by at least this share of the students counts as doing well. */
const GOOD_SHARE = 0.5;

/**
 * Statistics of the badges of a course, for the teacher. It answers two questions: how the course
 * is going (the share of the possible badges already earned and how the badges split between the
 * ones that do well, the ones few students earn and the ones nobody has) and which badges to
 * review (the ones nobody or few earn, with their rule). The full list stays folded. It only shows
 * what it is given; a badge turned off in the course is not counted.
 */
@Component({
  selector: 'app-badge-stats',
  imports: [
    GenericBadge,
    GenericButton,
    GenericDisclosure,
    GenericEmptyState,
    GenericSubtitle,
    GenericText,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './badge-stats.component.html',
  styleUrl: './badge-stats.component.css',
})
export class BadgeStatsComponent {
  /** The catalog of the course: names and rules come from here. */
  readonly badges = input.required<BadgeCatalog[]>();
  /** One entry per badge of the catalog, from the backend. */
  readonly stats = input.required<BadgeStat[]>();
  /** The teacher asks to see the detail of a badge; carries its id. */
  readonly openBadge = output<string>();

  private readonly i18n = inject(I18nPort);

  /** One row per badge, the most earned first. */
  protected readonly rows = computed(() => {
    const lang = this.i18n.lang();
    const byId = new Map(this.stats().map(s => [s.badgeId, s]));
    return this.badges()
      .map(b => {
        const stat = byId.get(b.badgeId);
        const earned = stat?.earned ?? 0;
        const total = stat?.totalStudents ?? 0;
        return {
          badgeId: b.badgeId,
          name: badgeName(this.i18n, b),
          rule: badgeDescription(this.i18n, b),
          hidden: b.hidden === true,
          earned,
          total,
        };
      })
      .sort((x, y) => y.earned - x.earned || x.name.localeCompare(y.name, lang));
  });

  /** The badges that are on in the course: only these count for the health of the catalog. */
  private readonly active = computed(() => this.rows().filter(r => !r.hidden));

  /** Active students of the course; none means there is nothing to measure yet. */
  protected readonly totalStudents = computed(() => this.rows().find(r => r.total > 0)?.total ?? 0);
  /** Badges awarded, and how many could have been (every active badge for every student). */
  protected readonly delivered = computed(() =>
    this.active().reduce((sum, r) => sum + r.earned, 0),
  );
  protected readonly possible = computed(() => this.active().length * this.totalStudents());
  protected readonly percent = computed(() =>
    this.possible() === 0 ? 0 : Math.round((this.delivered() / this.possible()) * 100),
  );
  /** Badges per student, with one decimal and the separator of the language. */
  protected readonly average = computed(() =>
    (this.totalStudents() === 0 ? 0 : this.delivered() / this.totalStudents()).toLocaleString(
      this.i18n.lang(),
      { maximumFractionDigits: 1 },
    ),
  );

  protected readonly good = computed(
    () => this.active().filter(r => r.earned > 0 && r.earned >= r.total * GOOD_SHARE).length,
  );
  protected readonly none = computed(() => this.active().filter(r => r.earned === 0).length);
  protected readonly few = computed(() => this.active().length - this.good() - this.none());

  /** The badges nobody has earned first, then the ones few earn, the least earned first. */
  protected readonly review = computed(() => {
    const lang = this.i18n.lang();
    return this.active()
      .filter(r => r.earned === 0 || r.earned < r.total * GOOD_SHARE)
      .sort((x, y) => x.earned - y.earned || x.name.localeCompare(y.name, lang));
  });
}
