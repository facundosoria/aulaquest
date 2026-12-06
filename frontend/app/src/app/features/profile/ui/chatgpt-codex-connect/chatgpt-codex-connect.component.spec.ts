import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { type Mock, afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AssistantKeyFeedback } from '../../data-access/assistant-key.facade';
import { AssistantKeyItem } from '../../data-access/assistant-key.models';
import {
  ChatGptCodexLoginFacade,
  ChatGptCodexLoginPhase,
} from '../../data-access/chatgpt-codex-login.facade';
import { ChatGptCodexConnectComponent } from './chatgpt-codex-connect.component';

interface FakeFacade {
  readonly phase: WritableSignal<ChatGptCodexLoginPhase>;
  readonly userCode: WritableSignal<string | null>;
  readonly verificationUri: WritableSignal<string | null>;
  readonly expiresAt: WritableSignal<string | null>;
  readonly error: WritableSignal<AssistantKeyFeedback | null>;
  readonly connectedKey: WritableSignal<AssistantKeyItem | null>;
  readonly start: ReturnType<typeof vi.fn>;
  readonly cancel: ReturnType<typeof vi.fn>;
  readonly retry: ReturnType<typeof vi.fn>;
  readonly dismiss: ReturnType<typeof vi.fn>;
}

const VERIFICATION_URI = 'https://auth.openai.com/codex/device';
const USER_CODE = 'LBN5-4AWFX';

function fakeFacade(): FakeFacade {
  return {
    phase: signal<ChatGptCodexLoginPhase>('idle'),
    userCode: signal<string | null>(null),
    verificationUri: signal<string | null>(null),
    expiresAt: signal<string | null>(null),
    error: signal<AssistantKeyFeedback | null>(null),
    connectedKey: signal<AssistantKeyItem | null>(null),
    start: vi.fn(),
    cancel: vi.fn(),
    retry: vi.fn(),
    dismiss: vi.fn(),
  };
}

function storedKey(overrides: Partial<AssistantKeyItem> = {}): AssistantKeyItem {
  return {
    provider: 'chatgpt-codex',
    maskedKey: 'ChatGPT · plus',
    status: 'ACTIVE',
    priority: 1,
    lastFailureReason: null,
    lastFailureAt: null,
    consentVersion: 'byok-v1',
    createdAt: '2026-11-16T10:00:00Z',
    rotatedAt: null,
    lastUsedAt: null,
    ...overrides,
  };
}

