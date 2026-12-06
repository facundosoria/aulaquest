import {
  ApplicationRef,
  ComponentRef,
  EnvironmentInjector,
  Injectable,
  InjectionToken,
  createComponent,
  inject,
  signal,
} from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { driver, type Config, type DriveStep, type Driver, type PopoverDOM } from 'driver.js';
import type { Subscription } from 'rxjs';

import { I18nPort } from '../../core/i18n';
import { organizationBrandName } from '../../core/organization/organization.models';
import { OrganizationContextService } from '../../core/organization/organization-context.service';
import { OrganizationScopedStorageService } from '../../core/organization/organization-scoped-storage.service';
import { MascotVisibilityService } from '../../core/mascot/mascot-visibility.service';
import { PlatformMascotComponent } from '../../core/ui/mascot/platform-mascot.component';
import { TOUR_FEATURE, TOUR_RESUME_KEY, parseResumeFlag } from './student-tour.resume';
import { StudentTourState } from './student-tour.state';
import { STUDENT_TOUR_STEPS, StudentTourStep, TOUR_PAGE_URL, TourPage } from './student-tour.steps';

/** Set by the onboarding wizard: the next home visit starts the tour on its own. */
const PENDING_KEY = 'pending';
const ROBOT_KEY = 'robot';
/** How long a step waits for its element: a course page loads its parts one by one. */
const WAIT_MS = 10000;
const FLIGHT_MS = 700;
/** What can take the focus inside the spot a step asks to click. */
const FOCUSABLE =
  'a[href], button, input, select, textarea, summary, [role="button"], [role="link"], [tabindex="0"]';
/** Space kept between the robot's head and the top of the screen. */
const HEAD_MARGIN_PX = 8;
/** Frames after a card shows before it is placed again: just past the 400 ms animation. */
const SETTLE_FRAMES = 30;

/** Screen box the robot flies from: where the wizard left it. */
export interface RobotHandoff {
  left: number;
  top: number;
  width: number;
}

/**
 * Builds the driver.js instance. A token, so a spec gives it a fake without mocking the module:
 * a module mock does not hold when another spec of the same run already loaded the real one.
 */
export const TOUR_DRIVER = new InjectionToken<(options: Config) => Driver>('TOUR_DRIVER', {
  providedIn: 'root',
  factory: () => driver,
});

/** On `<body>` while the tour runs. */
const TOUR_OPEN_CLASS = 'student-tour-open';

/** The pages the tour walks: the home, a course and the backpack. */
const TOUR_URL = /\/(dashboard|courses\/|accounting\/inventory)/;

/**
 * Guided tour of the student home and course list, on driver.js. The platform robot peeks over
 * every popover, in both appearances; after the wizard it first flies in from where it was.
 */
@Injectable({ providedIn: 'root' })
export class StudentTourService {
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly storage = inject(OrganizationScopedStorageService);
  private readonly organization = inject(OrganizationContextService).organization;
  private readonly state = inject(StudentTourState);
  private readonly createDriver = inject(TOUR_DRIVER);
  private readonly appRef = inject(ApplicationRef);
  private readonly mascot = inject(MascotVisibilityService).appMascot;
  private readonly injector = inject(EnvironmentInjector);

  /** Open while the tour runs: the home hides its own "how it works" button meanwhile. */
  readonly active = signal(false);

  private tour: Driver | null = null;
  private steps: readonly StudentTourStep[] = [];
  private robot: ComponentRef<PlatformMascotComponent> | null = null;
  private course = '';
  private leaving: Subscription | null = null;
  private frame = 0;
  private handoff: RobotHandoff | null = null;
  private popover: PopoverDOM | null = null;
  private transitioning = false;
  private navigationPending = false;
  private clickWatch: AbortController | null = null;
  private marked: Element | null = null;
  private keys: AbortController | null = null;

  /**
   * Called when a student finishes the wizard: the home starts the tour on its own. Linking a
   * provider leaves the app and comes back through its callback, so the robot's last box is kept
   * for the session (see `rememberRobot`) and used when no fresher one is given.
   */
  queueAfterOnboarding(handoff: RobotHandoff | null = null): void {
    this.handoff = handoff ?? this.rememberedRobot();
    this.storage.removeSessionItem(TOUR_FEATURE, ROBOT_KEY);
    this.storage.setItem(TOUR_FEATURE, PENDING_KEY, '1');
  }

  /** Keeps where the wizard robot is right before the provider redirect. */
  rememberRobot(handoff: RobotHandoff | null): void {
    if (handoff) this.storage.setSessionItem(TOUR_FEATURE, ROBOT_KEY, JSON.stringify(handoff));
  }

