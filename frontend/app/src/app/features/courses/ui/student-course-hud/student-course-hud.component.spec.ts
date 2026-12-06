import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentCourseStats } from '../../data-access/student-courses.models';
import { StudentCourseHudComponent } from './student-course-hud.component';

const STATS: StudentCourseStats = {
  xp: 120,
  coins: 1500,
  lives: 2,
  maxLives: 3,
  level: 4,
  currentXp: 30,
  levelXp: 120,
};

describe('StudentCourseHudComponent', () => {
  let fixture: ComponentFixture<StudentCourseHudComponent>;
  let host: HTMLElement;
  let settings: SystemSettingsStub;

  function render(stats: StudentCourseStats, layout: 'row' | 'grid'): void {
    fixture.componentRef.setInput('stats', stats);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('layout', layout);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    settings = createSystemSettingsStub();
    await TestBed.configureTestingModule({
      imports: [StudentCourseHudComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: settings },
        provideRouter([]),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(StudentCourseHudComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('shows lives, coins in the active locale and the level progress', () => {
    render(STATS, 'grid');

    expect(host.textContent).toContain('2/3');
    expect(host.textContent).toContain('1.500');
    expect(host.textContent).toContain('30/120 XP');
    const fill = host.querySelector<HTMLElement>('.xp-fill');
    expect(fill?.style.width).toBe('25%');
  });

  it('re-formats coins and XP when the admin changes the number locale (SYS-04)', () => {
    render({ xp: 2500, coins: 1500, lives: 3, maxLives: 3 }, 'grid');
    expect(host.querySelector('.xp-text')?.textContent).toBe('2.500 XP');

    settings.settings.update(current => ({ ...current, numberLocale: 'en-US' }));
    fixture.detectChanges();

    expect(host.textContent).toContain('1,500');
    expect(host.querySelector('.xp-text')?.textContent).toBe('2,500 XP');
  });

  it('shows simple XP text when the course reports no XP metrics', () => {
    render({ xp: null, coins: 0, lives: 3, maxLives: 3 }, 'grid');

    expect(host.querySelector('.xp-item')).toBeNull();
    expect(host.querySelector('.xp-text')?.textContent).toBe('0 XP');

    render({ xp: 250, coins: 0, lives: 3, maxLives: 3 }, 'grid');
    expect(host.querySelector('.xp-text')?.textContent).toBe('250 XP');
  });
});
