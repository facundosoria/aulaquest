import type { CaptureTransport } from '../editor/clipboard-capture';
import { getSharedInMemoryClipboard } from './clipboard/in-memory-clipboard';
import { t } from '../../i18n';

export interface ActiveClipboardContext {
  file: string;
  range: {
    startLine: number;
    startColumn: number;
    endLine: number;
    endColumn: number;
  };
}

export interface ClipboardGuardOptions {
  container: HTMLElement;
  transport?: CaptureTransport;
  doc?: Document;
  /** Custom warning display callback, e.g. for status bar notice */
  onWarning?: (message: string) => void;
  /** Minimum interval between warning notifications in ms. Default 3000ms. */
  warningThrottleMs?: number;
  /** Callback to retrieve the real active editor relative file path and cursor range */
  getActiveContext?: () => ActiveClipboardContext | undefined;
}

/**
 * Module-level boolean flag to safely track internal workbench drag gestures.
 * Avoids forgeable MIME tokens on external dataTransfer.
 */
let isInternalDrag = false;

export function getIsInternalDrag(): boolean {
  return isInternalDrag;
}

export function setIsInternalDrag(val: boolean): void {
  isInternalDrag = val;
}

/**
 * Bounds text without cutting code points (supports surrogate pairs and emojis).
 */
function boundText(text: string, maxCodePoints = 64 * 1024): { text: string; truncated: boolean } {
  let count = 0;
  let bounded = '';
  for (const cp of text) {
    if (count >= maxCodePoints) return { text: bounded, truncated: true };
    bounded += cp;
    count++;
  }
  return { text: bounded, truncated: false };
}

function computeBytes(text: string): number {
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(text).byteLength;
  }
  return Buffer.byteLength(text, 'utf8');
}

/**
 * Installs DOM event listeners to isolate the workbench clipboard
 * from the host/system clipboard.
 */
