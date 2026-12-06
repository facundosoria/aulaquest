import { vi } from 'vitest';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { FakeResizeObserver } from '../../../../core/testing/fake-resize-observer';
import {
  CohortProfessorNavComponent,
  PROFESSOR_COURSE_TABS,
  studentCourseTabs,
} from './cohort-professor-nav.component';

@Component({ standalone: true, template: '' })
class DummyRouteComponent {}

@Component({
  imports: [CohortProfessorNavComponent],
  template: `
    <app-cohort-professor-nav cohortId="cohort-1" [aiEnabled]="cohort().aiEnabled" />
  `,
})
class PendingAiHost {
  readonly cohort = signal({ aiEnabled: false, aiRequestedAt: '2026-10-24T05:20:15Z' });
}

describe('CohortProfessorNavComponent', () => {
  let fixture: ComponentFixture<CohortProfessorNavComponent>;
  let router: Router;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortProfessorNavComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([
          { path: 'courses/:cohortId/ai-consumption/calibration', component: DummyRouteComponent },
          { path: 'courses/:cohortId/ai-consumption/providers', component: DummyRouteComponent },
          { path: 'courses/:cohortId/ai-consumption/models', component: DummyRouteComponent },
          {
            path: 'o/:org/courses/:cohortId/ai-consumption/models',
            component: DummyRouteComponent,
          },
          {
            path: 'courses/:cohortId/ai-consumption/calibration/runs/:runId',
            component: DummyRouteComponent,
          },
          { path: 'courses/:cohortId/general', component: DummyRouteComponent },
          { path: 'courses/:cohortId/dashboard', component: DummyRouteComponent },
          { path: 'courses/:cohortId/participants', component: DummyRouteComponent },
          { path: 'courses/:cohortId/community', component: DummyRouteComponent },
          // The nested screens of the community (posts, editor, moderation).
          { path: 'courses/:cohortId/community/**', component: DummyRouteComponent },
          { path: 'courses/:cohortId/settings', component: DummyRouteComponent },
          { path: 'courses/:cohortId/parameters', component: DummyRouteComponent },
        ]),
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(CohortProfessorNavComponent);
    fixture.componentRef.setInput('cohortId', 'test-cohort-123');
    fixture.componentRef.setInput('aiEnabled', true);
    fixture.detectChanges();
  });

  it('renders the main navigation with the administration screens removed from tabs', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const links = compiled.querySelectorAll('a.nav-link');
    const hrefs = Array.from(links).map(link => link.getAttribute('href'));

    expect(links.length).toBe(8);
    expect(hrefs).toContain('/courses/test-cohort-123/general');
    expect(hrefs).toContain('/courses/test-cohort-123/participants');
    expect(hrefs).toContain('/courses/test-cohort-123/community');
    expect(hrefs).toContain('/courses/test-cohort-123/ai-consumption/providers');
    expect(hrefs).not.toContain('/courses/test-cohort-123/settings');
    expect(hrefs).not.toContain('/courses/test-cohort-123/groups');
    expect(hrefs).not.toContain('/courses/test-cohort-123/parameters');
    // The bank moved to the "Administrar curso" menu of the header.
    expect(hrefs).not.toContain('/courses/test-cohort-123/question-bank');

    expect(compiled.textContent).toContain('Asistencias');
    expect(compiled.textContent).toContain('Calificaciones');
    expect(compiled.textContent).toContain('Comunidad');
    expect(compiled.textContent).not.toContain('Banco de preguntas');
    expect(compiled.textContent).toContain('IA');
    expect(compiled.textContent).not.toContain('Chat');
    expect(compiled.textContent).not.toContain('Invitaciones');
    expect(compiled.textContent).not.toContain('Padrón de Alumnos');
  });

  it('links the Market tab to the course market and hides it when read-only or archived', () => {
    const el = fixture.nativeElement as HTMLElement;
    const hrefs = (): (string | null)[] =>
      Array.from(el.querySelectorAll('a.nav-link')).map(link => link.getAttribute('href'));

    expect(hrefs()).toContain('/courses/test-cohort-123/market');

    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();
    expect(hrefs()).not.toContain('/courses/test-cohort-123/market');

    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('isArchived', true);
    fixture.detectChanges();
    expect(hrefs()).not.toContain('/courses/test-cohort-123/market');
  });

  it('keeps the navigation accessible and shows AI when disabled', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('nav')?.getAttribute('aria-label')).toBe('Navegación del curso');
    compiled.querySelectorAll<HTMLAnchorElement>('a.nav-link').forEach(link => {
      expect(link.getAttribute('role')).toBe('menuitem');
      expect(link.getAttribute('aria-label')).toBeTruthy();
      expect(link.tabIndex).toBeGreaterThanOrEqual(0);
    });

    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('a[href$="/ai-consumption/providers"]'),
    ).not.toBeNull();
  });

  it('hides the tabs the member cannot open', () => {
    fixture.componentRef.setInput('hiddenTabs', ['general', 'attendance', 'question-bank']);
    fixture.detectChanges();

    const hrefs = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('a.nav-link'),
    ).map(link => link.getAttribute('href'));

    expect(hrefs).not.toContain('/courses/test-cohort-123/general');
    expect(hrefs).not.toContain('/courses/test-cohort-123/attendance');
    expect(hrefs).not.toContain('/courses/test-cohort-123/question-bank');
    expect(hrefs).toContain('/courses/test-cohort-123/participants');
    expect(hrefs).toContain('/courses/test-cohort-123/grades');
  });

  it('shows student navigation with progress, ranking, market and community', () => {
    fixture.componentRef.setInput('isStudent', true);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const hrefs = Array.from(compiled.querySelectorAll<HTMLAnchorElement>('a.nav-link')).map(link =>
      link.getAttribute('href'),
    );

    expect(hrefs).toEqual([
      '/courses/test-cohort-123/general',
      '/courses/test-cohort-123/notebook',
      '/courses/test-cohort-123/progress',
      '/courses/test-cohort-123/ranking',
      '/courses/test-cohort-123/market',
      '/courses/test-cohort-123/community',
      '/courses/test-cohort-123/my-ai-credits',
    ]);
    expect(compiled.textContent).toContain('Mi cuaderno');
    expect(compiled.textContent).toContain('Mi progreso');
    expect(compiled.textContent).toContain('Comunidad');
    expect(compiled.textContent).toContain('Mis créditos de IA');
    expect(hrefs.some(href => href?.endsWith('/ai-consumption'))).toBe(false);
  });

  it('offers the student the notebook between General and Mi progreso, only with AI enabled', () => {
    fixture.componentRef.setInput('isStudent', true);
    fixture.detectChanges();
    const labels = () =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('a.nav-link .nav-label'),
      ).map(label => label.textContent?.trim());
    expect(labels().slice(0, 3)).toEqual(['General', 'Mi cuaderno', 'Mi progreso']);

    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();
    expect(labels()).not.toContain('Mi cuaderno');
  });

  it('never offers the notebook to the professor', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('a[href$="/notebook"]')).toBeNull();
  });

  it('offers the student their AI credits only in a course with AI enabled', () => {
    fixture.componentRef.setInput('isStudent', true);
    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('a[href$="/my-ai-credits"]'),
    ).toBeNull();
  });

  it('shows enabled AI with its accessible status and updates without navigation', () => {
    const host = fixture.nativeElement as HTMLElement;
    const link = host.querySelector<HTMLAnchorElement>('a[href$="/ai-consumption/providers"]')!;
    expect(link.getAttribute('aria-label')).toBe('IA habilitada');
    expect(link.querySelector('.ai-status')?.classList.contains('ai-enabled')).toBe(true);
    expect(link.querySelector('.ai-dot')?.getAttribute('aria-hidden')).toBe('true');
    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();
    expect(link.getAttribute('aria-label')).toBe('IA deshabilitada');
    expect(link.querySelector('.ai-status')?.classList.contains('ai-disabled')).toBe(true);
    expect(link.querySelector('.ai-status')?.classList.contains('ai-enabled')).toBe(false);
  });

  it('shows a saved pending request as disabled and reacts when AI becomes effective', () => {
    const host = TestBed.createComponent(PendingAiHost);
    host.detectChanges();
    const link = (host.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href$="/ai-consumption/providers"]',
    )!;
    expect(host.componentInstance.cohort().aiRequestedAt).toBeTruthy();
    expect(link.getAttribute('aria-label')).toBe('IA deshabilitada');
    expect(link.querySelector('.ai-status')?.classList.contains('ai-disabled')).toBe(true);
    host.componentInstance.cohort.update(cohort => ({ ...cohort, aiEnabled: true }));
    host.detectChanges();
    expect(link.getAttribute('aria-label')).toBe('IA habilitada');
    expect(link.querySelector('.ai-status')?.classList.contains('ai-enabled')).toBe(true);
  });

  it('keeps AI active on calibration sections even when AI is disabled', async () => {
    fixture.componentRef.setInput('aiEnabled', false);
    await router.navigateByUrl('/courses/test-cohort-123/ai-consumption/calibration?tab=rubric');
    fixture.detectChanges();
    const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href$="/ai-consumption/providers"]',
    );
    expect(link?.classList.contains('active')).toBe(true);
    expect(link?.getAttribute('aria-current')).toBe('page');
  });

  it('keeps aria-current on AI when navigating between providers and models', async () => {
    const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href$="/ai-consumption/providers"]',
    )!;
    await router.navigateByUrl('/courses/test-cohort-123/ai-consumption/providers');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(link.getAttribute('aria-current')).toBe('page');
    await router.navigateByUrl('/courses/test-cohort-123/ai-consumption/models');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(link.getAttribute('aria-current')).toBe('page');
    await router.navigateByUrl('/courses/test-cohort-123/participants');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(link.getAttribute('aria-current')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelector('a[href$="/participants"]')
        ?.getAttribute('aria-current'),
    ).toBe('page');
  });

  it('keeps AI active for a calibration detail and does not activate settings', async () => {
    await router.navigateByUrl('/courses/test-cohort-123/ai-consumption/calibration/runs/run-1');
    fixture.detectChanges();
    await fixture.whenStable();
    const host = fixture.nativeElement as HTMLElement;
    const link = host.querySelector<HTMLAnchorElement>('a[href$="/ai-consumption/providers"]')!;
    expect(link.classList.contains('active')).toBe(true);
    expect(link.getAttribute('aria-current')).toBe('page');
    expect(host.querySelector('a[href$="/settings"].active')).toBeNull();
  });

  it('highlights only the current remaining tab', async () => {
    await router.navigateByUrl('/courses/test-cohort-123/participants');
    fixture.detectChanges();

    const activeLinks = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'a.nav-link.active',
    );
    expect(activeLinks.length).toBe(1);
    expect(activeLinks[0].textContent).toContain('Participantes');
  });

  it('marks General as the only active tab on the general page', async () => {
    await router.navigateByUrl('/courses/test-cohort-123/general');
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const activeLinks = compiled.querySelectorAll('a.nav-link.active');
    expect(activeLinks.length).toBe(1);
    expect(activeLinks[0].textContent).toContain('General');
  });

  it('offers the Summary tab only to whoever can read it, right after General', () => {
    const el = fixture.nativeElement as HTMLElement;
    const hrefs = (): (string | null)[] =>
      Array.from(el.querySelectorAll('a.nav-link')).map(link => link.getAttribute('href'));

    // Off until the layout knows the membership.
    expect(hrefs()).not.toContain('/courses/test-cohort-123/dashboard');

    fixture.componentRef.setInput('canViewDashboard', true);
    fixture.detectChanges();
    expect(hrefs().slice(0, 2)).toEqual([
      '/courses/test-cohort-123/general',
      '/courses/test-cohort-123/dashboard',
    ]);
    expect(el.textContent).toContain('Resumen');

    fixture.componentRef.setInput('canViewDashboard', false);
    fixture.detectChanges();
    expect(hrefs()).not.toContain('/courses/test-cohort-123/dashboard');
  });

  it('offers the teacher panel tab only with the panel code, right after the Summary', () => {
    const el = fixture.nativeElement as HTMLElement;
    const hrefs = (): (string | null)[] =>
      Array.from(el.querySelectorAll('a.nav-link')).map(link => link.getAttribute('href'));

    // GIVEN: off by default
    expect(hrefs()).not.toContain('/courses/test-cohort-123/teacher-panel');

    // WHEN: the person holds the code of the panel
    fixture.componentRef.setInput('canViewDashboard', true);
    fixture.componentRef.setInput('canViewTeacherPanel', true);
    fixture.detectChanges();

    // THEN
    expect(hrefs().slice(0, 3)).toEqual([
      '/courses/test-cohort-123/general',
      '/courses/test-cohort-123/dashboard',
      '/courses/test-cohort-123/teacher-panel',
    ]);
    expect(el.textContent).toContain('Panel docente');
  });

  it('offers the Entregas tab only with the authoring capability, right after Grades', () => {
    const el = fixture.nativeElement as HTMLElement;
    const hrefs = (): (string | null)[] =>
      Array.from(el.querySelectorAll('a.nav-link')).map(link => link.getAttribute('href'));

    expect(hrefs()).not.toContain('/courses/test-cohort-123/submissions');

    fixture.componentRef.setInput('canAuthorChallenges', true);
    fixture.detectChanges();
    const all = hrefs();
    expect(all[all.indexOf('/courses/test-cohort-123/grades') + 1]).toBe(
      '/courses/test-cohort-123/submissions',
    );
    expect(el.textContent).toContain('Entregas');
    expect(el.textContent).not.toContain('Entregas a revisar');
    expect(hrefs()).not.toContain('/courses/test-cohort-123/review-queue');

    fixture.componentRef.setInput('isStudent', true);
    fixture.detectChanges();
    expect(hrefs()).not.toContain('/courses/test-cohort-123/submissions');
  });

  it('never offers the teacher panel tab to a student', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('canViewTeacherPanel', true);
    fixture.componentRef.setInput('isStudent', true);
    fixture.detectChanges();

    // THEN
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('a[href="/courses/test-cohort-123/teacher-panel"]')).toBeNull();
  });

  it('keeps General first and leaves the Summary tab out of the student navigation', () => {
    fixture.componentRef.setInput('canViewDashboard', true);
    fixture.componentRef.setInput('isStudent', true);
    fixture.detectChanges();

    const hrefs = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('a.nav-link'),
    ).map(link => link.getAttribute('href'));

    expect(hrefs[0]).toBe('/courses/test-cohort-123/general');
    expect(hrefs).not.toContain('/courses/test-cohort-123/dashboard');
  });

  it('marks Summary as the only active tab on the summary page', async () => {
    // The tab has to be on screen before the navigation, as for every other tab.
    fixture.componentRef.setInput('canViewDashboard', true);
    fixture.detectChanges();
    await router.navigateByUrl('/courses/test-cohort-123/dashboard');
    fixture.detectChanges();

    const activeLinks = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'a.nav-link.active',
    );
    expect(activeLinks.length).toBe(1);
    expect(activeLinks[0].textContent).toContain('Resumen');
  });

  it('marks Community as the only active tab on the community page', async () => {
    await router.navigateByUrl('/courses/test-cohort-123/community');
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const activeLinks = compiled.querySelectorAll('a.nav-link.active');
    expect(activeLinks.length).toBe(1);
    expect(activeLinks[0].textContent).toContain('Comunidad');
  });

  const nestedCommunityScreens: readonly (readonly [string, string])[] = [
    ['a post', '/courses/test-cohort-123/community/posts/post-1'],
    ['the post editor', '/courses/test-cohort-123/community/new'],
    ['a post being edited', '/courses/test-cohort-123/community/posts/post-1/edit'],
    ['the moderation screen', '/courses/test-cohort-123/community/moderation'],
    [
      'the moderation screen with a query',
      '/courses/test-cohort-123/community/moderation?tab=moderadores',
    ],
  ];

  for (const [screen, url] of nestedCommunityScreens) {
    it(`keeps Community as the only active tab on ${screen}`, async () => {
      await router.navigateByUrl(url);
      fixture.detectChanges();

      const activeLinks = (fixture.nativeElement as HTMLElement).querySelectorAll(
        'a.nav-link.active',
      );
      expect(activeLinks.length).toBe(1);
      expect(activeLinks[0].textContent).toContain('Comunidad');
    });
  }

  it('marks AI tab active with organization prefix', async () => {
    fixture.componentRef.setInput('cohortId', 'c1');
    fixture.detectChanges();
    await router.navigateByUrl('/o/tup/courses/c1/ai-consumption/models');
    fixture.detectChanges();
    await fixture.whenStable();
    const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href$="/ai-consumption/providers"]',
    );
    expect(link?.classList.contains('active')).toBe(true);
    expect(link?.getAttribute('aria-current')).toBe('page');
  });
});