describe('ChatGptCodexConnectComponent', () => {
  let fixture: ComponentFixture<ChatGptCodexConnectComponent>;
  let host: HTMLElement;
  let login: FakeFacade;
  let closed: Mock<() => void>;
  let removeRequested: Mock<() => void>;
  let promoteRequested: Mock<() => void>;

  function create(inputs: { storedKey?: AssistantKeyItem } = {}): void {
    login = fakeFacade();
    TestBed.configureTestingModule({
      imports: [ChatGptCodexConnectComponent],
      providers: [provideSpanishI18n(), { provide: ChatGptCodexLoginFacade, useValue: login }],
    });
    fixture = TestBed.createComponent(ChatGptCodexConnectComponent);
    if (inputs.storedKey) fixture.componentRef.setInput('storedKey', inputs.storedKey);
    host = fixture.nativeElement as HTMLElement;
    closed = vi.fn<() => void>();
    removeRequested = vi.fn<() => void>();
    promoteRequested = vi.fn<() => void>();
    fixture.componentInstance.promoteRequested.subscribe(() => promoteRequested());
    fixture.componentInstance.closed.subscribe(() => closed());
    fixture.componentInstance.removeRequested.subscribe(() => removeRequested());
    fixture.detectChanges();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      (candidate.textContent ?? '').includes(label),
    );
    if (!found) throw new Error(`No button "${label}"`);
    return found;
  }

  function consentInput(): HTMLInputElement {
    return host.querySelector<HTMLInputElement>('generic-checkbox input')!;
  }

  function waiting(): void {
    login.verificationUri.set(VERIFICATION_URI);
    login.userCode.set(USER_CODE);
    login.expiresAt.set(new Date(Date.now() + 15 * 60 * 1000).toISOString());
    login.phase.set('waiting');
    fixture.detectChanges();
  }

  afterEach(() => fixture?.destroy());

  it('idle: shows the title, the lead, the consent and a disabled connect button', () => {
    create();

    expect(host.textContent).toContain('Conectar tu cuenta de ChatGPT');
    expect(host.textContent).toContain('Si tenés ChatGPT Plus o Pro');
    expect(host.querySelector('generic-checkbox')).not.toBeNull();
    expect(button('Conectar con ChatGPT').disabled).toBe(true);
  });

  it('is a drawer with a stepper that follows the phase', () => {
    create();
    const stepper = (): { currentIndex(): number; steps(): { label: string }[] } =>
      fixture.debugElement.query(el => el.name === 'generic-stepper').componentInstance as {
        currentIndex(): number;
        steps(): { label: string }[];
      };

    expect(fixture.debugElement.query(el => el.name === 'generic-drawer')).not.toBeNull();
    expect(
      stepper()
        .steps()
        .map(step => step.label),
    ).toEqual(['Aceptar', 'Autorizar', 'Listo']);
    expect(stepper().currentIndex()).toBe(0);

    waiting();
    expect(stepper().currentIndex()).toBe(1);

    login.phase.set('connected');
    fixture.detectChanges();
    expect(stepper().currentIndex()).toBe(2);
  });

  it('accepting the consent enables the button and clicking it starts the login', () => {
    create();

    consentInput().click();
    fixture.detectChanges();

    expect(button('Conectar con ChatGPT').disabled).toBe(false);
    button('Conectar con ChatGPT').click();
    expect(login.start).toHaveBeenCalledTimes(1);
  });

  it('idle without a saved account: Cancelar closes the drawer', () => {
    create();

    button('Cancelar').click();

    expect(closed).toHaveBeenCalledTimes(1);
    expect(login.cancel).not.toHaveBeenCalled();
  });

  it('with a stored key the button says Reconectar ChatGPT, shows the mask and offers Desconectar', () => {
    create({ storedKey: storedKey() });

    expect(button('Reconectar ChatGPT')).toBeTruthy();
    expect(host.textContent).toContain('Tu cuenta de ChatGPT está conectada (ChatGPT · plus).');
    button('Desconectar').click();
    expect(removeRequested).toHaveBeenCalledTimes(1);
  });

  it('a backup account offers Hacer principal', () => {
    create({ storedKey: storedKey({ priority: 2 }) });

    button('Hacer principal').click();

    expect(promoteRequested).toHaveBeenCalledTimes(1);
  });

  it('the primary account does not offer Hacer principal', () => {
    create({ storedKey: storedKey({ priority: 1 }) });

    expect(host.textContent).not.toContain('Hacer principal');
  });

  it('shows the feedback of the last action inside the drawer', () => {
    create();

    fixture.componentRef.setInput('feedback', {
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.generic',
    });
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')).not.toBeNull();
  });

  it('starting shows the spinner', () => {
    create();

    login.phase.set('starting');
    fixture.detectChanges();

    expect(host.querySelector('generic-spinner')).not.toBeNull();
    const spinner = fixture.debugElement.query(el => el.name === 'generic-spinner');
    expect((spinner.componentInstance as { label(): string }).label()).toBe(
      'Pidiendo un código a ChatGPT…',
    );
  });

  it('waiting shows the four steps, the code with its copy button, the countdown and the https link in a new tab', () => {
    create();

    waiting();

    expect(host.querySelectorAll('.steps li')).toHaveLength(4);
    const links = host.querySelectorAll<HTMLAnchorElement>('a[target="_blank"]');
    expect(links).toHaveLength(2);
    links.forEach(link => {
      expect(link.getAttribute('href')).toBe(VERIFICATION_URI);
      expect(link.getAttribute('rel')).toBe('noopener noreferrer');
      expect(link.textContent).toContain('se abre en una pestaña nueva');
    });
    expect(links[0].textContent).toContain(VERIFICATION_URI);
    expect(links[1].textContent).toContain('Abrir la página de ChatGPT');
    expect(host.querySelector('.user-code')?.textContent?.trim()).toBe(USER_CODE);
    const copy = fixture.debugElement.query(el => el.name === 'generic-copy-button');
    expect((copy.componentInstance as { value(): string }).value()).toBe(USER_CODE);
    expect(host.querySelector('generic-countdown-timer')).not.toBeNull();
  });

  it('cancel in waiting cancels the login and closes the drawer', () => {
    create();

    waiting();
    button('Cancelar').click();

    expect(login.cancel).toHaveBeenCalledTimes(1);
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('dismissing the drawer in waiting cancels the login too', () => {
    create();

    waiting();
    fixture.debugElement
      .query(el => el.name === 'generic-drawer')
      .triggerEventHandler('closed', undefined);

    expect(login.cancel).toHaveBeenCalledTimes(1);
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('connected shows the success callout; Cerrar dismisses and closes; Desconectar asks to remove', () => {
    create();

    login.phase.set('connected');
    login.connectedKey.set(storedKey());
    fixture.detectChanges();

    expect(host.textContent).toContain('Tu cuenta de ChatGPT quedó conectada');
    button('Desconectar').click();
    expect(removeRequested).toHaveBeenCalledTimes(1);
    button('Cerrar').click();
    expect(login.dismiss).toHaveBeenCalledTimes(1);
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('expired shows the expired message and Generar otro código calls retry', () => {
    create();

    login.phase.set('expired');
    login.error.set({ tone: 'danger', key: 'profile.assistantKey.codex.errors.expired' });
    fixture.detectChanges();

    expect(host.textContent).toContain('El código venció o ya no es válido');
    button('Generar otro código').click();
    expect(login.retry).toHaveBeenCalledTimes(1);
  });

  it('error shows the feedback key with its params and Reintentar calls retry', () => {
    create();

    login.phase.set('error');
    login.error.set({
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.inProgress.seconds',
      params: { count: 45 },
    });
    fixture.detectChanges();

    expect(host.textContent).toContain('Volvé a intentar en 45 s');
    button('Reintentar').click();
    expect(login.retry).toHaveBeenCalledTimes(1);
  });

  it('moving to waiting focuses the steps heading', () => {
    create();

    waiting();

    expect(document.activeElement).toBe(host.querySelector('.steps-title'));
  });

  it('the code and the page link are not rendered outside waiting', () => {
    create();

    expect(host.querySelector('code')).toBeNull();
    expect(host.querySelector('a[target="_blank"]')).toBeNull();

    login.phase.set('starting');
    fixture.detectChanges();
    expect(host.querySelector('code')).toBeNull();
    expect(host.querySelector('a[target="_blank"]')).toBeNull();

    login.phase.set('connected');
    fixture.detectChanges();
    expect(host.querySelector('code')).toBeNull();
    expect(host.querySelector('a[target="_blank"]')).toBeNull();
  });
});
