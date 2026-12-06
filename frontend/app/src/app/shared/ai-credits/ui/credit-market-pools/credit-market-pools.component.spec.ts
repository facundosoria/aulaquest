import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  CreditMarketPoolDetail,
  CreditMarketPoolRow,
} from '../../data-access/credit-market-pool.models';
import {
  type CreditMarketPoolsPage,
  type CreditPoolReplenishRequest,
  CreditMarketPoolsComponent,
} from './credit-market-pools.component';

/**
 * A pool of 5 000-credit packages: 225 000 still committed (200 000 free, 25 000 reserved) and
 * 25 000 delivered, so the total quota is 250 000 and 5 packages were sold.
 */
const POOL: CreditMarketPoolRow = {
  poolId: '11111111-2222-4333-8444-555555555555',
  offerId: '42',
  kind: 'DIRECT',
  state: 'OPEN',
  packageCredits: '5000',
  packagesAvailable: '40',
  available: '200000',
  reserved: '25000',
  restricted: '0',
  delivered: '25000',
  allocated: '225000',
  version: 3,
  replenishable: true,
};

/** A ready page with the given pools. */
function ready(
  pools: CreditMarketPoolRow[],
  page: Partial<{ total: number; offset: number; limit: number }> = {},
): CreditMarketPoolDetail {
  return { kind: 'ready', pools, total: pools.length, offset: 0, limit: 12, ...page };
}

