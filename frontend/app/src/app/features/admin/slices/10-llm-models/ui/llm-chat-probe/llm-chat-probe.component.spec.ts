import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GenericChatMessage } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ChatTokens } from '../../data-access/chat-stream';
import { FunctionChatState, LlmChatProbeComponent } from './llm-chat-probe.component';

/** The live part of the chat, so a test can move it like the container does. */
interface ChatSignals {
  readonly messages: WritableSignal<GenericChatMessage[]>;
  readonly sending: WritableSignal<boolean>;
  readonly error: WritableSignal<string | null>;
  readonly tokens: WritableSignal<ChatTokens | null>;
}

const signals = (overrides: Partial<ChatSignals> = {}): ChatSignals => ({
  messages: overrides.messages ?? signal([]),
  sending: overrides.sending ?? signal(false),
  error: overrides.error ?? signal(null),
  tokens: overrides.tokens ?? signal(null),
});

const state = (
  overrides: Partial<FunctionChatState> & { chat?: ChatSignals } = {},
): FunctionChatState => {
  const live = overrides.chat ?? signals();
  return {
    ref: 'p1|llama-3.3-70b-versatile',
    modelLabel: 'Groq · llama-3.3-70b-versatile',
    messages: live.messages,
    sending: live.sending,
    error: live.error,
    tokens: live.tokens,
    ...overrides,
  };
};

describe('LlmChatProbeComponent', () => {
  let fixture: ComponentFixture<LlmChatProbeComponent>;
  let probe: LlmChatProbeComponent;
  let live: ChatSignals;

  function render(
    overrides: Partial<FunctionChatState> & { chat?: ChatSignals } = {},
  ): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmChatProbeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LlmChatProbeComponent);
    probe = fixture.componentInstance;
    live = overrides.chat ?? signals();
    fixture.componentRef.setInput('chat', state({ ...overrides, chat: live }));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('doesNotSendAnEmptyOrWhitespaceMessage', () => {
    render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));

    probe.draft.set('   ');
    probe.submit();
    expect(probe.canSend()).toBe(false);
    expect(sent).toEqual([]);

    probe.draft.set('  Hola  ');
    expect(probe.canSend()).toBe(true);
    probe.submit();
    expect(sent).toEqual(['Hola']);
  });

  it('keepsTheMessageUntilTheContainerAcceptsIt', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));

    probe.draft.set('Hola');
    fixture.detectChanges();
    probe.submit();

    // Nothing was streamed yet: a submit the container could ignore must not lose the text.
    expect(sent).toEqual(['Hola']);
    expect(probe.draft()).toBe('Hola');

    live.messages.set([{ id: 'q1', text: 'Hola', from: 'me' }]);
    fixture.detectChanges();

    expect(probe.draft()).toBe('');
    expect(host.textContent).toContain('Hola');
  });

  it('keepsTheTextTypedAgainWithTheQuestionWhileTheAnswerArrives', () => {
    render();
    live.messages.set([{ id: 'q1', text: 'Hola', from: 'me' }]);
    fixture.detectChanges();
    expect(probe.draft()).toBe('');

    // The same words, written again while the reply streams in.
    probe.draft.set('Hola');
    live.messages.set([
      { id: 'q1', text: 'Hola', from: 'me' },
      { id: 'r1', text: 'Hola, ¿en qué te ayudo?', from: 'them' },
    ]);
    fixture.detectChanges();

    expect(probe.draft()).toBe('Hola');
  });

  it('sendsWithEnterAndKeepsTheCaretInTheComposer', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));
    const textarea = host.querySelector('textarea');
    probe.draft.set('Hola');
    fixture.detectChanges();
    textarea?.focus();

    textarea?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }),
    );

    expect(sent).toEqual(['Hola']);
    // Sending must not push the administrator to click the composer again.
    expect(document.activeElement).toBe(textarea);
  });

  it('doesNotSendTheHalfWordAnInputMethodIsComposing', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));
    probe.draft.set('こんにち');
    fixture.detectChanges();

    host.querySelector('textarea')?.dispatchEvent(
      new KeyboardEvent('keydown', {
        key: 'Enter',
        bubbles: true,
        cancelable: true,
        isComposing: true,
      }),
    );

    expect(sent).toEqual([]);
    expect(probe.draft()).toBe('こんにち');
  });

  it('doesNotSendTheEnterThatSafariReportsWhileConfirmingAComposition', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));
    probe.draft.set('こんにち');
    fixture.detectChanges();

    // Safari: `isComposing` is already false but keyCode is still 229.
    const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    Object.defineProperty(enter, 'keyCode', { value: 229 });
    host.querySelector('textarea')?.dispatchEvent(enter);

    expect(sent).toEqual([]);
    expect(probe.draft()).toBe('こんにち');
  });

  it('keepsShiftEnterAsALineBreak', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));
    probe.draft.set('Hola');
    fixture.detectChanges();

    host.querySelector('textarea')?.dispatchEvent(
      new KeyboardEvent('keydown', {
        key: 'Enter',
        shiftKey: true,
        bubbles: true,
        cancelable: true,
      }),
    );

    expect(sent).toEqual([]);
  });

  it('keepsWritingWhileTheAnswerArrives', () => {
    const host = render({ chat: signals({ sending: signal(true) }) });
    fixture.detectChanges();

    // Disabling the field while the reply streams would drop the focus and the caret.
    expect(host.querySelector('textarea')?.disabled).toBe(false);
  });

  it('marksTheLogAsBusyWhileTheAnswerArrives', () => {
    const host = render({ chat: signals({ sending: signal(true) }) });
    fixture.detectChanges();
    const history = host.querySelector('.chat-history');

    expect(history?.getAttribute('aria-busy')).toBe('true');
  });

  it('handlesTheFormSubmitInsteadOfLettingTheBrowserReloadThePage', () => {
    const host = render();
    const sent: string[] = [];
    probe.send.subscribe(message => sent.push(message));
    probe.draft.set('Hola');
    fixture.detectChanges();

    const form = host.querySelector('form');
    const submit = new Event('submit', { bubbles: true, cancelable: true });
    form?.dispatchEvent(submit);

    // Without `FormsModule` the form is not an `NgForm`: the browser navigates and the SPA reloads.
    expect(submit.defaultPrevented).toBe(true);
    expect(sent).toEqual(['Hola']);
  });

  it('showsTheAnswerAndTheTokensWhenTheyArrive', () => {
    const host = render({
      chat: signals({
        messages: signal([{ id: 'reply', text: 'Hola mundo', from: 'them' }]),
        tokens: signal({ inputTokens: 3, outputTokens: 2 }),
      }),
    });

    expect(host.textContent).toContain('Hola mundo');
    expect(host.textContent).toContain('Tokens: 3 de entrada, 2 de salida');
  });
});
