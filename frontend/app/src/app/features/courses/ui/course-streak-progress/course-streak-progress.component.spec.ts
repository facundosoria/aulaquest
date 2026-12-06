import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericButton, GenericProgress } from '@2026-p4-fe/ui';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { streakProgressFixture } from '../../data-access/course-streaks.testing';
import { courseStreakBlocks } from '../../data-access/course-streaks.view';
import { CourseStreakProgressComponent } from './course-streak-progress.component';

const es = spanishI18n();

describe('CourseStreakProgressComponent', () => {
  let fixture: ComponentFixture<CourseStreakProgressComponent>;
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseStreakProgressComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseStreakProgressComponent);
  });

  it('renders no blocks or empty state when all streaks are disabled', () => {
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent?.trim()).toBe('');
  });

  it('shows the three distinct engine streaks with real counts, rewards, boosts and accessible progress', () => {
    fixture.componentRef.setInput('blocks', courseStreakBlocks(streakProgressFixture()));
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    for (const kind of ['dailyGoal', 'daily', 'challenges'])
      expect(text).toContain(es.t(`courses.streaks.progress.${kind}`));
    expect(text).toContain(es.t('courses.streaks.progress.dailyCount', { count: 4, target: 3 }));
    expect(text).toContain(es.t('courses.streaks.progress.reward', { xp: 50, coins: 100 }));
    expect(text).toContain(es.t('courses.streaks.progress.boost', { percent: 5 }));
    expect(text).toContain(es.t('courses.streaks.progress.dailyNext', { count: 10 }));
    expect(fixture.debugElement.queryAll(By.directive(GenericProgress)).length).toBe(3);
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[role="progressbar"][aria-label]')
        .length,
    ).toBe(3);
  });

  it('hides disabled blocks and does not invent a next boost when there is none', () => {
    const progress = streakProgressFixture();
    progress.dailyGoal.enabled = false;
    progress.challenges.enabled = false;
    progress.daily.nextBoostAtDays = 0;
    progress.daily.claimedToday = true;
    fixture.componentRef.setInput('blocks', courseStreakBlocks(progress));
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(fixture.debugElement.queryAll(By.directive(GenericProgress)).length).toBe(1);
    expect(text).toContain(es.t('courses.streaks.progress.claimed'));
    expect(text).not.toContain(es.t('courses.streaks.progress.dailyGoal'));
    expect(text).not.toContain('Próximo aumento');
  });

  it('shows loading, then inline error and emits retry', () => {
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      es.t('courses.streaks.progress.loading'),
    );
    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('error', es.t('courses.streaks.progress.error'));
    fixture.detectChanges();
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
    (fixture.debugElement.query(By.directive(GenericButton)).nativeElement as HTMLElement)
      .querySelector('button')!
      .click();
    expect(retries).toBe(1);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
    fixture.componentRef.setInput('retryAllowed', false);
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(GenericButton))).toBeNull();
  });
});
