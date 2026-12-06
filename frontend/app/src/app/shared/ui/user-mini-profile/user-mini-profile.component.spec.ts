import { HttpErrorResponse } from '@angular/common/http';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../core/i18n/i18n-testing';
import { MiniProfile } from '../../../core/models/mini-profile.model';
import { ApiError } from '../../../core/models/problem-details.model';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import { UserMiniProfileComponent } from './user-mini-profile.component';

const CARD: MiniProfile = {
  id: 'u-1',
  publicRef: 'Kq3VnX8mTz2LwYb5RcDeFg',
  firstNames: 'Ana',
  lastNames: 'Torres',
  githubUsername: 'anat',
  avatarUrl: null,
  bannerUrl: null,
  description: 'Me gusta el backend',
};

@Component({
  imports: [UserMiniProfileComponent],
  template: `
    <app-user-mini-profile userId="u-1" name="Ana Torres">
      <span class="visible-name">Ana Torres</span>
    </app-user-mini-profile>
  `,
})
class Host {}

@Component({
  imports: [UserMiniProfileComponent],
  template: `
    <app-user-mini-profile [userId]="userId()" name="Ana Torres">
      <span class="visible-name">Ana Torres</span>
    </app-user-mini-profile>
  `,
})
class ChangingHost {
  readonly userId = signal('u-1');
}

@Component({
  imports: [UserMiniProfileComponent],
  template: `
    <app-user-mini-profile
      userId="u-1"
      name="Ana Torres"
      [openOnHover]="hover()"
      [publicRef]="ref()"
    >
      <span class="visible-name">Ana Torres</span>
      <a miniProfileLink class="profile-link" href="/profile/public/u-1">Ana Torres</a>
    </app-user-mini-profile>
  `,
})
class HoverHost {
  readonly hover = signal(true);
  readonly ref = signal<string | null>(null);
}

class MiniProfileServiceStub {
  requested: string[] = [];
  response = new Subject<MiniProfile>();

  get(id: string): Observable<MiniProfile> {
    this.requested.push(id);
    return this.response;
  }
}

