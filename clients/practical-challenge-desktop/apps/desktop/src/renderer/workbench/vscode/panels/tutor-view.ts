import './tutor-view.css';
import type { MessageKey, MessageParams } from '../../../i18n';
import type { TutorCommand, TutorView } from '../../../../shared/ipc';
import {
  deriveTutorViewModel,
  type TutorNoticeViewModel,
  type TutorViewModel,
} from './tutor-view-controller';

export interface TutorViewApi {
  tutor(command: TutorCommand): Promise<TutorView>;
  onTutor(listener: (view: TutorView) => void): () => void;
}

export interface CreateTutorViewOptions {
  readonly api: TutorViewApi;
  readonly t: (key: MessageKey, params?: MessageParams) => string;
  readonly container?: HTMLElement | undefined;
  readonly document?: Document | undefined;
}

export interface TutorViewInstance {
  readonly element: HTMLElement;
  readonly dispose: () => void;
  readonly focusInput: () => void;
}

interface ParsedBlock {
  readonly isCode: boolean;
  readonly content: string;
}

/**
 * Splits message text into plain text blocks and fenced code blocks.
 * Fenced code blocks are delimited by triple backticks (```[lang]\n...```).
 */
export function parseFencedBlocks(text: string): readonly ParsedBlock[] {
  const blocks: ParsedBlock[] = [];
  const regex = /```(?:[a-zA-Z0-9_-]+)?\r?\n([\s\S]*?)```/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;

  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      blocks.push({
        isCode: false,
        content: text.slice(lastIndex, match.index),
      });
    }
    blocks.push({
      isCode: true,
      content: match[1] ?? '',
    });
    lastIndex = regex.lastIndex;
  }

  if (lastIndex < text.length) {
    blocks.push({
      isCode: false,
      content: text.slice(lastIndex),
    });
  }

  return blocks;
}

