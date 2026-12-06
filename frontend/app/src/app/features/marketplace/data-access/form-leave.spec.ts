import { Location } from '@angular/common';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { FormLeave, HISTORY_POSITION } from './form-leave';

describe('FormLeave', () => {
  const dirty = signal(false);
  let leave: FormLeave;
  let router: Router;
  /** What the browser reports as the current history index; undefined when it cannot tell. */
  let position: number | undefined;

  beforeEach(() => {
    dirty.set(false);
    position = undefined;
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: HISTORY_POSITION, useValue: () => position }],
    });
    router = TestBed.inject(Router);
    leave = TestBed.runInInjectionContext(() => new FormLeave(() => dirty()));
  });

  function fireBeforeUnload(): Event {
    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    return event;
  }

  it('lets a clean form go without asking', () => {
    expect(leave.canLeave('/elsewhere')).toBe(true);
    expect(leave.pendingUrl()).toBeNull();
  });

  it('holds back a dirty form and remembers where it was heading', () => {
    dirty.set(true);

    expect(leave.canLeave('/elsewhere')).toBe(false);
    expect(leave.pendingUrl()).toBe('/elsewhere');
  });

  it('keeps the first held URL while the confirmation is open', () => {
    dirty.set(true);
    leave.canLeave('/first');
    leave.canLeave('/second');

    expect(leave.pendingUrl()).toBe('/first');
  });

  it('stays on the page and keeps the form when the user cancels', () => {
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    dirty.set(true);
    leave.canLeave('/elsewhere');

    leave.stay();

    expect(leave.pendingUrl()).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('resumes the held navigation when the user confirms, then asks again afterwards', async () => {
    let allowedDuringNavigation: boolean | undefined;
    vi.spyOn(router, 'navigateByUrl').mockImplementation(() => {
      allowedDuringNavigation = leave.canLeave('/elsewhere');
      return Promise.resolve(true);
    });
    dirty.set(true);
    leave.canLeave('/elsewhere');

    leave.confirm();
    await Promise.resolve();
    await Promise.resolve();

    expect(allowedDuringNavigation).toBe(true);
    expect(leave.canLeave('/other')).toBe(false);
  });

  describe('resuming a held navigation', () => {
    function navigationTriggeredBy(trigger: 'popstate' | 'imperative' | 'hashchange'): void {
      Object.defineProperty(router, 'currentNavigation', { value: () => ({ trigger }) });
    }

    async function confirmHeld(): Promise<ReturnType<typeof vi.fn>> {
      const navigate = vi.fn(() => Promise.resolve(true));
      vi.spyOn(router, 'navigateByUrl').mockImplementation(navigate);
      dirty.set(true);
      leave.canLeave('/courses/C1/market/goals');
      leave.confirm();
      await Promise.resolve();
      return navigate;
    }

    it('replaces the history entry when the browser Back button was pressed', async () => {
      navigationTriggeredBy('popstate');
      position = 4;
      leave = TestBed.runInInjectionContext(() => new FormLeave(() => dirty()));
      position = 3;

      const navigate = await confirmHeld();

      expect(navigate).toHaveBeenCalledWith('/courses/C1/market/goals', { replaceUrl: true });
    });

    it('navigates normally when the browser cannot report history positions', async () => {
      navigationTriggeredBy('popstate');

      const navigate = await confirmHeld();

      expect(navigate).toHaveBeenCalledWith('/courses/C1/market/goals', {
        replaceUrl: false,
      });
    });

    it('pushes a new entry for links, Cancel and menu navigations', async () => {
      navigationTriggeredBy('imperative');

      const navigate = await confirmHeld();

      expect(navigate).toHaveBeenCalledWith('/courses/C1/market/goals', {
        replaceUrl: false,
      });
    });

    it('forgets a popstate once the user stays', async () => {
      navigationTriggeredBy('popstate');
      dirty.set(true);
      leave.canLeave('/first');
      leave.stay();

      navigationTriggeredBy('imperative');
      const navigate = await confirmHeld();

      expect(navigate).toHaveBeenCalledWith('/courses/C1/market/goals', {
        replaceUrl: false,
      });
    });
  });

  describe('staying after the browser Back or Forward button', () => {
    const URL = '/courses/C1/market/goals';
    const STATE = { navigationId: 7 };
    let location: Location;

    beforeEach(() => {
      location = TestBed.inject(Location);
      Object.defineProperty(router, 'currentNavigation', {
        value: () => ({ trigger: 'popstate' }),
      });
      vi.spyOn(location, 'getState').mockReturnValue(STATE);
    });

    function hold(ownPosition: number | undefined, landedAt: number | undefined): FormLeave {
      position = ownPosition;
      const held = TestBed.runInInjectionContext(() => new FormLeave(() => true));
      position = landedAt;
      held.canLeave(URL);
      return held;
    }

    it('puts the held URL back on the entry and moves forward after a Back', () => {
      const replace = vi.spyOn(location, 'replaceState').mockImplementation(() => undefined);
      const go = vi.spyOn(location, 'historyGo').mockImplementation(() => undefined);

      hold(4, 3).stay();

      expect(replace).toHaveBeenCalledWith(URL, '', STATE);
      expect(go).toHaveBeenCalledWith(1);
    });

    it('moves back after a Forward', () => {
      vi.spyOn(location, 'replaceState').mockImplementation(() => undefined);
      const go = vi.spyOn(location, 'historyGo').mockImplementation(() => undefined);

      hold(4, 5).stay();

      expect(go).toHaveBeenCalledWith(-1);
    });

    it('moves the whole distance after a jump of several entries', () => {
      vi.spyOn(location, 'replaceState').mockImplementation(() => undefined);
      const go = vi.spyOn(location, 'historyGo').mockImplementation(() => undefined);

      hold(4, 2).stay();

      expect(go).toHaveBeenCalledWith(2);
    });

    it('leaves the history to the router when the browser cannot report positions', () => {
      const replace = vi.spyOn(location, 'replaceState');
      const go = vi.spyOn(location, 'historyGo');

      hold(undefined, undefined).stay();

      expect(replace).not.toHaveBeenCalled();
      expect(go).not.toHaveBeenCalled();
    });

    it('does not restore when the browser moved away from the entry it landed on', () => {
      const replace = vi.spyOn(location, 'replaceState');
      const go = vi.spyOn(location, 'historyGo');
      const held = hold(4, 3);

      position = 2;
      held.stay();

      expect(replace).not.toHaveBeenCalled();
      expect(go).not.toHaveBeenCalled();
    });

    it('leaves the history alone when the held navigation was not a Back or Forward', () => {
      Object.defineProperty(router, 'currentNavigation', {
        value: () => ({ trigger: 'imperative' }),
      });
      const replace = vi.spyOn(location, 'replaceState');
      const go = vi.spyOn(location, 'historyGo');

      hold(4, 3).stay();

      expect(replace).not.toHaveBeenCalled();
      expect(go).not.toHaveBeenCalled();
    });
  });

  it('leaves without asking after a successful save, even though the form is still dirty', async () => {
    const navigate = vi.spyOn(router, 'navigate').mockImplementation(() => {
      expect(leave.canLeave('/courses/C1/market/goals')).toBe(true);
      return Promise.resolve(true);
    });
    dirty.set(true);

    leave.leaveAfterSave(['/courses', 'C1', 'market', 'goals']);
    await Promise.resolve();

    expect(navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
  });

  it('does not navigate after a save once its page is destroyed', async () => {
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    TestBed.resetTestingModule();
    leave.leaveAfterSave(['/courses', 'C1', 'market', 'goals']);
    await Promise.resolve();

    expect(navigate).not.toHaveBeenCalled();
  });

  it('asks the browser to confirm a reload only while the form is dirty', () => {
    TestBed.tick();
    expect(fireBeforeUnload().defaultPrevented).toBe(false);

    dirty.set(true);
    TestBed.tick();
    expect(fireBeforeUnload().defaultPrevented).toBe(true);

    dirty.set(false);
    TestBed.tick();
    expect(fireBeforeUnload().defaultPrevented).toBe(false);
  });
});
