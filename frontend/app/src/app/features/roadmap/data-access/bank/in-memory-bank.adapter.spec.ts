import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MOCK_COURSE_LIFE_POLICY, type MockLifePolicy } from '../mocks/mock-life-policy';
import { InMemoryBankAdapter } from './in-memory-bank.adapter';

describe('InMemoryBankAdapter course life policy', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        InMemoryBankAdapter,
        {
          provide: MOCK_COURSE_LIFE_POLICY,
          useValue: (id: string): MockLifePolicy =>
            id === 'larger-course'
              ? { initialLives: 4, maxLives: 5 }
              : { initialLives: 1, maxLives: 1 },
        },
      ],
    });
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('initializes each course from its own explicit fixture policy', async () => {
    const adapter = TestBed.inject(InMemoryBankAdapter);
    const larger = firstValueFrom(adapter.getLives('stu-01', 'larger-course'));
    const smaller = firstValueFrom(adapter.getLives('stu-01', 'smaller-course'));
    await vi.advanceTimersByTimeAsync(200);
    expect(await larger).toBe(4);
    expect(await smaller).toBe(1);
  });

  it('buys exactly one life above three and stops at the configured course maximum', async () => {
    const adapter = TestBed.inject(InMemoryBankAdapter);
    const initial = firstValueFrom(adapter.getLives('stu-01', 'larger-course'));
    await vi.advanceTimersByTimeAsync(200);
    expect(await initial).toBe(4);
    const purchased = await firstValueFrom(adapter.buyLife('stu-01', 'larger-course', 300));
    expect(purchased).toMatchObject({ success: true, newLives: 5, newBalance: 2750 });
    expect(await firstValueFrom(adapter.getCoins('stu-01', 'larger-course'))).toBe(2750);
    const refused = await firstValueFrom(adapter.buyLife('stu-01', 'larger-course', 300));
    expect(refused).toMatchObject({ success: false, newLives: 5, newBalance: 2750 });
  });
});
