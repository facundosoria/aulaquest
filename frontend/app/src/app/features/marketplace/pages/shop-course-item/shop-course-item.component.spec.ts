import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { UserAccounting } from '../../../accounting/data-access/accounting.models';
import { CohortRole, CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { MarketplaceService } from '../../data-access/marketplace.service';
import { catalogPage } from '../../data-access/catalog-page.testing';
import { ShopCourseItemComponent } from './shop-course-item.component';

function cohort(overrides: Partial<CourseCohortItem> = {}): CourseCohortItem {
  return {
    id: 'c-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    professorRole: CohortRole.Professor,
    ...overrides,
  };
}

function offer(id: number, coinPrice: number): MarketplaceOffer {
  return {
    id,
    courseId: 'c-1',
    templateId: `t-${id}`,
    itemType: 'SHIELD',
    name: `Oferta ${id}`,
    coinPrice,
    limitedStock: false,
  };
}

function accounting(coinsByCourse: Record<string, number>): UserAccounting {
  return {
    userId: 'u-1',
    courses: Object.entries(coinsByCourse).map(([courseId, coins]) => ({ courseId, coins })),
  } as unknown as UserAccounting;
}

describe('ShopCourseItemComponent', () => {
  let fixture: ComponentFixture<ShopCourseItemComponent>;
  let catalog: ReturnType<typeof vi.fn>;

  const catalogValue = signal<ReturnType<typeof catalogPage<MarketplaceOffer>> | undefined>(
    undefined,
  );
  const catalogError = signal<unknown>(undefined);
  const accountingValue = signal<UserAccounting | undefined>(undefined);
  const accountingError = signal<unknown>(undefined);

  function text(selector: string): string {
    const node = (fixture.nativeElement as HTMLElement).querySelector(selector);
    return node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  }

  beforeEach(async () => {
    catalogValue.set(undefined);
    catalogError.set(undefined);
    accountingValue.set(undefined);
    accountingError.set(undefined);
    catalog = vi.fn(() => ({ value: catalogValue.asReadonly(), error: catalogError.asReadonly() }));

    await TestBed.configureTestingModule({
      imports: [ShopCourseItemComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: MarketplaceService, useValue: { catalogTotal: catalog } },
        {
          provide: AccountingService,
          useValue: {
            userAccounting: {
              value: accountingValue.asReadonly(),
              error: accountingError.asReadonly(),
            },
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ShopCourseItemComponent);
    fixture.componentRef.setInput('cohort', cohort());
    fixture.detectChanges();
  });

  it('opens the course market from a focusable CTA link in both card and list views', () => {
    for (const view of ['cards', 'list']) {
      fixture.componentRef.setInput('view', view);
      fixture.detectChanges();

      const link = (fixture.nativeElement as HTMLElement).querySelector('.vit-foot a, .vit-action');
      expect(link?.getAttribute('href')).toBe('/courses/c-1/market');
      expect(link?.getAttribute('tabindex')).toBeNull();
      expect(link?.textContent).toContain('Entrar a la tienda');
    }
  });
  it('asks only the offer count of its own course, once', () => {
    expect(catalog).toHaveBeenCalledTimes(1);
    const courseId = catalog.mock.calls[0]?.[0] as () => string;
    expect(courseId()).toBe('c-1');
  });

  it('keeps the summary empty while the catalog loads', () => {
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.vit-stock')?.textContent?.trim(),
    ).toBe('');
    expect(text('.vit-wallet')).toBe('');
  });

  it('shows the course offer count and the student coin balance for that course', () => {
    catalogValue.set(catalogPage([offer(1, 50)], { total: 2, size: 1 }));
    accountingValue.set(accounting({ 'c-1': 120, 'c-2': 9999 }));
    fixture.detectChanges();

    expect(fixture.componentInstance.summary()?.activeOffers).toBe(2);
    expect(text('.vit-wallet')).toContain('120 monedas');
    expect(text('.vit-wallet')).not.toContain('9.999');
  });

  it('keeps the market entry available when the catalog fails', () => {
    catalogError.set(new Error('market down'));
    accountingValue.set(accounting({ 'c-1': 120 }));
    fixture.detectChanges();

    expect(fixture.componentInstance.summary()).toBeNull();
    expect(text('.vit-wallet')).toContain('120 monedas');
    expect(text('.vit-foot')).toContain('Entrar a la tienda');
  });

  it('shows catalog figures independently of accounting', () => {
    catalogValue.set(catalogPage([offer(1, 50)], { size: 1 }));
    accountingError.set(new Error('accounting down'));
    fixture.detectChanges();

    expect(text('.vit-wallet')).toContain('—');
    // The catalog loaded fine, so its line still says what is on sale.
    expect(fixture.componentInstance.summary()?.activeOffers).toBe(1);

    accountingError.set(undefined);
    accountingValue.set(accounting({ 'c-1': 0, 'c-2': 10 }));
    fixture.detectChanges();

    expect(text('.vit-wallet')).toContain('0 monedas');
  });

  it('uses "Entrar a la tienda" consistently even when the course has no offers', () => {
    catalogValue.set(catalogPage([], { size: 1 }));
    accountingError.set(new Error('accounting down'));
    fixture.detectChanges();

    expect(fixture.componentInstance.summary()?.activeOffers).toBe(0);
    expect(text('.vit-foot')).toContain('Entrar a la tienda');
  });

  it('tells the student the course has no offers, not that they did not publish any', () => {
    catalogValue.set(catalogPage([], { size: 1 }));
    fixture.detectChanges();

    expect(text('.vit-stock')).toContain('Todavía no hay ofertas en este curso');
    expect(text('.vit-stock')).not.toContain('publicaste');
  });
});