export function installWorkbenchClipboardGuard(options: ClipboardGuardOptions): () => void {
  const doc = options.doc ?? (options.container as { ownerDocument?: Document }).ownerDocument;
  const inMemoryClipboard = getSharedInMemoryClipboard();
  let lastWarningTime = 0;
  const throttleMs = options.warningThrottleMs ?? 3000;

  let noticeEl: HTMLElement | null = null;
  let noticeTimeout: ReturnType<typeof setTimeout> | null = null;

  const showWarning = (message: string): void => {
    const now = Date.now();
    if (now - lastWarningTime < throttleMs) {
      return;
    }
    lastWarningTime = now;

    if (options.onWarning) {
      options.onWarning(message);
      return;
    }

    // Default: Display a brief, non-modal notice in the statusbar or container
    const statusbar = options.container.querySelector<HTMLElement>('.tpi-workbench-statusbar');
    const targetParent = statusbar ?? options.container;

    if (!noticeEl) {
      if (!doc) return;
      noticeEl = doc.createElement('span');
      noticeEl.className = 'tpi-workbench-status-item tpi-workbench-clipboard-warning';
      noticeEl.dataset['workbenchStatus'] = 'clipboard-warning';
    }

    noticeEl.textContent = message;
    if (!noticeEl.parentElement) {
      targetParent.appendChild(noticeEl);
    }

    if (noticeTimeout) {
      clearTimeout(noticeTimeout);
    }
    noticeTimeout = setTimeout(() => {
      if (noticeEl && noticeEl.parentElement) {
        noticeEl.parentElement.removeChild(noticeEl);
      }
      noticeTimeout = null;
    }, 4000);
  };

  const getWarningMessage = (): string => {
    return t('workbench.clipboard.externalPasteBlocked');
  };

  /**
   * Resolves the active relative file name and cursor selection range.
   * Prioritizes options.getActiveContext() when available, falling back
   * to DOM tab inspection and 1-based range.
   */
  const resolveActiveContext = (): ActiveClipboardContext => {
    if (typeof options.getActiveContext === 'function') {
      try {
        const ctx = options.getActiveContext();
        if (
          ctx &&
          typeof ctx.file === 'string' &&
          ctx.file.length > 0 &&
          ctx.file.length <= 1024 &&
          !ctx.file.startsWith('/') &&
          Number.isInteger(ctx.range.startLine) &&
          ctx.range.startLine >= 1 &&
          Number.isInteger(ctx.range.startColumn) &&
          ctx.range.startColumn >= 1 &&
          Number.isInteger(ctx.range.endLine) &&
          ctx.range.endLine >= 1 &&
          Number.isInteger(ctx.range.endColumn) &&
          ctx.range.endColumn >= 1
        ) {
          return ctx;
        }
      } catch {
        // Fallback to DOM tab inspection below
      }
    }

    let relPath = 'workspace';
    const activeTab =
      options.container.querySelector<HTMLElement>('.tab.active') ??
      options.container.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]');
    if (activeTab) {
      const label = activeTab.querySelector<HTMLElement>('.label-name') ?? activeTab;
      if (label.textContent && label.textContent.trim().length > 0) {
        const cleaned = label.textContent.trim().replace(/^\/+/, '');
        if (cleaned.length > 0 && cleaned.length <= 1024) {
          relPath = cleaned;
        }
      }
    }

    // Default 1-based range compliant with telemetry contract
    const range = {
      startLine: 1,
      startColumn: 1,
      endLine: 1,
      endColumn: 1,
    };

    return { file: relPath, range };
  };

  /**
   * Emits an editor-paste frame with applied status using the contract telemetry structure.
   */
  const emitPasteEvidence = (clipboardText: string, applied: boolean): void => {
    if (!options.transport || typeof options.transport.capture !== 'function') {
      return;
    }

    const { file, range } = resolveActiveContext();
    const bounded = boundText(clipboardText);
    const frame = {
      t: 'editor-paste',
      file,
      range,
      text: bounded.text,
      applied,
      originalBytes: computeBytes(clipboardText),
    };

    void options.transport.capture(frame).catch(() => {});
  };

  // 1. Copy & Cut: Bubble phase on window (or doc) - runs AFTER Monaco has populated clipboardData
  const handleCopyOrCutBubble = (event: ClipboardEvent): void => {
    let text = event.clipboardData?.getData('text/plain') ?? '';

    // If clipboardData text/plain is empty (e.g. copying from file explorer, output panel, tutor chat, diagnostics),
    // extract selection from window or active non-Monaco input/textarea.
    if (text.length === 0) {
      const win = doc
        ? (doc.defaultView ?? (typeof window !== 'undefined' ? window : undefined))
        : undefined;
      const sel = win && typeof win.getSelection === 'function' ? win.getSelection() : null;
      const selStr = sel ? sel.toString() : '';
      if (selStr.length > 0) {
        text = selStr;
      } else {
        const activeEl = doc?.activeElement as HTMLInputElement | HTMLTextAreaElement | null;
        if (
          activeEl &&
          (activeEl.tagName === 'INPUT' || activeEl.tagName === 'TEXTAREA') &&
          !activeEl.classList.contains('inputarea') &&
          typeof activeEl.selectionStart === 'number' &&
          typeof activeEl.selectionEnd === 'number' &&
          typeof activeEl.value === 'string'
        ) {
          text = activeEl.value.substring(activeEl.selectionStart, activeEl.selectionEnd);
        }
      }
    }

    if (text.length > 0) {
      void inMemoryClipboard.writeText(text);
    }

    // Clear system clipboard data so it never leaks to the OS
    if (event.clipboardData) {
      try {
        if (typeof event.clipboardData.clearData === 'function') {
          event.clipboardData.clearData();
        }
        event.clipboardData.setData('text/plain', '');
      } catch {
        // clipboardData methods might throw in some mock/synthetic environments
      }
    }

    event.preventDefault();
  };

  /**
   * Programmatically inserts text into the active element or document.
   * Prioritizes document.execCommand('insertText') so Monaco's TextAreaInput
   * preserves undo stack, cursor positioning, and typing transactions.
   * Falls back to activeEl.value mutation only for standard non-Monaco inputs.
   */
  const insertInternalText = (text: string): boolean => {
    if (!doc) return false;

    /* eslint-disable @typescript-eslint/no-deprecated -- execCommand('insertText') is the only DOM API to insert text preserving undo history across contenteditable/Monaco textareas */
    if (typeof doc.execCommand === 'function') {
      try {
        const executed = doc.execCommand('insertText', false, text);
        if (executed) {
          return true;
        }
      } catch {
        // execCommand failed, fallback below
      }
    }
    /* eslint-enable @typescript-eslint/no-deprecated */

    const activeEl = doc.activeElement as HTMLInputElement | HTMLTextAreaElement | null;
    if (
      activeEl &&
      (activeEl.tagName === 'INPUT' || activeEl.tagName === 'TEXTAREA') &&
      typeof activeEl.selectionStart === 'number' &&
      typeof activeEl.selectionEnd === 'number' &&
      typeof activeEl.value === 'string'
    ) {
      const start = activeEl.selectionStart;
      const end = activeEl.selectionEnd;
      const val = activeEl.value;
      activeEl.value = val.substring(0, start) + text + val.substring(end);
      activeEl.selectionStart = activeEl.selectionEnd = start + text.length;
      activeEl.dispatchEvent(new Event('input', { bubbles: true }));
      return true;
    }

    return false;
  };

  // 2. Paste: Capture phase - intercept all paste gestures before reaching OS/Monaco native
  const handlePasteCapture = (event: Event): void => {
    const clipEvent = event as ClipboardEvent;
    clipEvent.preventDefault();
    clipEvent.stopPropagation();

    const externalText = clipEvent.clipboardData?.getData('text/plain') ?? '';

    // If clipboardData contains text/plain, it came from an external source because
    // internal copy/cut always clears the OS clipboard.
    if (externalText.length > 0) {
      emitPasteEvidence(externalText, false);
      showWarning(getWarningMessage());
      return;
    }

    // externalText is empty: check in-memory clipboard for internal text
    void inMemoryClipboard.readText().then((internalText) => {
      if (internalText.length > 0) {
        insertInternalText(internalText);
        emitPasteEvidence(internalText, true);
      }
    });
  };

  // Wire triggerPaste callback in inMemoryClipboard
  inMemoryClipboard.setPasteTriggerHandler(() => {
    return inMemoryClipboard.readText().then((internalText) => {
      if (internalText.length > 0) {
        insertInternalText(internalText);
        emitPasteEvidence(internalText, true);
      }
    });
  });

  // 3. Drop: Reject external drag/drop of files or text
  const handleDropCapture = (event: Event): void => {
    const dragEvent = event as DragEvent;
    if (!isInternalDrag) {
      let droppedText = '';
      if (dragEvent.dataTransfer !== null) {
        droppedText = dragEvent.dataTransfer.getData('text/plain');
        if (dragEvent.dataTransfer.files.length > 0) {
          droppedText = droppedText || dragEvent.dataTransfer.files[0]?.name || '[file]';
        }
      }

      dragEvent.preventDefault();
      dragEvent.stopPropagation();

      if (droppedText.length > 0) {
        emitPasteEvidence(droppedText, false);
        showWarning(getWarningMessage());
      }
    }
    isInternalDrag = false;
  };

  const handleDragOverOrEnterCapture = (event: Event): void => {
    const dragEvent = event as DragEvent;
    if (!isInternalDrag) {
      dragEvent.preventDefault();
      if (dragEvent.dataTransfer !== null) {
        dragEvent.dataTransfer.dropEffect = 'none';
      }
    }
  };

  // 4. Dragstart: Set module boolean flag for internal workbench drags
  const handleDragStartCapture = (event: Event): void => {
    const target = event.target as Node | null;
    if (target && (options.container === target || options.container.contains(target))) {
      isInternalDrag = true;
    } else {
      isInternalDrag = false;
    }
  };

  const handleDragEndCapture = (): void => {
    isInternalDrag = false;
  };

  // Target window or document for bubble copy/cut listeners
  const winTarget: EventTarget | undefined =
    doc?.defaultView ?? (typeof window !== 'undefined' ? window : undefined) ?? doc;

  // Target doc/container for capture paste & drag/drop listeners
  const containerTarget: EventTarget | undefined =
    typeof options.container.addEventListener === 'function' ? options.container : undefined;
  const docTarget: EventTarget | undefined =
    doc != null && typeof doc.addEventListener === 'function' ? doc : undefined;
  const captureTarget: EventTarget | undefined = docTarget ?? containerTarget;

  if (winTarget && typeof winTarget.addEventListener === 'function') {
    winTarget.addEventListener('copy', handleCopyOrCutBubble as EventListener, false);
    winTarget.addEventListener('cut', handleCopyOrCutBubble as EventListener, false);
  }

  if (captureTarget) {
    captureTarget.addEventListener('paste', handlePasteCapture, true);
    captureTarget.addEventListener('drop', handleDropCapture, true);
    captureTarget.addEventListener('dragover', handleDragOverOrEnterCapture, true);
    captureTarget.addEventListener('dragenter', handleDragOverOrEnterCapture, true);
    captureTarget.addEventListener('dragstart', handleDragStartCapture, true);
    captureTarget.addEventListener('dragend', handleDragEndCapture, true);
  }

  return () => {
    inMemoryClipboard.setPasteTriggerHandler(undefined);
    isInternalDrag = false;

    if (winTarget && typeof winTarget.removeEventListener === 'function') {
      winTarget.removeEventListener('copy', handleCopyOrCutBubble as EventListener, false);
      winTarget.removeEventListener('cut', handleCopyOrCutBubble as EventListener, false);
    }

    if (captureTarget) {
      captureTarget.removeEventListener('paste', handlePasteCapture, true);
      captureTarget.removeEventListener('drop', handleDropCapture, true);
      captureTarget.removeEventListener('dragover', handleDragOverOrEnterCapture, true);
      captureTarget.removeEventListener('dragenter', handleDragOverOrEnterCapture, true);
      captureTarget.removeEventListener('dragstart', handleDragStartCapture, true);
      captureTarget.removeEventListener('dragend', handleDragEndCapture, true);
    }

    if (noticeTimeout) {
      clearTimeout(noticeTimeout);
      noticeTimeout = null;
    }
    if (noticeEl && noticeEl.parentElement) {
      noticeEl.parentElement.removeChild(noticeEl);
      noticeEl = null;
    }
  };
}