describe('course tab icons', () => {
  /** Game icons the kit hides in the sober mode (DECORATIVE_ICON_NAMES of GenericIcon). */
  const decorative = ['trophy', 'chest', 'coin', 'fire', 'medal', 'scroll'];

  it('never uses an icon the sober mode hides, so every tab keeps its icon', () => {
    const icons = [...PROFESSOR_COURSE_TABS, ...studentCourseTabs(true, [])].map(
      tab => `${tab.id}:${tab.icon}`,
    );

    expect(icons.filter(icon => decorative.includes(icon.split(':')[1]))).toEqual([]);
  });
});

describe('CohortProfessorNavComponent scroll arrows', () => {
  let fixture: ComponentFixture<CohortProfessorNavComponent>;
  let host: HTMLElement;
  let box: HTMLElement;
  const scrollBy = vi.fn<(options: ScrollToOptions) => void>();
  /** Layout jsdom does not compute: the bar shows 300px of 900px of tabs. */
  const layout = { scrollLeft: 0, clientWidth: 300, scrollWidth: 900 };

  const arrow = (label: string): HTMLButtonElement => {
    const button = host.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`);
    if (!button) throw new Error(`Missing arrow ${label}`);
    return button;
  };
  const startArrow = (): HTMLButtonElement => arrow('Ver pestañas anteriores');
  const endArrow = (): HTMLButtonElement => arrow('Ver más pestañas');
  const arrowHosts = (): HTMLElement[] =>
    Array.from(host.querySelectorAll<HTMLElement>('.cohort-nav > .scroll-arrow'));
  const controlsHidden = (): boolean =>
    arrowHosts().every(arrowHost => arrowHost.classList.contains('scroll-arrow-hidden'));

  /** Moves the bar to `scrollLeft` and lets the component react as it would to a real scroll. */
  const scrollTo = (scrollLeft: number): void => {
    layout.scrollLeft = scrollLeft;
    box.dispatchEvent(new Event('scroll'));
    fixture.detectChanges();
  };

  beforeEach(async () => {
    FakeResizeObserver.latest = undefined;
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
    layout.scrollLeft = 0;
    layout.clientWidth = 300;
    layout.scrollWidth = 900;

    await TestBed.configureTestingModule({
      imports: [CohortProfessorNavComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortProfessorNavComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    host = fixture.nativeElement as HTMLElement;
    box = host.querySelector<HTMLElement>('.nav-container')!;
    Object.defineProperties(box, {
      scrollLeft: {
        configurable: true,
        get: () => layout.scrollLeft,
        set: (value: number) => (layout.scrollLeft = value),
      },
      clientWidth: { configurable: true, get: () => layout.clientWidth },
      scrollWidth: { configurable: true, get: () => layout.scrollWidth },
    });
    scrollBy.mockClear();
    box.scrollBy = scrollBy as unknown as HTMLElement['scrollBy'];
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('shows the arrows when the tabs overflow, with only "more tabs" enabled at the start', () => {
    expect(controlsHidden()).toBe(false);
    expect(startArrow().disabled).toBe(true);
    expect(endArrow().disabled).toBe(false);
  });

  it('enables both arrows in the middle and only "previous tabs" at the end', () => {
    scrollTo(300);
    expect(startArrow().disabled).toBe(false);
    expect(endArrow().disabled).toBe(false);

    scrollTo(600);
    expect(startArrow().disabled).toBe(false);
    expect(endArrow().disabled).toBe(true);
  });

  it('puts the arrows at both ends of the bar, inside it, so they add no row', () => {
    const nav = host.querySelector('nav.cohort-nav')!;
    const [first, , last] = Array.from(nav.children);

    expect(first.contains(startArrow())).toBe(true);
    expect(nav.children[1]).toBe(box);
    expect(last.contains(endArrow())).toBe(true);
    expect(host.children.length).toBe(1);
  });

  it('hides both arrows when every tab fits', () => {
    layout.scrollWidth = 300;
    FakeResizeObserver.latest?.report();
    fixture.detectChanges();

    expect(arrowHosts().length).toBe(2);
    expect(controlsHidden()).toBe(true);
  });

  it('hands the focus to a tab when the arrows hide under the focus', () => {
    endArrow().focus();

    layout.scrollWidth = 300;
    FakeResizeObserver.latest?.report();
    fixture.detectChanges();

    expect(document.activeElement).toBe(box.querySelector('a.nav-link'));
  });

  it('scrolls most of the visible width in the direction of the arrow', () => {
    endArrow().click();
    expect(scrollBy.mock.calls.at(-1)?.[0].left).toBe(240);

    scrollTo(300);
    startArrow().click();
    expect(scrollBy.mock.calls.at(-1)?.[0].left).toBe(-240);
  });

  it('watches the tab list too, so longer labels show the arrows without a window resize', () => {
    expect(FakeResizeObserver.latest?.observed).toEqual([box, box.querySelector('.nav-list')!]);

    layout.scrollWidth = 300;
    FakeResizeObserver.latest?.report();
    fixture.detectChanges();
    expect(controlsHidden()).toBe(true);

    layout.scrollWidth = 900;
    FakeResizeObserver.latest?.report();
    fixture.detectChanges();
    expect(controlsHidden()).toBe(false);
  });

  /** A pointer event as jsdom lacks PointerEvent: a mouse event with the pointer fields. */
  const pointer = (
    target: EventTarget,
    type: string,
    clientX: number,
    pointerType = 'mouse',
  ): void => {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX, button: 0 });
    Object.assign(event, { pointerId: 1, pointerType });
    target.dispatchEvent(event);
    fixture.detectChanges();
  };

  const wheel = (deltaY: number, deltaX = 0): WheelEvent => {
    const event = new WheelEvent('wheel', { deltaY, deltaX, bubbles: true, cancelable: true });
    box.dispatchEvent(event);
    return event;
  };

  it('drags the bar with the mouse and does not open the tab where the drag ends', () => {
    const link = box.querySelector<HTMLAnchorElement>('a.nav-link')!;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    layout.scrollLeft = 200;

    pointer(link, 'pointerdown', 400);
    pointer(link, 'pointermove', 300);
    expect(layout.scrollLeft).toBe(300);
    expect(box.classList.contains('dragging')).toBe(true);

    pointer(link, 'pointerup', 300);
    link.click();
    expect(navigate).not.toHaveBeenCalled();
    expect(box.classList.contains('dragging')).toBe(false);

    // The next plain click opens the tab again.
    link.click();
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('keeps a press that barely moves as a click on the tab', () => {
    const link = box.querySelector<HTMLAnchorElement>('a.nav-link')!;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    pointer(link, 'pointerdown', 400);
    pointer(link, 'pointermove', 397);
    pointer(link, 'pointerup', 397);
    link.click();

    expect(layout.scrollLeft).toBe(0);
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('leaves touch to the native swipe', () => {
    pointer(box, 'pointerdown', 400, 'touch');
    pointer(box, 'pointermove', 200, 'touch');

    expect(layout.scrollLeft).toBe(0);
  });

  it('moves the bar sideways with a vertical wheel, and gives the wheel back at an end', () => {
    const towardsEnd = wheel(100);
    expect(towardsEnd.defaultPrevented).toBe(true);
    expect(scrollBy.mock.calls.at(-1)?.[0].left).toBe(100);

    // At the start there is nothing before: the page scrolls.
    scrollBy.mockClear();
    const towardsStart = wheel(-100);
    expect(towardsStart.defaultPrevented).toBe(false);
    expect(scrollBy).not.toHaveBeenCalled();

    // A sideways wheel (trackpad) already scrolls the bar on its own.
    expect(wheel(10, 80).defaultPrevented).toBe(false);
  });

  it('hands the focus to the other arrow when the focused one gets disabled', () => {
    scrollTo(300);
    endArrow().focus();

    scrollTo(600);
    expect(document.activeElement).toBe(startArrow());

    scrollTo(0);
    expect(document.activeElement).toBe(endArrow());
  });
});