describe('UserMiniProfileComponent', () => {
  let fixture: ComponentFixture<Host>;
  let service: MiniProfileServiceStub;

  const trigger = (): HTMLButtonElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
  const panelText = (): string => document.body.querySelector('[role="dialog"]')?.textContent ?? '';

  const open = async (): Promise<void> => {
    trigger().click();
    fixture.detectChanges();
    await fixture.whenStable();
  };

  beforeEach(async () => {
    service = new MiniProfileServiceStub();
    await TestBed.configureTestingModule({
      imports: [Host],
      providers: [
        provideRouter([]),
        provideFakeI18n(spanishSubset('userMiniProfile')),
        { provide: MiniProfileService, useValue: service },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  it('names the trigger after the person and shows the projected content', () => {
    expect(trigger().getAttribute('aria-label')).toBe('Ver mini perfil de Ana Torres');
    expect(trigger().querySelector('.visible-name')?.textContent).toBe('Ana Torres');
  });

  it('does not read the card until it opens', () => {
    expect(service.requested).toEqual([]);
  });

  it('reads the card of the account when it opens and shows it', async () => {
    await open();
    expect(service.requested).toEqual(['u-1']);

    service.response.next(CARD);
    fixture.detectChanges();

    expect(panelText()).toContain('Ana Torres');
    expect(panelText()).toContain('@anat');
    expect(panelText()).toContain('Me gusta el backend');
    const link = document.body.querySelector<HTMLAnchorElement>('[role="dialog"] a')!;
    expect(link.getAttribute('href')).toBe('/profile/public/Kq3VnX8mTz2LwYb5RcDeFg');
    expect(link.getAttribute('href')).not.toContain('u-1');
  });

  it('links with the id while the service does not send a reference', async () => {
    await open();
    service.response.next({ ...CARD, publicRef: undefined });
    fixture.detectChanges();

    const link = document.body.querySelector<HTMLAnchorElement>('[role="dialog"] a')!;
    expect(link.getAttribute('href')).toBe('/profile/public/u-1');
  });

  describe('profile details', () => {
    const DETAILED: MiniProfile = {
      ...CARD,
      country: 'AR',
      city: 'Córdoba',
      timeZone: 'America/Argentina/Cordoba',
      workplace: 'Techforb',
      socialLinks: [
        'https://www.linkedin.com/in/ana-torres',
        'https://github.com/anat',
        'https://anatorres.dev/',
      ],
    };

    const links = (): HTMLAnchorElement[] =>
      Array.from(document.body.querySelectorAll<HTMLAnchorElement>('.socials a'));

    it('shows where the person is, their local time and their workplace', async () => {
      await open();
      service.response.next(DETAILED);
      fixture.detectChanges();

      expect(panelText()).toContain('Córdoba, Argentina');
      expect(panelText()).toContain('ahora son las');
      expect(panelText()).toContain('Techforb');
    });

    it('shows one link per saved address, each naming the network and opening in a new tab', async () => {
      await open();
      service.response.next(DETAILED);
      fixture.detectChanges();

      expect(links().map(link => link.getAttribute('href'))).toEqual([
        'https://www.linkedin.com/in/ana-torres',
        'https://github.com/anat',
        'https://anatorres.dev/',
      ]);
      expect(links().map(link => link.getAttribute('aria-label'))).toEqual([
        'LinkedIn de Ana Torres (se abre en una pestaña nueva)',
        'GitHub de Ana Torres (se abre en una pestaña nueva)',
        'Sitio web de Ana Torres (se abre en una pestaña nueva)',
      ]);
      for (const link of links()) {
        expect(link.getAttribute('target')).toBe('_blank');
        expect(link.getAttribute('rel')).toBe('noopener noreferrer');
      }
    });

    it('shows only the time when the person set a time zone but no place', async () => {
      await open();
      service.response.next({ ...CARD, timeZone: 'America/Argentina/Cordoba' });
      fixture.detectChanges();

      expect(panelText()).toContain('ahora son las');
      expect(panelText()).not.toContain('·');
    });

    it('leaves out everything the person did not fill in', async () => {
      await open();
      service.response.next({ ...CARD, city: '  ', workplace: '', socialLinks: [] });
      fixture.detectChanges();

      expect(document.body.querySelector('.facts')).toBeNull();
      expect(document.body.querySelector('.socials')).toBeNull();
      expect(panelText()).not.toContain('Sin especificar');
    });

    it('does not draw a link for an address that is not http(s)', async () => {
      await open();
      service.response.next({
        ...CARD,
        socialLinks: ['javascript:alert(1)', 'https://github.com/anat'],
      });
      fixture.detectChanges();

      expect(links().map(link => link.getAttribute('href'))).toEqual(['https://github.com/anat']);
    });

    it('draws an address once when the service sends it twice', async () => {
      await open();
      service.response.next({
        ...CARD,
        socialLinks: [
          'https://www.linkedin.com/in/ana-torres',
          'https://github.com/anat',
          'https://www.linkedin.com/in/ana-torres',
        ],
      });
      fixture.detectChanges();

      expect(links().map(link => link.getAttribute('href'))).toEqual([
        'https://www.linkedin.com/in/ana-torres',
        'https://github.com/anat',
      ]);
    });

    describe('local time', () => {
      const CORDOBA: MiniProfile = { ...CARD, timeZone: 'America/Argentina/Cordoba' };

      beforeEach(() => {
        // Only the clock is faked: promises and the popover's own timers stay real.
        vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
        vi.setSystemTime(new Date('2026-10-20T13:59:00Z')); // 10:59 in Córdoba
      });

      afterEach(() => vi.useRealTimers());

      it('keeps the time moving while the card stays open', async () => {
        await open();
        service.response.next(CORDOBA);
        fixture.detectChanges();
        expect(panelText()).toContain('10:59');

        // The next tick lands at 14:05Z, which is 11:05 in Córdoba.
        vi.setSystemTime(new Date('2026-10-20T14:04:00Z'));
        vi.advanceTimersByTime(60_000);
        fixture.detectChanges();

        expect(panelText()).toContain('11:05');
        expect(panelText()).not.toContain('10:59');
      });

      it('stops the clock when the card closes', async () => {
        await open();
        service.response.next(CORDOBA);
        fixture.detectChanges();
        expect(vi.getTimerCount()).toBe(1);

        trigger().click();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(vi.getTimerCount()).toBe(0);
      });
    });
  });

  it('says the person is unavailable when the account answers 404', async () => {
    await open();
    service.response.error(new HttpErrorResponse({ status: 404 }));
    fixture.detectChanges();

    expect(panelText()).toContain(
      'No encontramos este perfil. Puede que la cuenta ya no esté disponible.',
    );
  });

  it('says the person is unavailable when the interceptor turns the 404 into an ApiError', async () => {
    await open();
    service.response.error(
      new ApiError(
        {
          type: 'https://tpi.utn.frc/errors/route-not-found',
          title: 'Route not found',
          status: 404,
          detail: 'The requested route does not exist.',
          instance: '/api/users/profile/u-1/mini',
          requestId: 'r-1',
        },
        null,
      ),
    );
    fixture.detectChanges();

    expect(panelText()).toContain(
      'No encontramos este perfil. Puede que la cuenta ya no esté disponible.',
    );
  });

  it('offers a retry when the card cannot be loaded', async () => {
    await open();
    service.response.error(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    expect(panelText()).toContain('No pudimos cargar el perfil.');

    service.response = new Subject<MiniProfile>();
    document.body.querySelector<HTMLButtonElement>('[role="dialog"] button')!.click();
    fixture.detectChanges();

    expect(service.requested).toEqual(['u-1', 'u-1']);
  });

  describe('opening on hover', () => {
    let hovered: ComponentFixture<HoverHost>;
    let router: Router;

    const root = (): HTMLElement => hovered.nativeElement as HTMLElement;
    const host = (): HTMLElement => root().querySelector<HTMLElement>('app-user-mini-profile')!;
    const hoverTrigger = (): HTMLButtonElement =>
      root().querySelector<HTMLButtonElement>('.tpi-popover-trigger')!;
    const isOpen = (): boolean => document.body.querySelector('[role="dialog"]') !== null;
    const settle = async (): Promise<void> => {
      hovered.detectChanges();
      await hovered.whenStable();
    };
    const advance = async (ms: number): Promise<void> => {
      vi.advanceTimersByTime(ms);
      await settle();
    };
    const mouseClick = (init: MouseEventInit = {}): void => {
      hoverTrigger().dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1, ...init }));
    };

    beforeEach(() => {
      fixture.destroy();
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      vi.stubGlobal('matchMedia', () => ({ matches: true }));
      hovered = TestBed.createComponent(HoverHost);
      hovered.detectChanges();
      router = TestBed.inject(Router);
      vi.spyOn(router, 'navigate').mockResolvedValue(true);
    });

    afterEach(() => {
      hovered.destroy();
      vi.useRealTimers();
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    });

    it('opens after the pointer rests on the name, not before', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(199);
      expect(isOpen()).toBe(false);

      await advance(1);
      expect(isOpen()).toBe(true);
      expect(service.requested).toEqual(['u-1']);
    });

    it('opens nothing when the pointer only sweeps across the name', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(100);
      host().dispatchEvent(new MouseEvent('mouseleave'));
      await advance(1000);

      expect(isOpen()).toBe(false);
      expect(service.requested).toEqual([]);
    });

    it('closes once the pointer leaves, and stays open while it crosses to the card', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(200);
      host().dispatchEvent(new MouseEvent('mouseleave'));
      await advance(250);
      document.body.querySelector('.card')!.dispatchEvent(new MouseEvent('mouseenter'));
      await advance(1000);
      expect(isOpen()).toBe(true);

      document.body.querySelector('.card')!.dispatchEvent(new MouseEvent('mouseleave'));
      await advance(300);
      expect(isOpen()).toBe(false);
    });

    it('keeps a card opened with the keyboard or a press when the pointer passes by', async () => {
      hoverTrigger().click();
      await settle();
      expect(isOpen()).toBe(true);

      host().dispatchEvent(new MouseEvent('mouseenter'));
      host().dispatchEvent(new MouseEvent('mouseleave'));
      await advance(1000);

      expect(isOpen()).toBe(true);
    });

    it('does not bring back a card that was dismissed while the open was pending', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      hoverTrigger().click();
      await settle();
      hoverTrigger().click();
      await settle();
      expect(isOpen()).toBe(false);

      await advance(1000);
      expect(isOpen()).toBe(false);
    });

    it('opens again when the pointer comes back before the close has been flushed', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(200);
      host().dispatchEvent(new MouseEvent('mouseleave'));
      // The close timer fires here and nothing is rendered yet.
      vi.advanceTimersByTime(300);

      host().dispatchEvent(new MouseEvent('mouseenter'));
      await settle();
      await advance(200);

      expect(isOpen()).toBe(true);
    });

    it('does not take a card reopened with the keyboard for one the pointer opened', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(200);
      expect(isOpen()).toBe(true);

      // Closed and opened again before anything is rendered, like a quick Escape and Enter.
      hoverTrigger().click();
      hoverTrigger().click();
      await settle();
      expect(isOpen()).toBe(true);

      host().dispatchEvent(new MouseEvent('mouseleave'));
      await advance(1000);

      expect(isOpen()).toBe(true);
    });

    it('goes to the profile when the name is clicked with the mouse', async () => {
      hovered.componentInstance.ref.set('ref-1');
      hovered.detectChanges();
      mouseClick();
      await settle();

      expect(router.navigate).toHaveBeenCalledWith(['/profile/public', 'ref-1']);
      expect(isOpen()).toBe(false);
      expect(service.requested).toEqual([]);
    });

    it('falls back to the id when the account has no public reference', async () => {
      mouseClick();
      await settle();

      expect(router.navigate).toHaveBeenCalledWith(['/profile/public', 'u-1']);
    });

    it('opens the profile in a new tab with Ctrl, Cmd or Shift and with the middle button', async () => {
      const open = vi.spyOn(globalThis, 'open').mockReturnValue(null);

      mouseClick({ ctrlKey: true });
      mouseClick({ metaKey: true });
      mouseClick({ shiftKey: true });
      hoverTrigger().dispatchEvent(
        new MouseEvent('auxclick', { bubbles: true, button: 1, cancelable: true }),
      );
      await settle();

      expect(open).toHaveBeenCalledTimes(4);
      expect(open).toHaveBeenCalledWith('/profile/public/u-1', '_blank', 'noopener');
      expect(router.navigate).not.toHaveBeenCalled();
    });

    describe('with a native link in the miniProfileLink slot', () => {
      const link = (): HTMLAnchorElement =>
        root().querySelector<HTMLAnchorElement>('.profile-link')!;

      it('renders the link beside the trigger button, never inside it', () => {
        expect(link()).not.toBeNull();
        expect(hoverTrigger().contains(link())).toBe(false);
        expect(host().contains(link())).toBe(true);
      });

      it('opens the card when the pointer rests on the link', async () => {
        link().dispatchEvent(new MouseEvent('mouseenter'));
        host().dispatchEvent(new MouseEvent('mouseenter'));
        await advance(200);

        expect(isOpen()).toBe(true);
      });

      it('leaves a click on the link to the browser', async () => {
        const reached = vi.fn((event: Event) => event.preventDefault());
        root().addEventListener('click', reached);

        link().dispatchEvent(
          new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1 }),
        );
        link().dispatchEvent(
          new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1, ctrlKey: true }),
        );
        await settle();

        // The component neither stopped the click nor took over the navigation.
        expect(reached).toHaveBeenCalledTimes(2);
        expect(router.navigate).not.toHaveBeenCalled();
        expect(isOpen()).toBe(false);
      });

      it('leaves a middle click on the link to the browser', () => {
        const open = vi.spyOn(globalThis, 'open').mockReturnValue(null);
        const middle = new MouseEvent('auxclick', { bubbles: true, cancelable: true, button: 1 });

        link().dispatchEvent(middle);

        expect(middle.defaultPrevented).toBe(false);
        expect(open).not.toHaveBeenCalled();
      });
    });

    it('leaves a keyboard or screen reader activation to the card', async () => {
      hoverTrigger().click();
      await settle();

      expect(router.navigate).not.toHaveBeenCalled();
      expect(isOpen()).toBe(true);
    });

    it('leaves a tap to the card, so a hybrid device can still see it', async () => {
      const tap = new MouseEvent('click', { bubbles: true, detail: 1 });
      Object.defineProperty(tap, 'pointerType', { value: 'touch' });
      hoverTrigger().dispatchEvent(tap);
      await settle();

      expect(router.navigate).not.toHaveBeenCalled();
      expect(isOpen()).toBe(true);
    });

    it('falls back to the card on press when the device cannot hover', async () => {
      vi.stubGlobal('matchMedia', () => ({ matches: false }));
      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(1000);
      expect(isOpen()).toBe(false);

      mouseClick();
      await settle();
      expect(router.navigate).not.toHaveBeenCalled();
      expect(isOpen()).toBe(true);
    });

    it('does nothing on hover unless it is turned on', async () => {
      hovered.componentInstance.hover.set(false);
      hovered.detectChanges();

      host().dispatchEvent(new MouseEvent('mouseenter'));
      await advance(1000);
      expect(service.requested).toEqual([]);

      // Without hover, a click keeps its usual job: it opens the card instead of leaving the page.
      mouseClick();
      await settle();
      expect(router.navigate).not.toHaveBeenCalled();
      expect(isOpen()).toBe(true);
    });

    it('drops a pending open when the component is destroyed', async () => {
      host().dispatchEvent(new MouseEvent('mouseenter'));
      hovered.destroy();
      await advance(1000);

      expect(service.requested).toEqual([]);
      expect(vi.getTimerCount()).toBe(0);
    });
  });

  describe('when the same component is pointed at another person', () => {
    let changing: ComponentFixture<ChangingHost>;

    beforeEach(() => {
      fixture.destroy();
      changing = TestBed.createComponent(ChangingHost);
      changing.detectChanges();
    });

    afterEach(() => changing.destroy());

    const openChanging = async (): Promise<void> => {
      (changing.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('.tpi-popover-trigger')!
        .click();
      changing.detectChanges();
      await changing.whenStable();
    };

    it('drops the previous card and reads the new person while it is open', async () => {
      await openChanging();
      service.response.next(CARD);
      changing.detectChanges();
      expect(panelText()).toContain('Ana Torres');

      service.response = new Subject<MiniProfile>();
      changing.componentInstance.userId.set('u-2');
      changing.detectChanges();

      expect(service.requested).toEqual(['u-1', 'u-2']);
      expect(panelText()).not.toContain('Me gusta el backend');
    });

    it('does not read anyone until the card opens', () => {
      changing.componentInstance.userId.set('u-2');
      changing.detectChanges();

      expect(service.requested).toEqual([]);
    });
  });
});
