import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttemptReviewSessionStatus } from '../../../practical-challenges/data-access/attempt-review-package.models';
import { ReviewSessionBarComponent } from './review-session-bar.component';

const NOW = Date.parse('2026-11-20T12:00:00Z');

const session = (
  overrides: Partial<AttemptReviewSessionStatus> = {},
): AttemptReviewSessionStatus => ({
  active: true,
  expiresAt: new Date(NOW + 2 * 60 * 60 * 1_000).toISOString(),
  extendableAt: new Date(NOW + 105 * 60 * 1_000).toISOString(),
  canExtend: false,
  maxExpiresAt: new Date(NOW + 4 * 60 * 60 * 1_000).toISOString(),
  ...overrides,
});

describe('ReviewSessionBarComponent', () => {
  let fixture: ComponentFixture<ReviewSessionBarComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReviewSessionBarComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ReviewSessionBarComponent);
  });

  const render = (status: AttemptReviewSessionStatus, now = NOW): HTMLElement => {
    fixture.componentRef.setInput('status', status);
    fixture.componentRef.setInput('now', now);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('counts down and hides the extension before its last minutes', () => {
    const host = render(session());
    const bar = host.querySelector('.session-bar');
    expect(bar).not.toBeNull();
    expect(bar?.textContent).toContain('Revisión abierta · vence en 2 h 0 min');
    expect(bar?.querySelector('.session-bar-action')).toBeNull();
    expect(bar?.querySelector('.session-bar-cap')).toBeNull();
  });

  it('offers the extension only inside the last-minutes window', () => {
    const host = render(
      session({
        expiresAt: new Date(NOW + 10 * 60 * 1_000).toISOString(),
        extendableAt: new Date(NOW - 5 * 60 * 1_000).toISOString(),
        canExtend: true,
      }),
    );
    const bar = host.querySelector('.session-bar');
    expect(bar?.classList).toContain('session-bar-warning');
    expect(bar?.querySelector('.session-bar-action')).not.toBeNull();
  });

  it('shows nothing once the token reached zero, even if the last poll allowed extending', () => {
    const host = render(
      session({
        expiresAt: new Date(NOW).toISOString(),
        extendableAt: new Date(NOW - 15 * 60 * 1_000).toISOString(),
        canExtend: true,
      }),
    );
    expect(host.querySelector('.session-bar')).toBeNull();
  });

  it('says the maximum was reached when the last minutes cannot extend', () => {
    const host = render(
      session({
        expiresAt: new Date(NOW + 10 * 60 * 1_000).toISOString(),
        extendableAt: new Date(NOW - 5 * 60 * 1_000).toISOString(),
        canExtend: false,
      }),
    );
    const bar = host.querySelector('.session-bar');
    expect(bar?.querySelector('.session-bar-action')).toBeNull();
    expect(bar?.querySelector('.session-bar-cap')?.textContent).toContain('Máximo alcanzado');
  });
});
