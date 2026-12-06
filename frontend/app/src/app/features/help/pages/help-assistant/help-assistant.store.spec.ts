import { WritableSignal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { HelpChatService } from '../../data-access/help-chat.service';
import { HELP_FROM_MANUAL } from '../../data-access/help-source.config';
import { HelpAssistantStore } from './help-assistant.store';

const guide = {
  featureNumber: '3.1',
  title: 'Redeem',
  stepCount: 0,
  location: [],
  steps: [],
  suggestions: [],
};

function setup(fromManual = true): {
  store: HelpAssistantStore;
  router: {
    url: string;
    navigateByUrl: ReturnType<typeof vi.fn>;
    navigate: ReturnType<typeof vi.fn>;
  };
  ask: ReturnType<typeof vi.fn>;
  currentUser: WritableSignal<{ id: string; role: string } | null>;
} {
  const currentUser = signal<{ id: string; role: string } | null>({ id: 'u1', role: 'STUDENT' });
  const close = (): { subscribe: () => void } => ({ subscribe: vi.fn() });
  const ask = vi.fn(() => of({ sessionId: 's1', reply: 'ok', guide }));
  const router = { url: '/help', navigateByUrl: vi.fn(), navigate: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      { provide: Router, useValue: router },
      { provide: HELP_FROM_MANUAL, useValue: fromManual },
      provideSpanishI18n(),
      { provide: AuthService, useValue: { currentUser, roles: signal('STUDENT') } },
      { provide: PermissionsService, useValue: { can: (): boolean => true } },
      { provide: HelpChatService, useValue: { ask, close: vi.fn(close) } },
    ],
  });
  const store = TestBed.inject(HelpAssistantStore);
  TestBed.tick();
  return { store, currentUser, router, ask };
}

describe('HelpAssistantStore', () => {
  it('forgets the conversation when another person signs in', () => {
    const { store, currentUser } = setup();
    store.chat.setDraft('hola');
    currentUser.set({ id: 'u2', role: 'STUDENT' });
    TestBed.tick();
    expect(store.chat.draft()).toBe('');
  });

  it('forgets it on logout and clears a forbidden failure', () => {
    const { store, currentUser } = setup();
    store.chat.failure.set('forbidden');
    currentUser.set(null);
    TestBed.tick();
    expect(store.chat.failure()).toBeNull();
    expect(store.visible()).toBe(true);
  });

  it('keeps it while the same person stays', () => {
    const { store, currentUser } = setup();
    store.chat.setDraft('hola');
    currentUser.set({ id: 'u1', role: 'STUDENT' });
    TestBed.tick();
    expect(store.chat.draft()).toBe('hola');
  });

  it('passes the guide of an answer to the chat, with the actions of its card', () => {
    const { store } = setup();
    store.ask('hola');
    const [, answer] = store.messages();
    expect(answer.guide).toBe(guide);
    expect(answer.guideActions).toBeDefined();
    expect(store.messages()[0].guide).toBeUndefined();
    expect(store.messages()[0].guideActions).toBeUndefined();
  });

  it('opens a trusted screen route and refuses one that is not', () => {
    const { store, router } = setup();
    store.ask('hola');
    const actions = store.messages()[1].guideActions;
    actions?.openScreen('//evil.example');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
    actions?.openScreen('/store');
    expect(router.navigateByUrl).toHaveBeenCalledTimes(1);
  });

  it('opens the article in the Help Center only when the manual is on', () => {
    const on = setup(true);
    on.store.ask('hola');
    on.store.messages()[1].guideActions?.viewInHelpCenter?.('3.1');
    expect(on.router.navigate).toHaveBeenCalledWith(['/help'], { queryParams: { article: '3.1' } });
  });

  it('offers no Help Center exit when the manual is off', () => {
    const off = setup(false);
    off.store.ask('hola');
    const actions = off.store.messages()[1].guideActions;
    expect(actions?.viewInHelpCenter).toBeUndefined();
    expect(actions?.openScreen).toBeDefined();
  });
});