  private rememberedRobot(): RobotHandoff | null {
    const raw = this.storage.getSessionItem(TOUR_FEATURE, ROBOT_KEY);
    try {
      return raw ? (JSON.parse(raw) as RobotHandoff) : null;
    } catch {
      return null;
    }
  }

  /** Starts the tour if the wizard queued it; true when it did. */
  startIfPending(hasCourses: boolean): boolean {
    if (this.storage.getItem(TOUR_FEATURE, PENDING_KEY) !== '1') return false;
    this.storage.removeItem(TOUR_FEATURE, PENDING_KEY);
    this.start(hasCourses);
    return true;
  }

  /**
   * Back from a challenge the tour sent the student to: the course goes on from the step it left
   * for. True when it did.
   */
  resumeIfPending(): boolean {
    const flag = this.storage.getSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY);
    if (!flag) return false;
    const { step: from } = parseResumeFlag(flag);
    this.storage.removeSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY);
    if (!STUDENT_TOUR_STEPS.some(step => step.id === from)) return false;
    this.start(true, from);
    return true;
  }

  /**
   * The student finished the challenge the tour sent them to: one card says so and brings them
   * back to the course, where the tour goes on. `course` is where they came from.
   */
  announce(id: string, course: string): void {
    const step = STUDENT_TOUR_STEPS.find(item => item.id === id && item.standalone);
    if (!step) return;
    this.course = course;
    this.start(true, undefined, [step]);
  }

  /**
   * `from`: the step to open first, when the tour goes on from another page than the home. `only`:
   * the steps to show instead of the walk (a standalone card).
   */
  start(hasCourses: boolean, from?: string, only?: readonly StudentTourStep[]): void {
    this.tour?.destroy();
    this.navigationPending = false;
    const courseEntry = STUDENT_TOUR_STEPS.find(step => step.id === 'courses')?.element;
    const canEnterCourse =
      hasCourses &&
      (from !== undefined ||
        !document.querySelector('app-student-home') ||
        (courseEntry !== undefined && this.find(courseEntry) !== null));
    const steps = (only ?? STUDENT_TOUR_STEPS).filter(
      step =>
        !(step.standalone && !only) &&
        (step.courses === undefined || step.courses === canEnterCourse) &&
        // Home steps are known now; the others are looked for once their page is open. Coming back
        // to a course they are not on screen: they stay only to count and to go back to.
        (from !== undefined ||
          step.page !== 'home' ||
          !step.element ||
          this.find(step.element) !== null),
    );
    this.steps = steps;
    // The practice unit is drawn on the course page while the walk runs.
    this.state.running.set(true);
    if (!only) this.state.practiceUnit.set(true);
    const t = (key: string): string => this.i18n.t(`studentTour.${key}`);

    this.tour = this.createDriver({
      steps: steps.map((step, index) =>
        this.toDriveStep(step, steps[index - 1], steps[index + 1], {
          current: index + 1,
          total: steps.length,
        }),
      ),
      popoverClass: 'student-tour',
      // A standalone card is not a step of the walk: it counts nothing.
      showProgress: !only,
      nextBtnText: t('next'),
      prevBtnText: t('previous'),
      doneBtnText: t('done'),
      closeBtnLabel: t('close'),
      overlayClickBehavior: 'none',
      stagePadding: 6,
      stageRadius: 10,
      skipMissingElement: true,
      // Driver.js keeps its close button visible while waiting. A failed load or a vanished target
      // must never leave a blocking overlay behind after the wait expires.
      onElementMissing: (_element, _step, { cause, driver }) => {
        if (cause === 'timeout' || cause === 'removed') driver.destroy();
      },
      onPopoverRender: popover => {
        this.placeRobot(popover);
        this.addSkip(popover);
        this.focusNext(popover);
      },
      onDestroyed: () => this.stop(),
    });
    // Leaving the pages of the tour (the profile or the logout of the account menu, say) ends it:
    // its overlay and its robot must not follow the student there.
    this.leaving = this.router.events.subscribe(event => {
      if (event instanceof NavigationEnd && !TOUR_URL.test(event.urlAfterRedirects)) {
        this.tour?.destroy();
      }
    });
    this.tour.drive(
      Math.max(
        0,
        steps.findIndex(step => step.id === from),
      ),
    );
    this.active.set(true);
    // The kit's tooltips (the items, say) would cover the card that explains them: see styles.css.
    document.body.classList.add(TOUR_OPEN_CLASS);
    this.keys = new AbortController();
    // Capture phase: driver.js focuses the close button first, and Enter there would end the tour.
    document.addEventListener('keydown', event => this.onEnter(event), {
      capture: true,
      signal: this.keys.signal,
    });
  }

  private toDriveStep(
    step: StudentTourStep,
    previous: StudentTourStep | undefined,
    next: StudentTourStep | undefined,
    progress: { current: number; total: number },
  ): DriveStep {
    const key = `studentTour.steps.${step.id}`;
    const selector = step.element;
    // The student clicks the spot (a link, a practice node) instead of pressing "next".
    const clicksIn = step.clickToContinue === true || step.node !== undefined;
    return {
      // ponytail: driver.js types a function element as non-null, but it waits until one renders.
      element: selector && (() => this.find(selector)!),
      // Coming back from another page, the home takes a moment to draw its parts again.
      waitForElement: selector ? WAIT_MS : undefined,
      // The first step of a page is not there yet when driver.js looks ahead: it must not count as
      // missing (driver.js would turn the previous step's button into "done").
      // Home steps were all found at the start, so none is skippable: going back from the course
      // must stop at its entry card rather than jump past it.
      skipMissingElement: step.page !== 'home' && previous?.page === step.page,
      onHighlighted: element => {
        this.transitioning = false;
        if (clicksIn) this.continueOnClick(element, !!step.node);
      },
      onDeselected: () => this.stopClickWatch(),
      popover: {
        ...(clicksIn && { showButtons: ['previous', 'close'] }),
        // The welcome names the organization; without one it says the product's own name.
        title: this.i18n.t(`${key}.title`, {
          name: organizationBrandName(this.organization()) || 'AulaQuest',
        }),
        description: this.i18n.t(`${key}.body`),
        // Counted here, not left to driver.js: a `{{current}}` param value loops Transloco forever.
        progressText: this.i18n.t('studentTour.progress', progress),
        side: step.side,
        align: step.align,
        // Crossing to another page: open it first, then let driver.js wait for the element. The
        // keys are left out otherwise: driver.js spreads the popover over its own buttons, so an
        // explicit `undefined` would wipe its default next/previous out.
        ...(next && next.page !== step.page && { onNextClick: () => this.goTo(next.page, 'next') }),
        // The end of a challenge: its one button brings the student back to the course.
        ...(step.standalone && {
          showButtons: ['next', 'close'],
          doneBtnText: this.i18n.t(`${key}.action`),
          onNextClick: () => this.backToCourse(),
        }),
        ...(previous &&
          previous.page !== step.page && {
            onPrevClick: () => this.goTo(previous.page, 'previous'),
          }),
      },
    };
  }

  /** Ends the card and opens the course the challenge was started from. */
  private backToCourse(): void {
    const url = `/courses/${encodeURIComponent(this.openCourse())}/general`;
    // On purpose: the course goes on with the tour from the flag.
    this.state.keepResume = true;
    this.tour?.destroy();
    void this.router.navigateByUrl(url);
  }

  /**
   * A challenge is never mandatory (the student may be on a phone): its step also offers to go on
   * without it. Styled as the previous button, which it sits beside.
   */
  private addSkip(popover: PopoverDOM): void {
    popover.footerButtons.querySelector('.student-tour-skip')?.remove();
    if (!this.steps[this.tour?.getActiveIndex() ?? -1]?.node) return;
    const skip = document.createElement('button');
    skip.type = 'button';
    // The footer button class is what the tour's stylesheet themes; without it the button is native.
    // Never `driver-popover-prev-btn`: driver.js routes popover clicks by class, so it would also go
    // back a step and undo the skip.
    skip.className = 'driver-popover-footer-btn student-tour-skip';
    skip.textContent = this.i18n.t('studentTour.skip');
    skip.addEventListener('click', () => this.advance());
    popover.footerButtons.insertBefore(skip, popover.nextButton);
  }

  /** «Saltar»: the next step, crossing to its page first when it lives on another one. */
  private advance(): void {
    const index = this.tour?.getActiveIndex() ?? -1;
    const current = this.steps[index];
    const next = this.steps[index + 1];
    if (current && next && next.page !== current.page) this.goTo(next.page, 'next');
    else this.tour?.moveNext();
  }

  private goTo(page: TourPage, direction: 'next' | 'previous'): void {
    if (this.navigationPending) return;
    this.navigationPending = true;
    const currentTour = this.tour;
    // Keep the current card and its close button visible until navigation finishes. Driver.js
    // then shows its waiting card while the next page renders.
    this.transitioning = true;
    void this.router
      .navigateByUrl(TOUR_PAGE_URL[page].replace(':course', this.openCourse()))
      .then(navigated => {
        if (this.tour !== currentTour) return;
        this.navigationPending = false;
        if (!navigated) {
          this.tour?.destroy();
          return;
        }
        if (direction === 'next') this.tour?.moveNext();
        else this.tour?.movePrevious();
      })
      .catch(() => {
        if (this.tour !== currentTour) return;
        this.navigationPending = false;
        this.tour?.destroy();
      });
  }

  /**
   * The course the student opened during the tour. It is kept because the backpack is a global
   * page: going back from there, the URL no longer names a course.
   */
  private openCourse(): string {
    const id = /\/courses\/([^/?#]+)/.exec(this.router.url)?.[1];
    // `/courses/market` is the side menu's shortcut to the last course, not a course id.
    if (id && id !== 'market') this.course = id;
    return this.course;
  }

  /** The first selector of the list that matches, in the list's order (not the page's). */
  private find(selectors: string): Element | null {
    for (const selector of selectors.split(',')) {
      const element = document.querySelector(selector);
      if (element) return element;
    }
    return null;
  }

  /**
   * The link navigates on its own (it is the app's real link); the tour moves on and the next
   * step waits for its page to draw while keeping its close button visible.
   */
  private continueOnClick(element: Element | undefined, leaves = false): void {
    this.clickWatch = new AbortController();
    this.marked = element ?? null;
    this.marked?.classList.add('student-tour-click-here');
    const go = (): void => {
      // Read before the link navigates: the next page may not name the course.
      this.openCourse();
      this.stopClickWatch();
      this.transitioning = true;
      // A practice node takes the student to its own screen, and the tour ends with that
      // navigation: it does not go on to the next step meanwhile.
      if (!leaves) this.tour?.moveNext();
    };
    const signal = this.clickWatch.signal;
    element?.addEventListener('click', go, { signal });
    // The course card opens on Enter by itself, without a click event.
    element?.addEventListener(
      'keydown',
      event => {
        if (event instanceof KeyboardEvent && (event.key === 'Enter' || event.key === ' ')) go();
      },
      { signal },
    );
    // Focus on the spot to click, so Enter opens it (after driver.js focuses its close button).
    const spot = this.marked;
    requestAnimationFrame(() => {
      const focusable = spot?.matches(FOCUSABLE) ? spot : spot?.querySelector(FOCUSABLE);
      if (focusable instanceof HTMLElement) focusable.focus();
    });
  }

  private stopClickWatch(): void {
    this.clickWatch?.abort();
    this.clickWatch = null;
    this.marked?.classList.remove('student-tour-click-here');
    this.marked = null;
  }

  /**
   * The robot sits outside the popover, just under it, so the popover hides its lower edge as the
   * wizard card does. A frame loop keeps it on the popover while driver.js moves it around.
   */
  private placeRobot(popover: PopoverDOM): void {
    if (!this.robot) {
      this.robot = createComponent(PlatformMascotComponent, {
        environmentInjector: this.injector,
      });
      this.robot.setInput('kind', this.mascot());
      this.robot.setInput('mood', 'idle');
      this.appRef.attachView(this.robot.hostView);
      const host = this.robot.location.nativeElement as HTMLElement;
      host.classList.add('student-tour-robot');
      host.setAttribute('aria-hidden', 'true');
      document.body.append(host);
    }
    const host = this.robot.location.nativeElement as HTMLElement;
    this.popover = popover;
    cancelAnimationFrame(this.frame);
    let shift = 0;
    let lastTarget = '';
    let frames = 0;
    const follow = (): void => {
      // driver.js places the card while it still animates from the previous step (400 ms). Coming
      // from another page it measures too early and nothing changes afterwards, so place it once
      // more when the animation is over.
      if (++frames === SETTLE_FRAMES) this.tour?.refresh();
      // driver.js measures the element once. Pages that load in parts resize it, or Angular draws
      // it again: measure again then, or look for the new one.
      // An element replaced on the same page can be re-highlighted; an element removed during
      // navigation belongs to the previous page and must not restart that step.
      const showing = popover.wrapper.isConnected && popover.wrapper.style.display !== 'none';
      const active = this.tour?.getActiveElement();
      if (showing && active && !active.isConnected && !this.transitioning) {
        this.tour?.moveTo(this.tour.getActiveIndex() ?? 0);
        return;
      }
      const rect = active?.getBoundingClientRect();
      const target = rect ? `${rect.top} ${rect.left} ${rect.width} ${rect.height}` : '';
      if (lastTarget && target !== lastTarget) this.tour?.refresh();
      lastTarget = target;
      const box = popover.wrapper.getBoundingClientRect();
      // No robot without a mascot. A hidden popover (a page or an element still loading) hides
      // the robot too.
      const robot = this.mascot() !== 'NONE';
      host.style.visibility = box.width === 0 || !robot ? 'hidden' : '';
      const head = robot ? host.offsetHeight * 0.8 : 0;
      // The head must neither leave the screen nor cover what the step points at: when the card is
      // under the highlighted element (or at the top of the screen), the card moves down until the
      // whole head fits in between, and the arrow goes away.
      const top = box.top - shift;
      // Never past the bottom of the screen: a card with no room below keeps its place, and the
      // head overlaps what is above it instead of the card losing its buttons.
      const below = Math.max(0, window.innerHeight - HEAD_MARGIN_PX - (box.bottom - shift));
      const room = Math.min(
        below,
        Math.max(0, head + this.headroom(box, host.offsetWidth, top) - top),
      );
      if (box.width > 0 && room !== shift) {
        shift = room;
        popover.wrapper.style.translate = shift ? `0 ${shift}px` : '';
        popover.arrow.style.visibility = shift ? 'hidden' : '';
      }
      host.style.left = `${box.left + box.width / 2 - host.offsetWidth / 2}px`;
      host.style.top = `${top + shift - head}px`;
      // ponytail: per-frame sync, swap for a ResizeObserver plus scroll listener if it ever costs.
      this.frame = requestAnimationFrame(follow);
    };
    follow();
    this.flyIn(host);
  }

  /**
   * Lowest point the robot's head may reach from above: under the highlighted element when the
   * card sits below it and the robot would fall on it, otherwise a margin from the screen's top.
   */
  private headroom(card: DOMRect, robotWidth: number, cardTop: number): number {
    const target = this.tour?.getActiveElement()?.getBoundingClientRect();
    const middle = card.left + card.width / 2;
    const sharesColumn =
      target !== undefined &&
      target.left < middle + robotWidth / 2 &&
      target.right > middle - robotWidth / 2;
    return sharesColumn && target.top < cardTop
      ? Math.max(HEAD_MARGIN_PX, target.bottom + HEAD_MARGIN_PX)
      : HEAD_MARGIN_PX;
  }

  /** First popover after the wizard: the robot flies from where the wizard left it. */
  private flyIn(host: HTMLElement): void {
    const from = this.handoff;
    this.handoff = null;
    if (!from || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const to = host.getBoundingClientRect();
    const scale = from.width / to.width;
    host.animate(
      [
        {
          transformOrigin: 'top left',
          transform: `translate(${from.left - to.left}px, ${from.top - to.top}px) scale(${scale})`,
        },
        { transformOrigin: 'top left', transform: 'none' },
      ],
      { duration: FLIGHT_MS, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' },
    );
  }

  /**
   * Focus goes where Enter moves the tour on: "next", or the link the student has to click.
   * driver.js focuses the close button right after this hook, so it waits for the next frame.
   */
  private focusNext(popover: PopoverDOM): void {
    requestAnimationFrame(() => {
      // Steps without "next" focus the spot to click instead (see continueOnClick).
      if (popover.nextButton.style.display !== 'none') popover.nextButton.focus();
    });
  }

  /** Enter does what clicking "next" (or "¡A jugar!" on the last step) does. */
  private onEnter(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.repeat) return;
    const focusedControl = event.target instanceof Element && event.target.closest(FOCUSABLE);
    if (focusedControl) return;
    const next = this.popover?.nextButton;
    if (!next || next.style.display === 'none' || this.popover?.wrapper.style.display === 'none') {
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    next.click();
  }

  private stop(): void {
    this.active.set(false);
    document.body.classList.remove(TOUR_OPEN_CLASS);
    this.leaving?.unsubscribe();
    this.leaving = null;
    this.state.running.set(false);
    // Out of the walk the unit goes, unless the student is on the way to a practice node and the
    // course will start the tour again.
    // The flag stays only when the tour was left on purpose (see `keepResume`); the X, Escape or a
    // click outside end it for good.
    if (this.state.keepResume) this.state.keepResume = false;
    else this.state.clearResume();
    // Out of the walk the unit goes, unless the student is on the way to a practice node and the
    // course will start the tour again.
    if (!this.storage.getSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY)) {
      this.state.practiceUnit.set(false);
    }
    this.keys?.abort();
    this.keys = null;
    cancelAnimationFrame(this.frame);
    this.popover = null;
    this.transitioning = false;
    this.navigationPending = false;
    this.stopClickWatch();
    if (this.robot) {
      this.appRef.detachView(this.robot.hostView);
      this.robot.destroy();
      this.robot = null;
    }
    this.tour = null;
    this.steps = [];
  }
}
