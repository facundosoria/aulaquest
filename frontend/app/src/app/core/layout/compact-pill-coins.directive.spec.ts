import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { GenericCoursePill } from '@2026-p4-fe/ui';
import { CompactPillCoinsDirective, formatCompactCoinCount } from './compact-pill-coins.directive';

describe('formatCompactCoinCount', () => {
  it('returns null when coins are missing, non-finite, or below 1,000', () => {
    expect(formatCompactCoinCount(null)).toBeNull();
    expect(formatCompactCoinCount(undefined)).toBeNull();
    expect(formatCompactCoinCount(Number.NaN)).toBeNull();
    expect(formatCompactCoinCount(Number.POSITIVE_INFINITY)).toBeNull();
    expect(formatCompactCoinCount(-50)).toBeNull();
    expect(formatCompactCoinCount(0)).toBeNull();
    expect(formatCompactCoinCount(999)).toBeNull();
  });

  for (const [coins, expected] of [
    [1_000, '1K'],
    [1_234, '1.2K'],
    [9_999, '9.9K'],
    [10_000, '10K'],
    [12_345, '12.3K'],
    [999_999, '999.9K'],
    [1_000_000, '1M'],
    [1_000_010, '1M'],
    [1_700_000, '1.7M'],
    [1_000_000_000, '1B'],
  ] as const) {
    it(`abbreviates ${coins} as ${expected} without rounding up thresholds`, () => {
      expect(formatCompactCoinCount(coins)).toBe(expected);
    });
  }
});

@Component({
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCoursePill, CompactPillCoinsDirective],
  template: `
    <generic-course-pill
      courseName="Bases de Datos 2026"
      [level]="2"
      [lives]="3"
      [coins]="coins()"
      [appCompactPillCoins]="coins()"
    />
  `,
})
class CompactCoinsHostComponent {
  readonly coins = signal<number | null>(null);
}

describe('CompactPillCoinsDirective', () => {
  it('sets data-compact-coins on .stat.coins while keeping the exact aria-label', () => {
    const fixture = TestBed.createComponent(CompactCoinsHostComponent);
    const host = fixture.componentInstance;
    const root = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();

    expect(root.querySelector('.stat.coins')).toBeNull();

    host.coins.set(1_000_010);
    fixture.detectChanges();

    const coinsEl = root.querySelector<HTMLElement>('.stat.coins');
    const button = root.querySelector<HTMLButtonElement>('button.pill');
    expect(coinsEl?.dataset['compactCoins']).toBe('1M');
    expect(button?.getAttribute('aria-label')).toContain('1000010 monedas');

    host.coins.set(1_250);
    fixture.detectChanges();
    expect(coinsEl?.dataset['compactCoins']).toBe('1.2K');

    host.coins.set(500);
    fixture.detectChanges();
    expect(coinsEl?.dataset['compactCoins']).toBeUndefined();
  });
});
