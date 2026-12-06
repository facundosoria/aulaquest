import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../config/system-settings/system-settings.testing';
import { NOTIFICATION_EVENT_SOURCE_FACTORY } from '../../../features/notifications/data-access/services/notifications.service';
import { ChatPanelStateService } from '../../../features/chat/data-access/chat-panel-state.service';
import { ChatUnreadPollingService } from '../../../features/chat/data-access/chat-unread-polling.service';
import { provideFakeI18n, spanishI18n } from '../../i18n/i18n-testing';
import { meWithRole } from '../../../testing/me-with-role.testing';
import { DesktopViewportService } from '../../services/desktop-viewport.service';
import { TokenStoreService } from '../../services/token-store.service';
import { TopbarComponent } from './topbar.component';

describe('TopbarComponent', () => {
  let fixture: ComponentFixture<TopbarComponent>;
  const isDesktop = signal(true);
  const unreadTotal = signal(0);
  const sessionOpen = signal(true);
  const polling = { total: unreadTotal, sessionOpen, start: vi.fn(), stop: vi.fn() };
  const createPolling = vi.fn(() => polling);

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const trigger = (): HTMLButtonElement => host().querySelector<HTMLButtonElement>('.me-chip')!;
  const menu = (): HTMLElement | null => host().querySelector('#account-menu');

  beforeEach(() => {
    isDesktop.set(true);
    unreadTotal.set(0);
    sessionOpen.set(true);
    polling.start.mockClear();
    polling.stop.mockClear();
    createPolling.mockClear();
    TestBed.configureTestingModule({
      imports: [TopbarComponent],
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        { provide: ChatUnreadPollingService, useFactory: createPolling },
        { provide: DesktopViewportService, useValue: { isDesktop } },
        provideSystemSettingsTesting(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n({ 'navbar.roles.PROFESSOR': 'Profesor' }),
        {
          // The bell opens an SSE stream on creation; jsdom has no EventSource.
          provide: NOTIFICATION_EVENT_SOURCE_FACTORY,
          useValue: (): EventSource =>
            ({
              addEventListener: (): void => undefined,
              close: (): void => undefined,
            }) as unknown as EventSource,
        },
      ],
    });
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('PROFESSOR'),
      organizationId: 'org-tup',
      organizationSlug: 'tup',
    });
    fixture = TestBed.createComponent(TopbarComponent);
    fixture.componentRef.setInput('user', {
      firstName: 'Fabio',
      lastName: 'Bruschetti',
      role: 'PROFESSOR',
    });
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('shows only the avatar in the bar, and the name and role inside the account menu', () => {
    expect(trigger().textContent?.trim()).toBe('FB');
    expect(trigger().querySelector('svg')).toBeNull();
    expect(host().querySelector('app-quick-search')).toBeNull();

    trigger().click();
    fixture.detectChanges();

    expect(menu()?.textContent).toContain('Fabio');
    expect(menu()?.textContent).toContain('Profesor');
  });

  it('does not instantiate chat polling or render notification controls for a platform session', () => {
    fixture.destroy();
    TestBed.resetTestingModule();
    polling.start.mockClear();
    polling.stop.mockClear();
    createPolling.mockClear();
    TestBed.configureTestingModule({
      imports: [TopbarComponent],
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        { provide: ChatUnreadPollingService, useFactory: createPolling },
        provideSystemSettingsTesting(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n({ 'navbar.roles.PROFESSOR': 'Profesor' }),
        {
          provide: NOTIFICATION_EVENT_SOURCE_FACTORY,
          useValue: (): EventSource =>
            ({
              addEventListener: (): void => undefined,
              close: (): void => undefined,
            }) as unknown as EventSource,
        },
      ],
    });
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('ADMIN'),
      organizationId: null,
      organizationSlug: null,
    });
    fixture = TestBed.createComponent(TopbarComponent);
    fixture.componentRef.setInput('user', {
      firstName: 'Ana',
      lastName: 'Pérez',
      role: 'ADMIN',
    });
    fixture.componentRef.setInput('isPlatform', true);
    fixture.detectChanges();

    expect(host().querySelector('app-notification-bell')).toBeNull();
    expect(host().querySelector('.chat-trigger')).toBeNull();
    expect(createPolling).not.toHaveBeenCalled();
    expect(polling.start).not.toHaveBeenCalled();

    trigger().click();
    fixture.detectChanges();

    expect(menu()?.querySelector('a[href="/platform/profile"]')).not.toBeNull();
  });

  describe('profile photo', () => {
    const URL_A = 'https://files.example/fabio-a.png';
    const withPhoto = (url: string | null): void => {
      fixture.componentRef.setInput('user', {
        firstName: 'Fabio',
        lastName: 'Bruschetti',
        role: 'PROFESSOR',
        avatarUrl: url,
      });
      fixture.detectChanges();
    };
    const chipPhoto = (): HTMLImageElement | null => trigger().querySelector('img.me-photo');

    it('shows the photo instead of the initials, in the chip and in the account menu', () => {
      withPhoto(URL_A);
      trigger().click();
      fixture.detectChanges();

      expect(chipPhoto()?.getAttribute('src')).toBe(URL_A);
      expect(trigger().querySelector('.tpi-initials')).toBeNull();
      expect(menu()?.querySelector('.menu-head img.me-photo')?.getAttribute('src')).toBe(URL_A);
      expect(menu()?.querySelector('.menu-head .tpi-initials')).toBeNull();
    });

    it('keeps the initials when the user has no photo', () => {
      withPhoto(null);

      expect(chipPhoto()).toBeNull();
      expect(trigger().textContent).toContain('FB');
    });

    it('falls back to the initials and asks for a fresh url once when the photo fails', () => {
      let expired = 0;
      fixture.componentInstance.photoExpired.subscribe(() => (expired += 1));
      withPhoto(URL_A);

      chipPhoto()!.dispatchEvent(new Event('error'));
      fixture.detectChanges();

      expect(chipPhoto()).toBeNull();
      expect(trigger().textContent).toContain('FB');
      expect(expired).toBe(1);

      // The fresh url shows up; if it fails too, it does not ask again.
      withPhoto('https://files.example/fabio-b.png');
      expect(chipPhoto()?.getAttribute('src')).toBe('https://files.example/fabio-b.png');
      chipPhoto()!.dispatchEvent(new Event('error'));
      fixture.detectChanges();

      expect(chipPhoto()).toBeNull();
      expect(expired).toBe(1);
    });
  });

  it('offers "Mis credenciales de Git" right after the AI keys for a professor', () => {
    trigger().click();
    fixture.detectChanges();

    const hrefs = Array.from(menu()!.querySelectorAll('a.menu-item')).map(item =>
      item.getAttribute('href'),
    );
    const aiKeys = hrefs.indexOf('/profile/ai-keys');
    const gitCredentials = hrefs.indexOf('/profile/git-credentials');

    expect(aiKeys).toBeGreaterThanOrEqual(0);
    expect(gitCredentials).toBe(aiKeys + 1);
    expect(menu()!.textContent).toContain('navbar.account.gitCredentials');
  });

  it('hides the Git credentials for a student without the read capability', () => {
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('STUDENT'),
      organizationId: 'org-tup',
      organizationSlug: 'tup',
    });
    fixture.componentRef.setInput('user', {
      firstName: 'Ada',
      lastName: 'Lovelace',
      role: 'STUDENT',
    });
    fixture.detectChanges();
    trigger().click();
    fixture.detectChanges();

    expect(menu()!.querySelector('a[href="/profile/git-credentials"]')).toBeNull();
    expect(menu()!.querySelector('a[href="/profile/ai-keys"]')).toBeNull();
  });

  it('offers "Mi key de IA" to a student and not to a professor', () => {
    trigger().click();
    fixture.detectChanges();
    expect(menu()!.querySelector('a[href="/profile/assistant-key"]')).toBeNull();

    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('STUDENT'),
      organizationId: 'org-tup',
      organizationSlug: 'tup',
    });
    fixture.componentRef.setInput('user', {
      firstName: 'Ada',
      lastName: 'Lovelace',
      role: 'STUDENT',
    });
    fixture.detectChanges();

    expect(menu()!.querySelector('a[href="/profile/assistant-key"]')).not.toBeNull();
  });

  it('hides the student key entry after a 404', () => {
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('STUDENT'),
      organizationId: 'org-tup',
      organizationSlug: 'tup',
    });
    fixture.componentRef.setInput('user', {
      firstName: 'Ada',
      lastName: 'Lovelace',
      role: 'STUDENT',
    });
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    const request = http.expectOne(req => req.url.endsWith('/llm/me/assistant-key'));
    request.flush({}, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    trigger().click();
    fixture.detectChanges();
    expect(menu()!.querySelector('a[href="/profile/assistant-key"]')).toBeNull();
  });

  it('offers the light and dark theme in the account menu, with no color blind or dyslexia switch', () => {
    trigger().click();
    fixture.detectChanges();
    const labels = Array.from(menu()!.querySelectorAll('generic-segmented button')).map(button =>
      button.textContent?.trim(),
    );

    expect(labels).toContain('navbar.account.dark');
    expect(labels).toContain('navbar.account.light');
    // This spec's fake port echoes keys, so check the keys exist in the real dictionary too.
    const spanish = spanishI18n();
    expect(spanish.t('navbar.account.dark')).toBe('Oscuro');
    expect(spanish.t('navbar.account.light')).toBe('Claro');
    expect(menu()!.querySelector('generic-switch')).toBeNull();
  });

  it('puts the chat panel trigger next to the notifications for students and professors only', () => {
    const chatLink = (): Element | null => host().querySelector('.inbox > generic-popover');
    expect(chatLink()).not.toBeNull();

    for (const role of ['GESTOR', 'ADMIN'] as const) {
      fixture.componentRef.setInput('user', { firstName: 'Ada', lastName: 'Lovelace', role });
      fixture.detectChanges();
      expect(chatLink()).toBeNull();
    }
  });

  describe('chat panel wiring', () => {
    const chatBadge = (): HTMLElement | null =>
      host().querySelector('.inbox > generic-popover generic-badge');
    const chatTrigger = (): HTMLElement | null =>
      host().querySelector('.inbox > generic-popover button');

    it('starts the unread polling for roles that have the chat', () => {
      expect(polling.start).toHaveBeenCalled();
    });

    it('does not start the unread polling while a gate keeps the chat closed', () => {
      sessionOpen.set(false);
      polling.start.mockClear();
      polling.stop.mockClear();

      const gated = TestBed.createComponent(TopbarComponent);
      gated.componentRef.setInput('user', {
        firstName: 'Fabio',
        lastName: 'Bruschetti',
        role: 'PROFESSOR',
      });
      gated.detectChanges();

      expect(polling.start).not.toHaveBeenCalled();
      expect(polling.stop).toHaveBeenCalled();
    });

    it('admins have no chat: no unread polling and no panel', () => {
      const state = TestBed.inject(ChatPanelStateService);
      polling.stop.mockClear();

      fixture.componentRef.setInput('user', {
        firstName: 'Ada',
        lastName: 'Lovelace',
        role: 'ADMIN',
      });
      fixture.detectChanges();

      expect(polling.stop).toHaveBeenCalled();
      expect(state.available()).toBe(false);
    });

    it('stops the unread polling when the signed-in role has no chat', () => {
      fixture.componentRef.setInput('user', {
        firstName: 'Ada',
        lastName: 'Lovelace',
        role: 'GESTOR',
      });
      fixture.detectChanges();

      expect(polling.stop).toHaveBeenCalled();
    });

    it('makes the panel available only to the roles that have the chat', () => {
      const state = TestBed.inject(ChatPanelStateService);
      expect(state.available()).toBe(true);

      fixture.componentRef.setInput('user', {
        firstName: 'Ada',
        lastName: 'Lovelace',
        role: 'GESTOR',
      });
      fixture.detectChanges();

      expect(state.available()).toBe(false);
    });

    it('draws the trigger with the kit chat icon and no hand-made svg', () => {
      const trigger = chatTrigger()!;

      expect(trigger.querySelector('generic-icon')).not.toBeNull();
      expect(trigger.querySelector('svg use[href="#nav-chat"]')).toBeNull();
    });

    it('frames the chat trigger like the bell: the kit ghost icon button', () => {
      const frame = chatTrigger()?.querySelector('.tpi-btn.tpi-btn-ghost.tpi-btn-icon');

      expect(frame).not.toBeNull();
      expect(frame?.querySelector('generic-icon')).not.toBeNull();
    });

    it('keeps the unread badge inside the frame of the trigger', () => {
      unreadTotal.set(4);
      fixture.detectChanges();

      expect(chatTrigger()?.querySelector('.tpi-btn-icon generic-badge')).not.toBeNull();
    });

    it('shows no badge when nothing is unread', () => {
      expect(chatBadge()).toBeNull();
    });

    it('shows the unread total as a badge on the chat icon', () => {
      unreadTotal.set(4);
      fixture.detectChanges();

      expect(chatBadge()?.textContent).toContain('4');
    });

    it('caps the badge at 99+', () => {
      unreadTotal.set(150);
      fixture.detectChanges();

      expect(chatBadge()?.textContent).toContain('99+');
    });

    it('announces the unread total in the accessible name of the trigger', () => {
      unreadTotal.set(4);
      fixture.detectChanges();

      expect(chatTrigger()?.getAttribute('aria-label')).toContain('chat.panel.triggerUnread');
    });

    it('names the trigger as the chat, not as the community, when nothing is unread', () => {
      expect(chatTrigger()?.getAttribute('aria-label')).toBe('navbar.items.chat');
    });

    it('closes the panel when the user navigates to the full chat', async () => {
      const state = TestBed.inject(ChatPanelStateService);
      state.open();
      fixture.detectChanges();

      await TestBed.inject(Router).navigateByUrl('/chat/rooms');
      fixture.detectChanges();

      expect(state.isOpen()).toBe(false);
    });

    it('keeps the panel open when navigating elsewhere', async () => {
      const state = TestBed.inject(ChatPanelStateService);
      state.open();
      fixture.detectChanges();

      await TestBed.inject(Router).navigateByUrl('/courses');
      fixture.detectChanges();

      expect(state.isOpen()).toBe(true);
    });

    it('labels the trigger as a dialog opener and reflects the open state', () => {
      const trigger = chatTrigger()!;
      expect(trigger.getAttribute('aria-haspopup')).toBe('dialog');
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      expect(trigger.getAttribute('aria-label')).toBeTruthy();

      TestBed.inject(ChatPanelStateService).open();
      fixture.detectChanges();

      expect(trigger.getAttribute('aria-expanded')).toBe('true');
    });

    it('opens a labelled dialog, closes it with Escape and gives the focus back', () => {
      const state = TestBed.inject(ChatPanelStateService);
      const trigger = chatTrigger()!;
      state.open();
      fixture.detectChanges();

      const dialog = document.querySelector('[role="dialog"]');
      expect(dialog?.getAttribute('aria-label')).toBe('chat.panel.title');

      dialog?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(state.isOpen()).toBe(false);
      expect(document.activeElement).toBe(trigger);
    });

    it('does not build the panel page while the panel is closed', () => {
      expect(host().querySelector('app-chat-panel-page')).toBeNull();
    });
  });

  it('keeps the gamification shortcuts out of the staff menu', () => {
    trigger().click();
    fixture.detectChanges();

    expect(menu()?.querySelector('a[href^="/harbor?editor=true"]')).toBeNull();
    expect(menu()?.querySelector('a[href^="/accounting"]')).toBeNull();
  });

  it('offers the character modal button to professors and opens it when clicked', async () => {
    trigger().click();
    fixture.detectChanges();

    const charBtn = menu()?.querySelector<HTMLButtonElement>('.character-btn');
    expect(charBtn).not.toBeNull();
    expect(charBtn?.textContent).toContain('navbar.account.character');
    expect(host().querySelector('app-character-modal')).toBeNull();

    charBtn?.click();
    fixture.detectChanges();
    // The modal is deferred: its code loads on the first opening.
    // Cold compilation of the deferred 3D editor can exceed waitFor's default one-second window.
    await vi.waitFor(
      () => {
        fixture.detectChanges();
        expect(host().querySelector('app-character-modal')).not.toBeNull();
      },
      { timeout: 5_000 },
    );
  });

  it('offers the character and inventory shortcuts to students', () => {
    fixture.componentRef.setInput('user', {
      firstName: 'Matías',
      lastName: 'Peralta',
      role: 'STUDENT',
      legajo: '40510',
    });
    trigger().click();
    fixture.detectChanges();

    expect(menu()?.querySelector('a[href^="/harbor?editor=true"]')).not.toBeNull();
    expect(menu()?.querySelector('.character-btn')).toBeNull();
    expect(menu()?.querySelector('a[href="/accounting/inventory"]')).not.toBeNull();
    expect(menu()?.querySelector('a[href="/accounting"]')).toBeNull();
    expect(menu()?.querySelector('.legajo')).not.toBeNull();
    expect(menu()?.querySelector('a[href="/profile?tab=appearance"]')).not.toBeNull();
  });

  it('hides the student character shortcut outside a desktop, because it opens the harbor', () => {
    isDesktop.set(false);
    fixture.componentRef.setInput('user', {
      firstName: 'Matías',
      lastName: 'Peralta',
      role: 'STUDENT',
      legajo: '40510',
    });
    trigger().click();
    fixture.detectChanges();

    expect(menu()?.querySelector('a[href^="/harbor?editor=true"]')).toBeNull();
    expect(menu()?.querySelector('a[href="/accounting/inventory"]')).not.toBeNull();
  });

  it('carries the current course store URL into the character shortcut', async () => {
    const store = '/o/utn/courses/cohort-1/market/offers?category=outfits#offers';
    await TestBed.inject(Router).navigateByUrl(store);
    fixture.componentRef.setInput('user', {
      firstName: 'Matías',
      lastName: 'Peralta',
      role: 'STUDENT',
    });
    trigger().click();
    fixture.detectChanges();
    const href = menu()?.querySelector('a[href*="harbor"]')?.getAttribute('href');
    const destination = TestBed.inject(Router).parseUrl(href ?? '');

    expect(destination.queryParams['returnUrl']).toBe(store);
    expect(destination.queryParams['editor']).toBe('true');
  });

  it('keeps the character modal for professors outside a desktop', () => {
    isDesktop.set(false);
    trigger().click();
    fixture.detectChanges();

    expect(menu()?.querySelector('.character-btn')).not.toBeNull();
  });

  it('opens and closes the account menu, exposing its state', () => {
    expect(menu()).toBeNull();
    expect(trigger().getAttribute('aria-expanded')).toBe('false');

    trigger().click();
    fixture.detectChanges();
    expect(menu()).not.toBeNull();
    expect(trigger().getAttribute('aria-expanded')).toBe('true');

    trigger().click();
    fixture.detectChanges();
    expect(menu()).toBeNull();
  });

  it('closes the menu with Escape and returns the focus to its button', () => {
    trigger().click();
    fixture.detectChanges();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(menu()).toBeNull();
    expect(document.activeElement).toBe(trigger());
  });

  it('closes the menu when clicking outside of it', () => {
    trigger().click();
    fixture.detectChanges();

    document.body.click();
    fixture.detectChanges();

    expect(menu()).toBeNull();
  });

  it('asks before signing out from the menu and emits signOut only on confirm', () => {
    let signedOut = 0;
    fixture.componentInstance.signOut.subscribe(() => signedOut++);
    trigger().click();
    fixture.detectChanges();

    host().querySelector<HTMLButtonElement>('.signout')!.click();
    fixture.detectChanges();

    const dialog = host().querySelector('generic-confirm-modal [role="alertdialog"]');
    expect(dialog).not.toBeNull();
    expect(menu()).toBeNull();
    expect(signedOut).toBe(0);

    const buttons = Array.from(dialog!.querySelectorAll<HTMLButtonElement>('button'));
    buttons[buttons.length - 1].click();
    fixture.detectChanges();

    expect(signedOut).toBe(1);
    expect(host().querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
  });

  it('keeps the session when the sign-out confirmation is cancelled', () => {
    let signedOut = 0;
    fixture.componentInstance.signOut.subscribe(() => signedOut++);
    trigger().click();
    fixture.detectChanges();
    host().querySelector<HTMLButtonElement>('.signout')!.click();
    fixture.detectChanges();

    host().querySelector<HTMLButtonElement>('generic-confirm-modal button')!.click();
    fixture.detectChanges();

    expect(signedOut).toBe(0);
    expect(host().querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
  });

  describe('terms notice dots', () => {
    it('shows no dot when nothing is pending', () => {
      trigger().click();
      fixture.detectChanges();

      expect(host().querySelector('app-notice-dot')).toBeNull();
    });

    it('puts a dot on the chip and on "My profile" while a terms notice is pending', () => {
      fixture.componentRef.setInput('termsPending', true);
      fixture.detectChanges();

      expect(trigger().querySelector('app-notice-dot')).not.toBeNull();
      expect(trigger().getAttribute('aria-label')).toContain('navbar.account.termsPending');

      trigger().click();
      fixture.detectChanges();

      expect(menu()?.querySelector('a[href="/profile"] app-notice-dot')).not.toBeNull();
    });

    it('drops both dots once the notice is no longer pending', () => {
      fixture.componentRef.setInput('termsPending', true);
      fixture.detectChanges();
      fixture.componentRef.setInput('termsPending', false);
      trigger().click();
      fixture.detectChanges();

      expect(host().querySelector('app-notice-dot')).toBeNull();
    });
  });
});
