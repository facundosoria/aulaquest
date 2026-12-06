import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CohortCatalogSummaryState } from '../../data-access/catalog-summary.models';
import { courseBalance } from '../../data-access/course-balance';
import { MarketplaceService } from '../../data-access/marketplace.service';
import { VitrinaCardComponent } from '../../ui/vitrina-card';

/**
 * One course of the student's market picker. Container of
 * the same vitrina card as the professor, populated from the student's catalog
 * and course coin balance. The entry action opens the student's market without
 * management controls.
 */
@Component({
  selector: 'app-shop-course-item',
  standalone: true,
  imports: [VitrinaCardComponent],
  template: `
    <app-vitrina-card
      [cohort]="cohort()"
      [view]="view()"
      [summary]="summary()"
      [balance]="balance()"
      [enterMode]="true"
    />
  `,
  styleUrl: './shop-course-item.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ShopCourseItemComponent {
  /** A page of one: the server counts the published offers, nothing else is downloaded. */
  private readonly total = inject(MarketplaceService).catalogTotal(() => this.cohort().id);
  private readonly accounting = inject(AccountingService);

  readonly cohort = input.required<CourseCohortItem>();
  readonly view = input<'cards' | 'list'>('cards');

  /** Student's coins in this course: `undefined` while loading, `null` when unavailable. */
  readonly balance = computed(() =>
    courseBalance(this.accounting.userAccounting, this.cohort().id),
  );

  /** `undefined` while loading, `null` when the catalog failed. */
  readonly summary = computed<CohortCatalogSummaryState>(() => {
    if (this.total.error()) return null;
    const page = this.total.value();
    if (page === undefined) return undefined;
    return {
      courseId: this.cohort().id,
      activeOffers: page.page.totalElements,
      inactiveOffers: 0,
      lastUpdatedAt: null,
    };
  });
}
