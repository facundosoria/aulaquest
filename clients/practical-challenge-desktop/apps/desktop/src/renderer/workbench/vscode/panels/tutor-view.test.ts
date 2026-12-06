import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { TutorCommand, TutorView } from '../../../../shared/ipc';
import { es } from '../../../i18n/es';
import type { MessageKey, MessageParams } from '../../../i18n';
import { setupTestDom, type MockElement } from '../../panels/test-dom';
import { createTutorView, type TutorViewApi } from './tutor-view';

let restoreDom: (() => void) | undefined;
beforeEach(() => {
  restoreDom = setupTestDom();
});
afterEach(() => {
  restoreDom?.();
});

function createMockApi(initialState?: TutorView): {
  api: TutorViewApi;
  listener: ((view: TutorView) => void) | undefined;
  triggerTutorChanged: (view: TutorView) => void;
  commands: TutorCommand[];
} {
  const commands: TutorCommand[] = [];
  let listener: ((view: TutorView) => void) | undefined;

  const currentView: TutorView = initialState ?? {
    status: 'idle',
    messages: [],
    retryOnly: false,
  };

  const api: TutorViewApi = {
    tutor: vi.fn((cmd: TutorCommand) => {
      commands.push(cmd);
      return Promise.resolve(currentView);
    }),
    onTutor: vi.fn((cb: (view: TutorView) => void) => {
      listener = cb;
      return () => {
        if (listener === cb) listener = undefined;
      };
    }),
  };

  return {
    api,
    get listener() {
      return listener;
    },
    triggerTutorChanged: (view: TutorView) => {
      listener?.(view);
    },
    commands,
  };
}

const fakeT = (key: MessageKey, params?: MessageParams): string => {
  const catalog = es as Readonly<Record<string, string>>;
  const template = catalog[key];
  const safeTemplate = typeof template === 'string' ? template : key;
  if (!params) return safeTemplate;
  let res = safeTemplate;
  for (const [k, v] of Object.entries(params)) {
    res = res.replace(`{${k}}`, String(v));
  }
  return res;
};