export function createTutorView(options: CreateTutorViewOptions): TutorViewInstance {
  const candidateDoc = options.document ?? (typeof document !== 'undefined' ? document : undefined);
  if (!candidateDoc) {
    throw new Error('createTutorView requires a Document instance.');
  }
  const doc: Document = candidateDoc;

  const { api, t } = options;

  let currentView: TutorView = {
    status: 'idle',
    messages: [],
    retryOnly: false,
  };

  let inputText = '';
  let countdownSeconds: number | undefined;
  let countdownTimer: ReturnType<typeof setInterval> | null = null;
  let unsubscribeApi: (() => void) | null = null;

  // Root container
  const element = options.container ?? doc.createElement('div');
  element.className = 'tpi-tutor-view';

  // 1. Header
  const headerEl = doc.createElement('header');
  headerEl.className = 'tpi-tutor-header';

  const titleEl = doc.createElement('h3');
  titleEl.className = 'tpi-tutor-title';
  titleEl.textContent = t('workbench.tutor.title');

  const subtitleEl = doc.createElement('p');
  subtitleEl.className = 'tpi-tutor-subtitle';
  subtitleEl.textContent = t('workbench.tutor.subtitle');

  headerEl.append(titleEl, subtitleEl);

  // 2. Message list
  const messagesEl = doc.createElement('div');
  messagesEl.className = 'tpi-tutor-messages';
  messagesEl.setAttribute('role', 'log');
  messagesEl.setAttribute('aria-live', 'polite');
  messagesEl.setAttribute('aria-label', t('workbench.tutor.a11y.log'));

  // 3. Notice area
  const noticeEl = doc.createElement('div');
  noticeEl.className = 'tpi-tutor-notice';
  noticeEl.hidden = true;

  // 4. Footer with input, counter, buttons
  const footerEl = doc.createElement('footer');
  footerEl.className = 'tpi-tutor-footer';

  const textareaEl = doc.createElement('textarea');
  textareaEl.className = 'tpi-tutor-input';
  textareaEl.placeholder = t('workbench.tutor.inputPlaceholder');

  const toolbarEl = doc.createElement('div');
  toolbarEl.className = 'tpi-tutor-toolbar';

  const hintEl = doc.createElement('span');
  hintEl.className = 'tpi-tutor-hint';
  hintEl.textContent = t('workbench.tutor.hint');

  const controlsEl = doc.createElement('div');
  controlsEl.className = 'tpi-tutor-controls';

  const counterEl = doc.createElement('span');
  counterEl.className = 'tpi-tutor-counter';

  const retryBtn = doc.createElement('button');
  retryBtn.type = 'button';
  retryBtn.className = 'tpi-tutor-btn tpi-tutor-btn--retry';
  retryBtn.textContent = t('workbench.tutor.retry');
  retryBtn.hidden = true;

  const sendBtn = doc.createElement('button');
  sendBtn.type = 'button';
  sendBtn.className = 'tpi-tutor-btn tpi-tutor-btn--primary';
  sendBtn.textContent = t('workbench.tutor.send');

  controlsEl.append(counterEl, retryBtn, sendBtn);
  toolbarEl.append(hintEl, controlsEl);
  footerEl.append(textareaEl, toolbarEl);

  element.append(headerEl, messagesEl, noticeEl, footerEl);

  function clearCountdown(): void {
    if (countdownTimer !== null) {
      clearInterval(countdownTimer);
      countdownTimer = null;
    }
    countdownSeconds = undefined;
  }

  function renderNotice(notice: TutorNoticeViewModel | undefined): void {
    if (!notice) {
      noticeEl.hidden = true;
      noticeEl.textContent = '';
      noticeEl.className = 'tpi-tutor-notice';
      return;
    }
    noticeEl.hidden = false;
    noticeEl.className = `tpi-tutor-notice tpi-tutor-notice--${notice.kind}`;
    noticeEl.textContent = t(notice.i18nKey, notice.params);
  }

  function renderMessages(vm: TutorViewModel): void {
    messagesEl.replaceChildren();

    if (vm.emptyState) {
      const emptyEl = doc.createElement('div');
      emptyEl.className = 'tpi-tutor-empty';

      const emptyTitle = doc.createElement('h4');
      emptyTitle.className = 'tpi-tutor-empty-title';
      emptyTitle.textContent = t('workbench.tutor.emptyTitle');

      const emptyDesc = doc.createElement('p');
      emptyDesc.className = 'tpi-tutor-empty-desc';
      emptyDesc.textContent = t('workbench.tutor.empty');

      const exampleList = doc.createElement('ul');
      exampleList.className = 'tpi-tutor-empty-examples';

      const ex1 = doc.createElement('li');
      ex1.className = 'tpi-tutor-empty-example';
      ex1.textContent = t('workbench.tutor.emptyExample1');

      const ex2 = doc.createElement('li');
      ex2.className = 'tpi-tutor-empty-example';
      ex2.textContent = t('workbench.tutor.emptyExample2');

      exampleList.append(ex1, ex2);
      emptyEl.append(emptyTitle, emptyDesc, exampleList);
      messagesEl.append(emptyEl);
      return;
    }

    for (const msg of vm.messages) {
      const msgEl = doc.createElement('div');
      msgEl.className = `tpi-tutor-message tpi-tutor-message--${msg.role}`;

      const roleEl = doc.createElement('span');
      roleEl.className = 'tpi-tutor-role';
      roleEl.textContent =
        msg.role === 'user' ? t('workbench.tutor.roleUser') : t('workbench.tutor.roleAssistant');

      msgEl.append(roleEl);

      const blocks = parseFencedBlocks(msg.content);
      for (const block of blocks) {
        if (block.isCode) {
          const preEl = doc.createElement('pre');
          preEl.className = 'tpi-tutor-code';
          preEl.textContent = block.content;
          msgEl.append(preEl);
        } else {
          const contentEl = doc.createElement('div');
          contentEl.className = 'tpi-tutor-content';
          contentEl.textContent = block.content;
          msgEl.append(contentEl);
        }
      }

      messagesEl.append(msgEl);
    }

    if (vm.isThinking) {
      const thinkingEl = doc.createElement('div');
      thinkingEl.className = 'tpi-tutor-thinking';

      const labelEl = doc.createElement('span');
      labelEl.textContent = t('workbench.tutor.thinking');

      const dotsEl = doc.createElement('span');
      dotsEl.className = 'tpi-tutor-thinking-dots';
      dotsEl.textContent = '…';

      thinkingEl.append(labelEl, dotsEl);
      messagesEl.append(thinkingEl);
    }

    if (typeof messagesEl.scrollTop === 'number') {
      messagesEl.scrollTop = messagesEl.scrollHeight;
    }
  }

  function render(): void {
    const vm = deriveTutorViewModel(currentView, inputText, countdownSeconds);

    renderMessages(vm);
    renderNotice(vm.notice);

    textareaEl.disabled = !vm.inputEnabled;
    sendBtn.disabled = !vm.sendEnabled;

    retryBtn.hidden = !vm.retryVisible;
    retryBtn.disabled = !vm.retryVisible;

    counterEl.textContent = t('workbench.tutor.counter', {
      count: inputText.trim().length,
      max: 2000,
    });
    if (vm.isOverLimit) {
      counterEl.classList.add('tpi-tutor-counter--over');
    } else {
      counterEl.classList.remove('tpi-tutor-counter--over');
    }
  }

  function focusInput(): void {
    if (!textareaEl.disabled && typeof textareaEl.focus === 'function') {
      textareaEl.focus();
    }
  }

  function startCountdown(seconds: number): void {
    clearCountdown();
    countdownSeconds = seconds;
    render();

    countdownTimer = setInterval(() => {
      if (countdownSeconds === undefined || countdownSeconds <= 1) {
        countdownSeconds = 0;
        render();
        clearCountdown();
        focusInput();
      } else {
        countdownSeconds -= 1;
        render();
      }
    }, 1000);
  }

  function handleTutorViewUpdate(nextView: TutorView): void {
    const previousStatus = currentView.status;
    currentView = nextView;

    if (nextView.status === 'error' && nextView.failure?.code === 'rate-limited') {
      const retrySec = nextView.failure.retryAfterSec;
      if (typeof retrySec === 'number' && retrySec > 0) {
        startCountdown(retrySec);
      } else {
        clearCountdown();
        render();
      }
    } else {
      clearCountdown();
      render();
    }

    if (
      (previousStatus === 'waiting' && nextView.status === 'completed') ||
      (previousStatus === 'waiting' && nextView.status === 'error' && !nextView.retryOnly)
    ) {
      focusInput();
    }
  }

  function handleSend(): void {
    const vm = deriveTutorViewModel(currentView, inputText, countdownSeconds);
    if (!vm.sendEnabled) return;

    const messageToSend = inputText.trim();
    inputText = '';
    textareaEl.value = '';
    render();

    api.tutor({ action: 'send', message: messageToSend }).then(
      (updatedView) => {
        handleTutorViewUpdate(updatedView);
      },
      () => {
        // Errors caught by tutor controller / onTutor
      },
    );
  }

  function handleRetry(): void {
    api.tutor({ action: 'retry' }).then(
      (updatedView) => {
        handleTutorViewUpdate(updatedView);
      },
      () => {
        // Errors caught by tutor controller / onTutor
      },
    );
  }

  // Event Listeners
  const onInput = (): void => {
    inputText = textareaEl.value;
    render();
  };

  const onKeyDown = (e: KeyboardEvent): void => {
    if (e.key === 'Enter') {
      if (e.isComposing || (e as unknown as { isComposing?: boolean }).isComposing) {
        return;
      }
      if (e.shiftKey) {
        return;
      }
      e.preventDefault();
      handleSend();
    }
  };

  textareaEl.addEventListener('input', onInput);
  textareaEl.addEventListener('keydown', onKeyDown as (ev?: unknown) => void);
  sendBtn.addEventListener('click', handleSend);
  retryBtn.addEventListener('click', handleRetry);

  // Mount API call and subscribe
  unsubscribeApi = api.onTutor((view) => {
    handleTutorViewUpdate(view);
  });

  api.tutor({ action: 'state' }).then(
    (view) => {
      handleTutorViewUpdate(view);
    },
    () => {
      // Ignored
    },
  );

  render();

  return {
    element,
    dispose: () => {
      clearCountdown();
      if (unsubscribeApi) {
        unsubscribeApi();
        unsubscribeApi = null;
      }
      textareaEl.removeEventListener('input', onInput);
      textareaEl.removeEventListener('keydown', onKeyDown as (ev?: unknown) => void);
      sendBtn.removeEventListener('click', handleSend);
      retryBtn.removeEventListener('click', handleRetry);
      element.remove();
    },
    focusInput,
  };
}
