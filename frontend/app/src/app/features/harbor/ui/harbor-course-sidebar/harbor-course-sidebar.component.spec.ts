import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { describe, expect, it, vi, beforeEach } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { StudentCourse } from '../../../courses/data-access/student-courses.models';
import { HarborCourseSidebarComponent } from './harbor-course-sidebar.component';

function makeStudentCourse(overrides: Partial<StudentCourse> = {}): StudentCourse {
  return {
    id: 'c-1',
    name: 'Programación IV',
    description: 'Desarrollo avanzado de software',
    subject: 'Programación IV',
    period: '1/3/2026 – 30/6/2026',
    startDate: '2026-03-01',
    endDate: '2026-06-30',
    active: true,
    status: 'ACTIVE',
    color: '#3b82f6',
    modality: 'VIRTUAL',
    stats: {
      lives: 3,
      maxLives: 5,
      coins: 450,
      xp: 120,
      level: 2,
      currentXp: 120,
      levelXp: 200,
    },
    ...overrides,
  };
}

describe('HarborCourseSidebarComponent', () => {
  let fixture: ComponentFixture<HarborCourseSidebarComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HarborCourseSidebarComponent],
      providers: [provideFakeI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(HarborCourseSidebarComponent);
  });

  it('shows the empty state when the student has no courses', () => {
    fixture.componentRef.setInput('courses', []);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('courses.harbor.sidebar.emptyTitle');
  });

  it('lists the course cards and emits courseOpened when one is opened', () => {
    fixture.componentRef.setInput('courses', [makeStudentCourse()]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Programación IV');

    const courseOpenedSpy = vi.fn();
    fixture.componentInstance.courseOpened.subscribe(courseOpenedSpy);

    root
      .querySelector('app-harbor-course-card a[href]')!
      .dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    expect(courseOpenedSpy).toHaveBeenCalledWith('c-1');
  });

  it('shows the error callout and emits retryRequested when hasError is true', () => {
    fixture.componentRef.setInput('hasError', true);
    fixture.detectChanges();

    const retrySpy = vi.fn();
    fixture.componentInstance.retryRequested.subscribe(retrySpy);

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('courses.harbor.sidebar.loadErrorTitle');

    const retryBtn = root.querySelector<HTMLElement>('generic-callout generic-button');
    retryBtn?.click();
    expect(retrySpy).toHaveBeenCalledOnce();
  });

  it('hides the panel from assistive tech in editor mode', () => {
    fixture.componentRef.setInput('courses', [makeStudentCourse()]);
    fixture.componentRef.setInput('editorHidden', true);
    fixture.detectChanges();

    const aside = (fixture.nativeElement as HTMLElement).querySelector('aside');
    expect(aside?.getAttribute('aria-hidden')).toBe('true');
  });

  it('makes the hidden panel non-focusable via inert', () => {
    fixture.componentRef.setInput('courses', [makeStudentCourse()]);
    fixture.componentRef.setInput('editorHidden', true);
    fixture.detectChanges();

    const aside = (fixture.nativeElement as HTMLElement).querySelector('aside');
    expect(aside?.hasAttribute('inert')).toBe(true);
    for (const button of [...(aside?.querySelectorAll('button') ?? [])]) {
      expect(button.closest('[inert]')).not.toBeNull();
    }

    fixture.componentRef.setInput('editorHidden', false);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('aside')?.hasAttribute('inert'),
    ).toBe(false);
  });

  it('toggles mobile drawer state and updates accessibility attributes', () => {
    fixture.componentRef.setInput('courses', [makeStudentCourse()]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const aside = root.querySelector('aside');
    const toggleBtn = root.querySelector<HTMLButtonElement>('button.sidebar-mobile-toggle');

    expect(aside?.classList.contains('is-mobile-collapsed')).toBe(true);
    expect(toggleBtn?.getAttribute('aria-expanded')).toBe('false');

    toggleBtn?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.mobileExpanded()).toBe(true);
    expect(aside?.classList.contains('is-mobile-collapsed')).toBe(false);
    expect(toggleBtn?.getAttribute('aria-expanded')).toBe('true');

    toggleBtn?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.mobileExpanded()).toBe(false);
    expect(aside?.classList.contains('is-mobile-collapsed')).toBe(true);
    expect(toggleBtn?.getAttribute('aria-expanded')).toBe('false');
  });
});
