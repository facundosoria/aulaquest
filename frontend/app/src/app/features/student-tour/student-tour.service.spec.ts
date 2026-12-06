import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationEnd, Router } from '@angular/router';
import type { Config, DriveStep, Driver, HookOpts, PopoverDOM } from 'driver.js';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import type { MascotKind } from '../../core/mascot/mascot.models';
import { MascotVisibilityService } from '../../core/mascot/mascot-visibility.service';
import { OrganizationContextService } from '../../core/organization/organization-context.service';
import { OrganizationScopedStorageService } from '../../core/organization/organization-scoped-storage.service';
import { StudentTourService, TOUR_DRIVER } from './student-tour.service';
import { StudentTourState } from './student-tour.state';

const drive = vi.fn();
const destroy = vi.fn();
const moveNext = vi.fn();
const moveTo = vi.fn();
const getActiveElement = vi.fn<() => Element | undefined>();
const getActiveIndex = vi.fn(() => 0);
let config: Config | undefined;
/** The driver.js the tour is given: it keeps the options and answers with these spies. */
const fakeDriver = (options: Config): Driver => {
  config = options;
  return {
    drive,
    destroy,
    moveNext,
    movePrevious: vi.fn(),
    getActiveElement,
    getActiveIndex,
    moveTo,
    refresh: vi.fn(),
  } as unknown as Driver;
};