describe('CreditMarketPoolsComponent', () => {
  let fixture: ComponentFixture<CreditMarketPoolsComponent>;

  function show(
    detail: CreditMarketPoolDetail,
    inputs: Partial<{
      canWrite: boolean;
      createLink: string[] | null;
      distributable: string | null;
    }> = {},
  ): HTMLElement {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [CreditMarketPoolsComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(CreditMarketPoolsComponent);
    fixture.componentRef.setInput('detail', detail);
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? true);
    fixture.componentRef.setInput('createLink', inputs.createLink ?? null);
    fixture.componentRef.setInput('distributable', inputs.distributable ?? '500000');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }
  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  }
  function buttons(): HTMLButtonElement[] {
    return [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')];
  }
  function button(label: string): HTMLButtonElement | undefined {
    return buttons().find(b => b.textContent?.trim() === label);
  }

  it('shows one card per pool with its package, quota, availability and packages sold', () => {
    const host = show(ready([POOL, { ...POOL, poolId: 'p2', packageCredits: '1000' }]));
    expect(host.querySelectorAll('ul.cards > li')).toHaveLength(2);
    expect(host.querySelector('ul.cards')?.getAttribute('role')).toBe('list');
    expect(text()).toContain('Paquete de 5.000 créditos');
    // Total quota = allocated + delivered; available as sent; sold = delivered ÷ package.
    expect(text()).toContain('Cupo total: 250.000 créditos');
    expect(text()).toContain('200.000');
    expect(text()).toContain('/ 250.000');
    expect(text()).toContain('5 paquetes');
    // The second card: 25 000 delivered in 1 000-credit packages.
    expect(text()).toContain('Paquete de 1.000 créditos');
    expect(text()).toContain('25 paquetes');
    // No technical columns or offer ids.
    expect(text()).not.toContain('Reservado');
    expect(text()).not.toContain('42');
  });

  it('marks a pool that is not open with a badge, never an open one', () => {
    show(ready([POOL, { ...POOL, poolId: 'p2', state: 'CLOSED', replenishable: false }]));
    const badges = [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-badge')];
    expect(badges.map(b => b.textContent?.trim())).toEqual(['Cerrado']);
  });

  it('lets a teacher who writes extend a quota with the version read', () => {
    show(ready([POOL]));
    const sent: CreditPoolReplenishRequest[] = [];
    fixture.componentInstance.replenish.subscribe(request => sent.push(request));
    button('Ampliar cupo')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.openPool()).toBe(POOL.poolId);
    fixture.componentInstance.packages.set('10');
    fixture.detectChanges();
    expect(text()).toContain('Vas a sumar 50.000 créditos al cupo.');
    (fixture.nativeElement as HTMLElement)
      .querySelector('form')
      ?.dispatchEvent(new Event('submit'));
    expect(sent).toEqual([
      {
        poolId: POOL.poolId,
        offerId: '42',
        additionalPackages: 10,
        expectedVersion: 3,
        addedCredits: '50000',
      },
    ]);
  });

  it('checks the packages live against the available credits and never sends more', () => {
    show(ready([POOL]), { distributable: '30000' });
    const sent: CreditPoolReplenishRequest[] = [];
    fixture.componentInstance.replenish.subscribe(request => sent.push(request));
    fixture.componentInstance.openReplenish(POOL.poolId);
    fixture.componentInstance.packages.set('7');
    fixture.detectChanges();
    expect(fixture.componentInstance.packagesError()).toBe(
      'Vas a sumar 35.000 créditos y el curso tiene 30.000 disponibles. Bajá la cantidad de paquetes.',
    );
    // The button stays enabled (standard); submitting shows the error instead of sending.
    expect(button('Ampliar')?.disabled).toBe(false);
    fixture.componentInstance.submit(fixture.componentInstance.cards()[0]);
    expect(sent).toEqual([]);
    fixture.componentInstance.packages.set('6');
    fixture.detectChanges();
    expect(fixture.componentInstance.packagesError()).toBe('');
  });

  it('asks for a whole number of packages and says an empty field only on submit', () => {
    show(ready([POOL]));
    const page = fixture.componentInstance;
    page.openReplenish(POOL.poolId);
    page.packages.set('1.5');
    expect(page.packagesError()).toContain('número entero de paquetes');
    page.packages.set('');
    expect(page.packagesError()).toBe('');
    page.submit(page.cards()[0]);
    expect(page.packagesError()).toBe('Ingresá cuántos paquetes querés sumar.');
  });

  it('keeps the form while the host sends, closes it once applied and shows a failure inside', () => {
    show(ready([POOL]));
    const page = fixture.componentInstance;
    page.openReplenish(POOL.poolId);
    page.packages.set('2');
    fixture.componentRef.setInput('replenishing', POOL.poolId);
    fixture.detectChanges();
    expect(button('Ampliando…')?.disabled).toBe(true);
    fixture.componentRef.setInput('replenishing', null);
    fixture.componentRef.setInput('outcome', {
      poolId: POOL.poolId,
      error: 'El cupo cambió mientras lo editabas.',
      at: 1,
    });
    fixture.detectChanges();
    expect(text()).toContain('El cupo cambió mientras lo editabas.');
    expect(page.openPool()).toBe(POOL.poolId);
    fixture.componentRef.setInput('outcome', { poolId: POOL.poolId, error: '', at: 2 });
    fixture.detectChanges();
    expect(page.openPool()).toBeNull();
    expect(page.dirty()).toBe(false);
  });

  it('offers no action to a read-only teacher or on a pool that cannot grow', () => {
    show(ready([POOL]), { canWrite: false, createLink: ['/courses', 'c', 'market', 'publish'] });
    expect(button('Ampliar cupo')).toBeUndefined();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-create-pool]')).toBeNull();
    show(ready([{ ...POOL, replenishable: false }]));
    expect(button('Ampliar cupo')).toBeUndefined();
  });

  it('links to Market to create a package, from the header or from the empty state', () => {
    const link = ['/courses', 'course-1', 'market', 'publish'];
    let host = show(ready([POOL]), { createLink: link });
    expect(host.querySelector('[data-create-pool]')?.getAttribute('href')).toBe(
      '/courses/course-1/market/publish?type=AI_CREDITS',
    );
    host = show(ready([]), { createLink: link });
    expect(text()).toContain('Todavía no hay paquetes de créditos en Mercado');
    const empty = host.querySelector('generic-empty-state [data-create-pool]');
    expect(empty?.textContent?.trim()).toBe('Crear paquete en Mercado');
    expect(empty?.getAttribute('href')).toBe('/courses/course-1/market/publish?type=AI_CREDITS');
  });

  it('pages the cards on the server, 12 at a time, and hides the pager on one page', () => {
    show(ready([POOL]));
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-pagination')).toBeNull();
    show(ready([POOL], { total: 30, offset: 12 }));
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-pagination'),
    ).not.toBeNull();
    const pages: CreditMarketPoolsPage[] = [];
    fixture.componentInstance.pageChange.subscribe(page => pages.push(page));
    fixture.componentInstance.goTo(2);
    expect(pages).toEqual([{ offset: 24, limit: 12 }]);
  });

  it('shows loading, a retryable failure and a denial without technical codes', () => {
    const host = show({ kind: 'loading' });
    expect(host.querySelector('.pools')?.getAttribute('aria-busy')).toBe('true');
    expect(host.querySelectorAll('generic-skeleton')).toHaveLength(12);
    show({ kind: 'failed' });
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
    expect(text()).toContain('No pudimos mostrar los paquetes');
    button('Reintentar')?.click();
    expect(retried).toBe(1);
    show({ kind: 'forbidden' });
    expect(text()).toContain('No tenés acceso a los paquetes de Mercado de este curso.');
    expect(button('Reintentar')).toBeUndefined();
    expect(text()).not.toMatch(/40[34]/);
  });
});
