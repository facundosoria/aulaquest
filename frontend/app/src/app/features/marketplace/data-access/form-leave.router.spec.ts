import { Location, PlatformNavigation } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { FormLeave, HISTORY_POSITION } from './form-leave';
import { FormLeaveConfirmable, unsavedFormGuard } from './unsaved-form.guard';

@Component({
  selector: 'app-test-plain',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class PlainComponent {}

/** Starts clean, like a form just opened; each test makes it dirty when it needs to. */
@Component({
  selector: 'app-test-editor',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class EditorComponent implements FormLeaveConfirmable {
  dirty = false;
  readonly leave = new FormLeave(() => this.dirty);

  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }
}

/**
 * Real router, guard and Location with the router's default resolution ('replace'), as the app
 * runs. The history positions come from the test platform's Navigation API, as the browser
 * reports them.
 */
describe('FormLeave with the real router', () => {
  let location: Location;
  let harness: RouterTestingHarness;
  /** Makes the destination guard send the user to /denied, like a membership check would. */
  let redirectSecret = false;
  /** False stands in for a browser without the Navigation API. */
  let positionsAvailable = true;

  const settle = async (): Promise<void> => {
    for (let i = 0; i < 5; i++) {
      await new Promise<void>(resolve => setTimeout(resolve));
      await harness.fixture.whenStable();
    }
  };

  const editor = (): EditorComponent => {
    const instance: unknown = harness.routeDebugElement?.componentInstance;
    if (!(instance instanceof EditorComponent)) throw new Error('The editor is not on screen');
    return instance;
  };

  async function go(url: string): Promise<void> {
    await harness.navigateByUrl(url);
    await settle();
  }

  /** Browser history traversal: -1 is Back, 1 is Forward, -2 jumps two entries back. */
  async function traverse(delta: number): Promise<void> {
    location.historyGo(delta);
    await settle();
  }

  beforeEach(async () => {
    redirectSecret = false;
    positionsAvailable = true;
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'dashboard', component: PlainComponent },
          { path: 'list', component: PlainComponent },
          { path: 'detail', component: PlainComponent },
          { path: 'editor', component: EditorComponent, canDeactivate: [unsavedFormGuard] },
          { path: 'next', component: PlainComponent },
          { path: 'denied', component: PlainComponent },
          {
            path: 'secret',
            component: PlainComponent,
            canActivate: [
              () => {
                const router = inject(Router);
                return redirectSecret ? router.createUrlTree(['/denied']) : true;
              },
            ],
          },
        ]),
        {
          provide: HISTORY_POSITION,
          useFactory: () => {
            const navigation = inject(PlatformNavigation);
            return () => (positionsAvailable ? navigation.currentEntry?.index : undefined);
          },
        },
      ],
    });
    location = TestBed.inject(Location);
    // Without the initial navigation the router never listens to the browser's popstate events.
    TestBed.inject(Router).initialNavigation();
    harness = await RouterTestingHarness.create();
  });

  describe('Back from the editor, with history [dashboard, list, editor]', () => {
    beforeEach(async () => {
      await go('/dashboard');
      await go('/list');
      await go('/editor');
      editor().dirty = true;
    });

    it('holds the navigation while the form is dirty', async () => {
      await traverse(-1);

      expect(editor().leave.pendingUrl()).toBe('/list');
      expect(location.path()).toBe('/editor');
    });

    it('lets a clean form go straight to the list', async () => {
      editor().dirty = false;

      await traverse(-1);

      expect(location.path()).toBe('/list');
    });

    it('keeps the history when the user stays: the next Back reaches the list', async () => {
      await traverse(-1);
      editor().leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');

      await traverse(-1);

      expect(editor().leave.pendingUrl()).toBe('/list');
    });

    it('keeps the editor and its form when the user stays', async () => {
      const held = editor();
      await traverse(-1);
      held.leave.stay();
      await settle();

      expect(editor()).toBe(held);
      expect(held.leave.pendingUrl()).toBeNull();
    });

    it('lands on the list when the user confirms, and one more Back reaches the dashboard', async () => {
      const held = editor();
      await traverse(-1);
      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/list');

      await traverse(-1);

      expect(location.path()).toBe('/dashboard');
    });

    it('does not duplicate entries: Forward after confirming returns to the editor URL', async () => {
      const held = editor();
      await traverse(-1);
      held.leave.confirm();
      await settle();

      await traverse(1);

      expect(location.path()).toBe('/editor');
    });
  });

  describe('Forward from the editor, with history [list, editor, next]', () => {
    beforeEach(async () => {
      await go('/list');
      await go('/editor');
      await go('/next');
      await traverse(-1);
      editor().dirty = true;
    });

    it('keeps the editor and its URL when the user stays', async () => {
      const held = editor();
      await traverse(1);

      expect(held.leave.pendingUrl()).toBe('/next');
      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');
      expect(editor()).toBe(held);
      expect(held.dirty).toBe(true);
    });

    it('keeps the history when the user stays: Forward asks again and Back reaches the list', async () => {
      const held = editor();
      await traverse(1);
      held.leave.stay();
      await settle();

      await traverse(1);
      expect(held.leave.pendingUrl()).toBe('/next');
      held.leave.stay();
      await settle();

      await traverse(-1);
      expect(held.leave.pendingUrl()).toBe('/list');
    });

    it('goes to the next page when the user confirms', async () => {
      const held = editor();
      await traverse(1);
      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/next');

      await traverse(-1);

      expect(location.path()).toBe('/editor');
    });
  });

  describe('a jump of several entries, with history [dashboard, list, detail, editor]', () => {
    beforeEach(async () => {
      await go('/dashboard');
      await go('/list');
      await go('/detail');
      await go('/editor');
      editor().dirty = true;
    });

    it('keeps the editor and the entries in between when the user stays', async () => {
      const held = editor();
      await traverse(-2);

      expect(held.leave.pendingUrl()).toBe('/list');
      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');

      await traverse(-1);

      expect(held.leave.pendingUrl()).toBe('/detail');
    });

    it('lands on the target when the user confirms, with the entries in between intact', async () => {
      const held = editor();
      await traverse(-2);
      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/list');

      await traverse(-1);
      expect(location.path()).toBe('/dashboard');

      await traverse(2);
      expect(location.path()).toBe('/detail');
    });
  });

  describe('Back pressed twice while the confirmation is open, with history [dashboard, list, editor]', () => {
    beforeEach(async () => {
      await go('/dashboard');
      await go('/list');
      await go('/editor');
      editor().dirty = true;
    });

    it('keeps every entry when the user stays', async () => {
      const held = editor();
      await traverse(-1);
      await traverse(-1);

      expect(held.leave.pendingUrl()).toBe('/list');

      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');
      expect(editor()).toBe(held);

      await traverse(-1);
      expect(held.leave.pendingUrl()).toBe('/list');
      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/list');

      await traverse(-1);

      expect(location.path()).toBe('/dashboard');
    });
  });

  describe('a browser that cannot report history positions', () => {
    beforeEach(() => {
      positionsAvailable = false;
    });

    it('shows the editor under its own URL after staying on a held Forward', async () => {
      await go('/list');
      await go('/editor');
      await go('/next');
      await traverse(-1);
      const held = editor();
      held.dirty = true;

      await traverse(1);
      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');
      expect(editor()).toBe(held);
    });

    it('shows the editor under its own URL after staying on a held Back', async () => {
      await go('/dashboard');
      await go('/list');
      await go('/editor');
      const held = editor();
      held.dirty = true;

      await traverse(-1);
      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');
      expect(editor()).toBe(held);
    });

    it('resumes a confirmed Back as a normal navigation', async () => {
      await go('/dashboard');
      await go('/list');
      await go('/editor');
      const held = editor();
      held.dirty = true;

      await traverse(-1);
      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/list');
    });
  });

  describe('a destination whose guard redirects', () => {
    beforeEach(async () => {
      await go('/secret');
      await go('/editor');
      editor().dirty = true;
      redirectSecret = true;
    });

    it('asks once and lands on the redirect target after a confirmed Back', async () => {
      const held = editor();
      await traverse(-1);
      expect(held.leave.pendingUrl()).toBe('/secret');

      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/denied');
      expect(held.leave.pendingUrl()).toBeNull();
    });

    it('asks once and lands on the redirect target after a confirmed link', async () => {
      const held = editor();
      await harness.navigateByUrl('/secret');
      expect(held.leave.pendingUrl()).toBe('/secret');

      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/denied');
      expect(held.leave.pendingUrl()).toBeNull();
    });
  });

  describe('navigations that are not browser history', () => {
    beforeEach(async () => {
      await go('/dashboard');
      await go('/editor');
      editor().dirty = true;
    });

    it('resumes a link as a normal push after confirming', async () => {
      const held = editor();
      await harness.navigateByUrl('/list');
      expect(held.leave.pendingUrl()).toBe('/list');

      held.leave.confirm();
      await settle();

      expect(location.path()).toBe('/list');

      await traverse(-1);

      expect(location.path()).toBe('/editor');
    });

    it('stays put when the user declines a link', async () => {
      const held = editor();
      await harness.navigateByUrl('/list');
      held.leave.stay();
      await settle();

      expect(location.path()).toBe('/editor');
    });

    it('leaves without asking after a save', async () => {
      editor().leave.leaveAfterSave(['/next']);
      await settle();

      expect(location.path()).toBe('/next');
    });
  });
});