describe('StudentTourService', () => {
  const events = new Subject<unknown>();
  const router = { url: '/', events, navigateByUrl: vi.fn().mockResolvedValue(true) };
  const mascot = signal<MascotKind>('ROBOT');
  const organization = signal<{ name: string; displayName?: string } | null>({
    name: 'tup',
    displayName: 'Tecnológica Universitaria Provincial',
  });
  const home =
    '<app-student-home><section aria-labelledby="student-courses-title"><ul class="track"><li><generic-course-card><a href="/o/tup/courses/c1">Progra IV</a></generic-course-card></li></ul></section></app-student-home>';
  const saved = new Map<string, string>();
  const session = new Map<string, string>();
  let tour: StudentTourService;

  beforeEach(() => {
    saved.clear();
    session.clear();
    config = undefined;
    drive.mockClear();
    moveNext.mockClear();
    getActiveIndex.mockReturnValue(0);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: router },
        { provide: MascotVisibilityService, useValue: { appMascot: mascot } },
        { provide: OrganizationContextService, useValue: { organization } },
        { provide: TOUR_DRIVER, useValue: fakeDriver },
        {
          provide: OrganizationScopedStorageService,
          useValue: {
            getItem: (_feature: string, key: string) => saved.get(key) ?? null,
            setItem: (_feature: string, key: string, value: string) => saved.set(key, value),
            removeItem: (_feature: string, key: string) => saved.delete(key),
            getSessionItem: (_feature: string, key: string) => session.get(key) ?? null,
            setSessionItem: (_feature: string, key: string, value: string) =>
              session.set(key, value),
            removeSessionItem: (_feature: string, key: string) => session.delete(key),
          },
        },
      ],
    });
    tour = TestBed.inject(StudentTourService);
  });

  afterEach(() => {
    // Ends each test's tour, so its document listeners do not reach the next test.
    config?.onDestroyed?.(undefined, {}, hookOpts);
    document.body.replaceChildren();
  });

  /** Hooks only read the element here: the rest of driver.js's options are not used. */
  const hookOpts = {} as HookOpts;
  const titles = (): string[] => (config?.steps ?? []).map(step => step.popover?.title ?? '');

  it('starts only once after the wizard queued it', () => {
    expect(tour.startIfPending(true)).toBe(false);

    tour.queueAfterOnboarding(null);
    expect(tour.startIfPending(true)).toBe(true);
    expect(drive).toHaveBeenCalledTimes(1);
    expect(tour.startIfPending(true)).toBe(false);
  });

  it('welcomes in the middle and skips the home parts the student does not have yet', () => {
    document.body.innerHTML = home;
    tour.start(false);
    const steps = config?.steps ?? [];

    expect(titles()[0]).toBe('¡Bienvenido a Tecnológica Universitaria Provincial!');
    expect(steps[0].element).toBeUndefined();
    expect(titles()).toContain('Tus cursos');
    expect(titles()).not.toContain('Tu resumen');
  });

  it('targets the account trigger without waiting for a dynamically opened menu', () => {
    document.body.innerHTML = '<app-topbar><button class="me-chip"></button></app-topbar>';
    const trigger = document.querySelector<HTMLButtonElement>('.me-chip')!;
    const clicks = vi.fn();
    trigger.addEventListener('click', clicks);
    tour.start(false);
    const account = (config?.steps ?? []).find(step => step.popover?.title === 'Tu cuenta')!;

    expect((account.element as () => Element | null)()).toBe(trigger);
    expect(clicks).not.toHaveBeenCalled();
  });

  it('uses the current student course header and shop instead of removed targets', () => {
    document.body.innerHTML =
      '<generic-course-header></generic-course-header>' +
      '<app-market-dashboard-page><div class="section-title"></div></app-market-dashboard-page>';
    tour.start(true);
    const steps = config?.steps ?? [];

    expect(titles()).not.toContain('Tus recursos');
    expect(titles()).not.toContain('Modo Aventura');
    expect(
      (steps.find(step => step.popover?.title === 'Más del curso')?.element as () => Element)(),
    ).toBe(document.querySelector('generic-course-header'));
    expect(
      (steps.find(step => step.popover?.title === 'La tienda')?.element as () => Element)(),
    ).toBe(document.querySelector('app-market-dashboard-page .section-title'));
  });

  it('points the course entry at the first card that can actually be opened', () => {
    document.body.innerHTML =
      '<app-student-home><section aria-labelledby="student-courses-title"><ul class="track">' +
      '<li><generic-course-card></generic-course-card></li>' +
      '<li><generic-course-card><a href="/courses/ready">Ready</a></generic-course-card></li>' +
      '</ul></section></app-student-home>';
    tour.start(true);
    const entry = (config?.steps ?? []).find(
      step => step.popover?.title === 'Entremos a un curso',
    )!;

    expect((entry.element as () => Element)()).toBe(
      document.querySelector('.track li:nth-child(2)'),
    );
  });

  it('does not lead into a course when every card is pending enrollment', () => {
    document.body.innerHTML =
      '<app-student-home><section aria-labelledby="student-courses-title"><ul class="track">' +
      '<li><generic-course-card></generic-course-card></li></ul></section></app-student-home>';
    tour.start(true);

    expect(titles()).not.toContain('Entremos a un curso');
    expect(titles()).not.toContain('Más del curso');
    expect(titles()).toContain('Tus cursos');
  });

  it('shows the course cards with courses and the empty list without them', () => {
    const bodies = (): unknown[] => (config?.steps ?? []).map(step => step.popover?.description);
    const cards = 'Tocá la tarjeta de un curso para entrar.';
    const empty =
      'Cuando tengas un curso disponible, vas a poder entrar desde su tarjeta. Mientras, armá tu personaje desde tu cuenta.';
    document.body.innerHTML = home;

    tour.start(true);
    expect(bodies()).toContain(cards);
    expect(bodies()).not.toContain(empty);

    tour.start(false);
    expect(bodies()).toContain(empty);
    expect(bodies()).not.toContain(cards);
  });

  it('leaves the next and previous buttons to driver.js within the same page', () => {
    document.body.innerHTML = home;
    tour.start(true);
    const steps = config?.steps ?? [];

    expect(Object.keys(steps[0].popover ?? {})).not.toContain('onNextClick');
    expect(Object.keys(steps[1].popover ?? {})).not.toContain('onPrevClick');
  });

  it('never lets driver.js skip a home step, so the course does not look back to the menu', () => {
    document.body.innerHTML = home;
    tour.start(true);
    const steps = config?.steps ?? [];
    const card = steps.find(step => step.popover?.title === 'Entremos a un curso')!;
    const sections = steps.find(step => step.popover?.title === 'Secciones')!;

    expect(card.skipMissingElement).toBe(false);
    expect(sections.skipMissingElement).toBe(true);
  });

  it('takes Enter as a click on the next button', () => {
    tour.start(true);
    const next = document.createElement('button');
    const click = vi.fn();
    next.addEventListener('click', click);
    const wrapper = document.createElement('div');
    const popover = {
      wrapper,
      nextButton: next,
      footerButtons: document.createElement('div'),
      arrow: document.createElement('div'),
    };
    config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);

    const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    document.body.dispatchEvent(enter);

    expect(click).toHaveBeenCalledTimes(1);
    expect(enter.defaultPrevented).toBe(true);
  });

  it('leaves Enter on interactive tour controls to their native actions', () => {
    document.body.innerHTML = '<app-topbar><button class="me-chip">Account</button></app-topbar>';
    const account = document.querySelector<HTMLButtonElement>('.me-chip')!;
    getActiveElement.mockReturnValue(account);
    tour.start(false);
    const next = document.createElement('button');
    const click = vi.fn();
    next.addEventListener('click', click);
    config?.onPopoverRender?.(
      {
        wrapper: document.createElement('div'),
        nextButton: next,
        footerButtons: document.createElement('div'),
        arrow: document.createElement('div'),
      } as unknown as PopoverDOM,
      hookOpts,
    );

    const close = document.createElement('button');
    const previous = document.createElement('button');
    const skip = document.createElement('button');
    const link = document.createElement('a');
    link.href = '/dashboard';
    document.body.append(close, previous, skip, link);
    for (const control of [account, close, previous, skip, link]) {
      const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
      control.dispatchEvent(enter);
      expect(enter.defaultPrevented).toBe(false);
    }
    expect(click).not.toHaveBeenCalled();
    getActiveElement.mockReturnValue(undefined);
  });

  it('puts the focus on the next button after driver.js moves it to the close button', async () => {
    tour.start(true);
    const next = document.createElement('button');
    const close = document.createElement('button');
    document.body.append(next, close);
    const popover = {
      wrapper: document.createElement('div'),
      nextButton: next,
      footerButtons: document.createElement('div'),
      arrow: next,
    };

    config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);
    close.focus();
    await new Promise(resolve => requestAnimationFrame(resolve));

    expect(document.activeElement).toBe(next);
  });

  it('goes to the shop when the student clicks its entry in the side menu', () => {
    document.body.innerHTML =
      '<generic-app-shell><a href="/o/tup/courses/market">Tienda</a></generic-app-shell>';
    tour.start(true);
    const step = (config?.steps ?? []).find(s => s.popover?.title === 'Vamos a la tienda')!;
    const link = (step.element as () => HTMLElement)();

    step.onHighlighted?.(link, step, hookOpts);
    expect(link.classList.contains('student-tour-click-here')).toBe(true);

    link.addEventListener('click', event => event.preventDefault());
    link.click();
    expect(moveNext).toHaveBeenCalledTimes(1);
    expect(link.classList.contains('student-tour-click-here')).toBe(false);
  });

  it('goes back to the pages of the course the student opened', async () => {
    router.url = '/o/tup/courses/c1/market';
    router.navigateByUrl.mockClear();
    tour.start(true);
    const steps = config?.steps ?? [];
    const shop = steps.find(step => step.popover?.title === 'La tienda')!;
    const courseNav = steps.find(step => step.popover?.title === 'Más del curso')!;

    shop.popover?.onPrevClick?.(undefined, shop, hookOpts);
    expect(router.navigateByUrl).toHaveBeenLastCalledWith('/courses/c1/general');
    await vi.waitFor(() => expect(router.navigateByUrl).toHaveReturnedTimes(1));
    await Promise.resolve();

    courseNav.popover?.onPrevClick?.(undefined, courseNav, hookOpts);
    expect(router.navigateByUrl).toHaveBeenLastCalledWith('/dashboard');
    await Promise.resolve();

    // The backpack is a global page: the way back still knows the course.
    router.url = '/o/tup/accounting/inventory';
    const equip = steps.find(step => step.popover?.title === 'Equipate')!;
    equip.popover?.onPrevClick?.(undefined, equip, hookOpts);
    expect(router.navigateByUrl).toHaveBeenLastCalledWith('/courses/c1/market');
    router.url = '/';
  });

  it('lowers the card under the highlighted element so the robot does not cover it', () => {
    vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(100);
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(100);
    const target = document.createElement('div');
    target.getBoundingClientRect = () =>
      DOMRect.fromRect({ x: 100, y: 20, width: 200, height: 70 });
    document.body.append(target);
    getActiveElement.mockReturnValue(target);
    const wrapper = document.createElement('div');
    wrapper.getBoundingClientRect = () =>
      DOMRect.fromRect({ x: 0, y: 100, width: 400, height: 150 });
    tour.start(true);

    const popover = {
      wrapper,
      nextButton: document.createElement('button'),
      footerButtons: document.createElement('div'),
      arrow: document.createElement('div'),
    };
    config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);

    // Head = 80px; it must start under the element (bottom 90 + 8 margin), so the card goes 78px down.
    expect(wrapper.style.translate).toBe('0 78px');
    expect(popover.arrow.style.visibility).toBe('hidden');
    getActiveElement.mockReturnValue(undefined);
    vi.restoreAllMocks();
  });

  it('does not go back to a step whose page was left while the next one loads', () => {
    tour.start(true);
    const gone = document.createElement('div');
    getActiveElement.mockReturnValue(gone);
    const wrapper = document.createElement('div');
    document.body.append(wrapper);
    wrapper.style.display = 'none';
    const popover = {
      wrapper,
      nextButton: document.createElement('button'),
      footerButtons: document.createElement('div'),
      arrow: document.createElement('div'),
    };

    config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);

    expect(moveTo).not.toHaveBeenCalled();
    getActiveElement.mockReturnValue(undefined);
  });

  it('enters the course from the first card of the home, by click or by Enter', async () => {
    document.body.innerHTML = home;
    tour.start(true);
    const step = (config?.steps ?? []).find(s => s.popover?.title === 'Entremos a un curso')!;
    const card = (step.element as () => Element)();
    const link = card.querySelector('a')!;

    expect(card.tagName).toBe('LI');
    expect(step.popover?.showButtons).toEqual(['previous', 'close']);

    step.onHighlighted?.(card, step, hookOpts);
    await new Promise(resolve => requestAnimationFrame(resolve));
    expect(document.activeElement).toBe(link);
    link.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(moveNext).toHaveBeenCalledTimes(1);

    step.onHighlighted?.(card, step, hookOpts);
    link.addEventListener('click', event => event.preventDefault());
    link.click();
    expect(moveNext).toHaveBeenCalledTimes(2);
  });

  it('ends when the student leaves the pages of the tour', () => {
    tour.start(true);
    destroy.mockClear();

    events.next(new NavigationEnd(1, '/o/tup/courses/c1', '/o/tup/courses/c1/general'));
    events.next(new NavigationEnd(2, '/o/tup/accounting/inventory', '/o/tup/accounting/inventory'));
    expect(destroy).not.toHaveBeenCalled();

    events.next(new NavigationEnd(3, '/o/tup/profile', '/o/tup/profile'));
    expect(destroy).toHaveBeenCalledTimes(1);

    // Once driver.js is gone, later navigations are no longer watched.
    config?.onDestroyed?.(undefined, config.steps![0], hookOpts);
    events.next(new NavigationEnd(4, '/o/tup/login', '/o/tup/login'));
    expect(destroy).toHaveBeenCalledTimes(1);
  });

  it('closes the tour when an asynchronous target never appears', () => {
    tour.start(true);
    destroy.mockClear();
    const target = (config?.steps ?? []).find(step => step.popover?.title === 'La tienda')!;

    config?.onElementMissing?.(undefined, target, {
      ...hookOpts,
      cause: 'timeout',
      driver: { destroy } as unknown as Driver,
    });

    expect(destroy).toHaveBeenCalledTimes(1);
  });

  it('closes the tour if navigation to another step is cancelled', async () => {
    document.body.innerHTML = home;
    tour.start(true);
    destroy.mockClear();
    router.navigateByUrl.mockResolvedValueOnce(false);
    const step = (config?.steps ?? []).find(item => item.popover?.title === 'Entremos a un curso')!;

    step.popover?.onNextClick?.(undefined, step, hookOpts);
    await vi.waitFor(() => expect(destroy).toHaveBeenCalledTimes(1));
  });

  it('starts only one navigation when the next action is invoked twice before it settles', async () => {
    document.body.innerHTML = home;
    tour.start(true);
    destroy.mockClear();
    moveNext.mockClear();
    router.navigateByUrl.mockClear();
    let finishNavigation!: (value: boolean) => void;
    router.navigateByUrl
      .mockImplementationOnce(() => new Promise<boolean>(resolve => (finishNavigation = resolve)))
      .mockResolvedValueOnce(false);
    const step = (config?.steps ?? []).find(item => item.popover?.title === 'Entremos a un curso')!;

    step.popover?.onNextClick?.(undefined, step, hookOpts);
    step.popover?.onNextClick?.(undefined, step, hookOpts);
    expect(router.navigateByUrl).toHaveBeenCalledTimes(1);

    finishNavigation(true);
    await vi.waitFor(() => expect(moveNext).toHaveBeenCalledTimes(1));
    expect(destroy).not.toHaveBeenCalled();
  });

  describe('the practice challenges', () => {
    const stepTitled = (title: string): DriveStep =>
      (config?.steps ?? []).find(step => step.popover?.title === title)!;

    beforeEach(() => {
      router.url = '/o/tup/courses/c1/general';
      router.navigateByUrl.mockClear();
    });
    afterEach(() => {
      router.url = '/';
    });

    it('puts the practice nodes after the course and before the shop, in that order', () => {
      tour.start(true);
      const all = titles();
      expect(all.indexOf('Secciones')).toBe(all.indexOf('Más del curso') + 1);
      expect(all.indexOf('Entrá al desafío teórico de prueba')).toBe(all.indexOf('Secciones') + 1);
      expect(all.indexOf('Ahora, el desafío práctico de prueba')).toBe(
        all.indexOf('Entrá al desafío teórico de prueba') + 1,
      );
      expect(all.indexOf('Vamos a la tienda')).toBe(
        all.indexOf('Ahora, el desafío práctico de prueba') + 1,
      );
    });

    it('asks to click the node, and leaves the tour where it is when the student does', () => {
      document.body.innerHTML =
        '<app-tour-practice-unit><ul><li data-tour-node="theory"><a href="/x">Desafío</a></li></ul></app-tour-practice-unit>';
      tour.start(true);
      const theory = stepTitled('Entrá al desafío teórico de prueba');
      expect(theory.popover?.showButtons).toEqual(['previous', 'close']);
      expect(theory.popover?.onNextClick).toBeUndefined();

      const node = (theory.element as () => Element)();
      expect(node.getAttribute('data-tour-node')).toBe('theory');
      theory.onHighlighted?.(node, theory, hookOpts);
      moveNext.mockClear();
      const link = node.querySelector('a')!;
      link.addEventListener('click', event => event.preventDefault());
      link.click();

      // The node navigates by itself: the tour does not jump to the next step meanwhile.
      expect(moveNext).not.toHaveBeenCalled();
    });

    it('shows the practice unit while it runs, and takes it away with it', () => {
      const state = TestBed.inject(StudentTourState);
      expect(state.practiceUnit()).toBe(false);

      tour.start(true);
      expect(state.practiceUnit()).toBe(true);
      expect(state.running()).toBe(true);

      config?.onDestroyed?.(undefined, {}, hookOpts);
      expect(state.practiceUnit()).toBe(false);
      expect(state.running()).toBe(false);
    });

    it('drops the flag when the tour ends any way but on purpose: the X, Escape, a click outside', () => {
      const state = TestBed.inject(StudentTourState);
      tour.start(true);
      session.set('resume', 'practical:c1');

      config?.onDestroyed?.(undefined, {}, hookOpts);

      expect(session.has('resume')).toBe(false);
      expect(state.practiceUnit()).toBe(false);
    });

    it('keeps the flag and the practice unit when the tour ends on the way to a practice node', () => {
      const state = TestBed.inject(StudentTourState);
      tour.start(true);
      session.set('resume', 'practical:c1');
      state.keepResume = true;

      config?.onDestroyed?.(undefined, {}, hookOpts);

      expect(session.get('resume')).toBe('practical:c1');
      expect(state.practiceUnit()).toBe(true);
      // Once: the next end of the tour is not on purpose again.
      expect(state.keepResume).toBe(false);
    });

    it('draws no unit for the card that announces the end of the quiz', () => {
      const state = TestBed.inject(StudentTourState);

      tour.announce('theoryDone', 'c1');

      expect(state.practiceUnit()).toBe(false);
    });

    it('goes on from the step it left for when the student is back in the course', () => {
      session.set('resume', 'practical:c1');
      drive.mockClear();

      expect(tour.resumeIfPending()).toBe(true);

      const index = titles().indexOf('Ahora, el desafío práctico de prueba');
      expect(index).toBeGreaterThan(0);
      expect(drive).toHaveBeenCalledWith(index);
      // Counted as in the whole tour, not from where it resumed.
      expect(config?.steps?.[index].popover?.progressText).toBe(
        `${index + 1} de ${titles().length}`,
      );
      expect(session.has('resume')).toBe(false);
      expect(tour.resumeIfPending()).toBe(false);
    });

    it('says the practice quiz is done with one card that brings the student back to the course', () => {
      router.url = '/o/tup/challenges/theoretical/attempts/practica';
      tour.announce('theoryDone', 'c1');

      const steps = config?.steps ?? [];
      expect(steps).toHaveLength(1);
      expect(steps[0].popover?.title).toBe('¡Terminaste el desafío de prueba!');
      expect(steps[0].popover?.showButtons).toEqual(['next', 'close']);
      expect(steps[0].popover?.doneBtnText).toBe('Volver al curso');
      expect(config?.showProgress).toBe(false);

      steps[0].popover?.onNextClick?.(undefined, steps[0], hookOpts);
      expect(router.navigateByUrl).toHaveBeenLastCalledWith('/courses/c1/general');
      // The flag it leaves goes on with the tour in the course.
      expect(TestBed.inject(StudentTourState).keepResume).toBe(true);
      expect(destroy).toHaveBeenCalled();
    });

    it('keeps that card out of the walk, and announces nothing that is not a standalone card', () => {
      tour.start(true);
      expect(titles()).not.toContain('¡Terminaste el desafío de prueba!');

      config = undefined;
      tour.announce('welcome', 'c1');
      expect(config).toBeUndefined();
    });

    it('does not resume from a step it does not know', () => {
      session.set('resume', 'nowhere');

      expect(tour.resumeIfPending()).toBe(false);
      expect(drive).not.toHaveBeenCalled();
    });

    it('offers to skip a challenge, and only a challenge', () => {
      tour.start(true);
      const render = (index: number): HTMLElement => {
        getActiveIndex.mockReturnValue(index);
        const footerButtons = document.createElement('div');
        const nextButton = document.createElement('button');
        footerButtons.append(nextButton);
        const popover = {
          wrapper: document.createElement('div'),
          nextButton,
          footerButtons,
          arrow: document.createElement('div'),
        };
        config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);
        return footerButtons;
      };

      const withSkip = render(titles().indexOf('Entrá al desafío teórico de prueba'));
      expect(withSkip.textContent).toContain('Saltar');
      // Themed like the other footer buttons, not left as a native one.
      const skipClasses = withSkip.querySelector('.student-tour-skip')?.classList;
      expect(skipClasses).toContain('driver-popover-footer-btn');
      // driver.js treats any click on a `driver-popover-prev-btn` as "previous".
      expect(skipClasses).not.toContain('driver-popover-prev-btn');
      expect(render(titles().indexOf('Más del curso')).textContent).not.toContain('Saltar');
    });
  });

  it('welcomes in the name of the organization, or of the product when it has none', () => {
    tour.start(true);
    expect(titles()[0]).toBe('¡Bienvenido a Tecnológica Universitaria Provincial!');

    organization.set({ name: 'tup' });
    tour.start(true);
    expect(titles()[0]).toBe('¡Bienvenido a tup!');

    organization.set(null);
    tour.start(true);
    expect(titles()[0]).toBe('¡Bienvenido a AulaQuest!');
  });

  it('hides the kit tooltips while it runs, so they never cover its card', () => {
    tour.start(true);
    expect(document.body.classList.contains('student-tour-open')).toBe(true);

    config?.onDestroyed?.(undefined, {}, hookOpts);
    expect(document.body.classList.contains('student-tour-open')).toBe(false);
  });

  it('shows no robot when the organization has no mascot', () => {
    mascot.set('NONE');
    getActiveElement.mockReturnValue(document.body);
    tour.start(true);
    const popover = {
      wrapper: document.createElement('div'),
      nextButton: document.createElement('button'),
      footerButtons: document.createElement('div'),
      arrow: document.createElement('div'),
    };
    config?.onPopoverRender?.(popover as unknown as PopoverDOM, hookOpts);

    expect(document.querySelector<HTMLElement>('.student-tour-robot')?.style.visibility).toBe(
      'hidden',
    );
    getActiveElement.mockReturnValue(undefined);
    mascot.set('ROBOT');
  });

  it('counts every step in Spanish', () => {
    tour.start(true);
    const steps = config?.steps ?? [];

    expect(steps[0].popover?.progressText).toBe(`1 de ${steps.length}`);
    expect(steps.at(-1)?.popover?.progressText).toBe(`${steps.length} de ${steps.length}`);
  });
});