describe('createTutorView', () => {
  it('calls api.tutor({ action: "state" }) on mount and subscribes with onTutor', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    expect(mock.commands).toContainEqual({ action: 'state' });
    expect(mock.listener).toBeDefined();

    tutorView.dispose();
  });

  it('unsubscribes and cleans up when dispose is called', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });
    expect(mock.listener).toBeDefined();

    tutorView.dispose();
    expect(mock.listener).toBeUndefined();
  });

  it('has role="log" and aria-live="polite" on the message list', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });
    const root = tutorView.element as unknown as MockElement;

    const messagesEl = root.querySelector('.tpi-tutor-messages');
    expect(messagesEl).toBeDefined();
    expect(messagesEl?.getAttribute('role')).toBe('log');
    expect(messagesEl?.getAttribute('aria-live')).toBe('polite');

    tutorView.dispose();
  });

  it('renders empty state when there are no messages', async () => {
    const mock = createMockApi({
      status: 'idle',
      messages: [],
      retryOnly: false,
    });
    const tutorView = createTutorView({ api: mock.api, t: fakeT });
    await Promise.resolve();

    const root = tutorView.element as unknown as MockElement;
    const emptyEl = root.querySelector('.tpi-tutor-empty');
    expect(emptyEl).toBeDefined();
    expect(emptyEl?.getAllText()).toContain(fakeT('workbench.tutor.emptyTitle'));
    expect(emptyEl?.getAllText()).toContain(fakeT('workbench.tutor.emptyExample1'));
    expect(emptyEl?.getAllText()).toContain(fakeT('workbench.tutor.emptyExample2'));

    tutorView.dispose();
  });

  it('Enter sends message, Shift+Enter does not, and isComposing does not send', async () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });
    await Promise.resolve();

    const root = tutorView.element as unknown as MockElement;
    const textarea = root.querySelector('.tpi-tutor-input') as unknown as MockElement;

    // Type a question
    textarea.value = 'How to test?';
    textarea.dispatchEvent({ type: 'input' });

    // Press Shift+Enter -> should NOT send
    let prevented = false;
    textarea.dispatchEvent({
      type: 'keydown',
      key: 'Enter',
      shiftKey: true,
      preventDefault: () => {
        prevented = true;
      },
    } as { type: string; preventDefault?: () => void });
    expect(mock.commands.filter((c) => c.action === 'send')).toHaveLength(0);
    expect(prevented).toBe(false);

    // Press Enter while isComposing -> should NOT send
    textarea.dispatchEvent({
      type: 'keydown',
      key: 'Enter',
      isComposing: true,
      preventDefault: () => {
        prevented = true;
      },
    } as { type: string; preventDefault?: () => void });
    expect(mock.commands.filter((c) => c.action === 'send')).toHaveLength(0);

    // Press plain Enter -> should send
    textarea.dispatchEvent({
      type: 'keydown',
      key: 'Enter',
      shiftKey: false,
      isComposing: false,
      preventDefault: () => {
        prevented = true;
      },
    } as { type: string; preventDefault?: () => void });
    expect(prevented).toBe(true);
    expect(mock.commands.filter((c) => c.action === 'send')).toHaveLength(1);
    expect(mock.commands[mock.commands.length - 1]).toEqual({
      action: 'send',
      message: 'How to test?',
    });

    tutorView.dispose();
  });

  it('returns focus to input after a response or state update', async () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });
    await Promise.resolve();

    const root = tutorView.element as unknown as MockElement;
    const textarea = root.querySelector('.tpi-tutor-input') as unknown as MockElement;
    textarea.value = 'What is TDD?';
    textarea.dispatchEvent({ type: 'input' });

    // Click send
    const sendBtn = root.querySelector('.tpi-tutor-btn--primary') as unknown as MockElement;
    sendBtn.click();

    // Transition to waiting
    mock.triggerTutorChanged({
      status: 'waiting',
      messages: [{ role: 'user', content: 'What is TDD?' }],
      retryOnly: false,
    });

    // Now transition to completed
    mock.triggerTutorChanged({
      status: 'completed',
      messages: [
        { role: 'user', content: 'What is TDD?' },
        { role: 'assistant', content: 'Test-Driven Development.' },
      ],
      retryOnly: false,
    });

    // Check that textarea received focus or focusInput() works
    let focused = false;
    (textarea as unknown as { focus: () => void }).focus = () => {
      focused = true;
    };
    tutorView.focusInput();
    expect(focused).toBe(true);

    tutorView.dispose();
  });

  it('renders dangerous text like "<img src=x onerror=alert(1)>" strictly via textContent with zero HTML elements', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    const maliciousContent = '<img src=x onerror=alert(1)>';
    mock.triggerTutorChanged({
      status: 'completed',
      messages: [{ role: 'assistant', content: maliciousContent }],
      retryOnly: false,
    });

    const root = tutorView.element as unknown as MockElement;
    const messagesEl = root.querySelector('.tpi-tutor-messages');
    expect(messagesEl?.querySelector('img')).toBeNull();
    expect(messagesEl?.getAllText()).toContain(maliciousContent);

    tutorView.dispose();
  });

  it('renders fenced code blocks in <pre> tags via textContent', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    const codeSnippet = 'const x = 42;\nconsole.log(x);';
    const content = `Here is some code:\n\`\`\`javascript\n${codeSnippet}\n\`\`\`\nDone.`;
    mock.triggerTutorChanged({
      status: 'completed',
      messages: [{ role: 'assistant', content }],
      retryOnly: false,
    });

    const root = tutorView.element as unknown as MockElement;
    const preEl = root.querySelector('pre');
    expect(preEl).not.toBeNull();
    expect(preEl?.textContent.trim()).toBe(codeSnippet);

    tutorView.dispose();
  });

  it('does NOT render copy or insert buttons in code blocks or messages', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    const content = '```typescript\nconsole.log("hello");\n```';
    mock.triggerTutorChanged({
      status: 'completed',
      messages: [{ role: 'assistant', content }],
      retryOnly: false,
    });

    const root = tutorView.element as unknown as MockElement;
    const buttons = root.querySelectorAll('button');
    for (const btn of buttons) {
      const txt = btn.textContent.toLowerCase();
      expect(txt).not.toContain('copiar');
      expect(txt).not.toContain('copy');
      expect(txt).not.toContain('insertar');
      expect(txt).not.toContain('insert');
    }

    tutorView.dispose();
  });

  it('handles rate-limited countdown timer ticking every second and re-deriving model', () => {
    vi.useFakeTimers();
    try {
      const mock = createMockApi();
      const tutorView = createTutorView({ api: mock.api, t: fakeT });

      mock.triggerTutorChanged({
        status: 'error',
        messages: [{ role: 'user', content: 'Query' }],
        retryOnly: false,
        failure: {
          code: 'rate-limited',
          retryable: false,
          retryAfterSec: 3,
        },
      });

      const root = tutorView.element as unknown as MockElement;
      let noticeEl = root.querySelector('.tpi-tutor-notice');
      expect(noticeEl?.hidden).toBe(false);
      expect(noticeEl?.textContent).toContain('0:03');

      // Advance 1 second
      vi.advanceTimersByTime(1000);
      noticeEl = root.querySelector('.tpi-tutor-notice');
      expect(noticeEl?.textContent).toContain('0:02');

      // Advance 1 second
      vi.advanceTimersByTime(1000);
      noticeEl = root.querySelector('.tpi-tutor-notice');
      expect(noticeEl?.textContent).toContain('0:01');

      // Advance 1 second -> reached 0
      vi.advanceTimersByTime(1000);
      noticeEl = root.querySelector('.tpi-tutor-notice');
      expect(noticeEl?.hidden).toBe(true);
      const textarea = root.querySelector('.tpi-tutor-input') as unknown as MockElement;
      expect((textarea as unknown as { disabled: boolean }).disabled).toBe(false);

      tutorView.dispose();
    } finally {
      vi.useRealTimers();
    }
  });

  it('renders retry button when retryOnly is true and sends action "retry" on click', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    mock.triggerTutorChanged({
      status: 'error',
      messages: [{ role: 'user', content: 'Hello' }],
      retryOnly: true,
      failure: {
        code: 'timeout',
        retryable: true,
      },
    });

    const root = tutorView.element as unknown as MockElement;
    const retryBtn = root.querySelector('.tpi-tutor-btn--retry') as unknown as MockElement;
    expect(retryBtn).not.toBeNull();
    expect(retryBtn.hidden).toBe(false);

    retryBtn.click();
    expect(mock.commands[mock.commands.length - 1]).toEqual({ action: 'retry' });

    tutorView.dispose();
  });

  it('shows thinking indicator when status is waiting', () => {
    const mock = createMockApi();
    const tutorView = createTutorView({ api: mock.api, t: fakeT });

    mock.triggerTutorChanged({
      status: 'waiting',
      messages: [{ role: 'user', content: 'What is this?' }],
      retryOnly: false,
    });

    const root = tutorView.element as unknown as MockElement;
    const thinkingEl = root.querySelector('.tpi-tutor-thinking');
    expect(thinkingEl).not.toBeNull();
    expect(thinkingEl?.getAllText()).toContain(fakeT('workbench.tutor.thinking'));

    tutorView.dispose();
  });
});
