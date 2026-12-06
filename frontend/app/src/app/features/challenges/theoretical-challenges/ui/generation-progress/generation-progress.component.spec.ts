import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  GenerationProgressComponent,
  PROGRESS_CEILING,
  QUEUED_CEILING,
  progressPercent,
} from './generation-progress.component';

describe('progressPercent', () => {
  it('starts at zero and rises without ever reaching 100', () => {
    expect(progressPercent(0, 'GENERATING')).toBe(0);
    expect(progressPercent(30, 'GENERATING')).toBeGreaterThan(0);
    expect(progressPercent(10_000, 'GENERATING')).toBe(PROGRESS_CEILING);
  });

  it('rises fast at first and slower afterwards', () => {
    const first = progressPercent(30, 'GENERATING') - progressPercent(0, 'GENERATING');
    const later = progressPercent(330, 'GENERATING') - progressPercent(300, 'GENERATING');
    expect(first).toBeGreaterThan(later);
  });

  it('holds back while the request waits in the queue', () => {
    expect(progressPercent(10_000, 'PENDING')).toBe(QUEUED_CEILING);
  });
});

describe('GenerationProgressComponent', () => {
  let fixture: ComponentFixture<GenerationProgressComponent>;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GenerationProgressComponent);
    fixture.componentRef.setInput('status', 'GENERATING');
  });

  afterEach(() => vi.useRealTimers());

  const bar = (): HTMLElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('[role="progressbar"]')!;

  it('shows its percentage and keeps climbing as time passes', () => {
    fixture.detectChanges();
    expect(bar().getAttribute('aria-valuenow')).toBe('0');

    vi.advanceTimersByTime(60_000);
    fixture.detectChanges();
    const value = Number(bar().getAttribute('aria-valuenow'));
    expect(value).toBeGreaterThan(30);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(`${value}%`);
  });

  it('stops at 99 % however long it takes', () => {
    fixture.detectChanges();
    vi.advanceTimersByTime(3_600_000);
    fixture.detectChanges();
    expect(bar().getAttribute('aria-valuenow')).toBe('99');
  });

  it('keeps its place for a request made a while ago', () => {
    fixture.componentRef.setInput('createdAt', new Date(Date.now() - 120_000).toISOString());
    fixture.detectChanges();
    vi.advanceTimersByTime(1000);
    fixture.detectChanges();
    expect(Number(bar().getAttribute('aria-valuenow'))).toBeGreaterThan(60);
  });
});
