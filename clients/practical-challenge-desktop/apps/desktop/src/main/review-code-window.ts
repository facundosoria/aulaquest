import { BrowserWindow, ipcMain, type IpcMainInvokeEvent } from 'electron';
import { join } from 'node:path';
import { setupDefaultSessionPermissions } from './window-hardening';
import {
  REVIEW_CODE_CHANNELS,
  REVIEW_CODE_MAX_TEXT_BYTES,
  type ReviewCodeReadResult,
} from '../shared/review-code';
import {
  REVIEW_AUTHORING_MAX_COMMENT,
  REVIEW_AUTHORING_MAX_SUGGESTION,
  REVIEW_AUTHORING_MAX_SUMMARY,
  type ReviewAuthoringCommentInput,
  type ReviewAuthoringPort,
  type ReviewSessionStatus,
} from '../shared/review-authoring';
import type { ReviewTestsView } from '../shared/ipc';
import type { ReviewWorkspaceFile } from './review-workspace';
import type { Locale } from '../shared/locale';

/** Tests port the code window uses; it is the review's own runner, not a second one. */
export interface ReviewCodeTestsPort {
  view(): ReviewTestsView;
  start(): Promise<ReviewTestsView>;
  onChange(listener: (view: ReviewTestsView) => void): () => void;
}

/** Token lifecycle of the review, as seen by the code window. */
export interface ReviewCodeSessionPort {
  view(): ReviewSessionStatus;
  extend(): Promise<ReviewSessionStatus>;
  onChange(listener: (status: ReviewSessionStatus) => void): () => void;
}

/** Everything the code window needs to review an attempt without seeing the review token. */
export interface ReviewCodeOpenInput {
  readonly files: readonly ReviewWorkspaceFile[];
  readonly authoring: ReviewAuthoringPort;
  readonly tests: ReviewCodeTestsPort;
  /** Token lifecycle and extension, pushed by the review controller. */
  readonly session: ReviewCodeSessionPort;
  readonly attemptId: string;
  readonly submittedSha: string;
  /** Tab the window opens on; an already open window switches to it. */
  readonly initialTab?: 'code' | 'tests' | 'notes';
}

/**
 * The code window of a reviewer session: the same Monaco editor surface as the Desktop IDE, with
 * a file tree, a review draft (line comments, suggestions and a summary) and the correction's
 * tests. The review token never crosses this boundary: authoring goes through the main process.
 */
export interface ReviewCodeWindow {
  /** Opens (or focuses) the code window with these files and authoring session. */
  open(input: ReviewCodeOpenInput): Promise<void>;
  /** Asks the renderer for a final draft save; resolves on ack or after a short timeout. */
  flush(): Promise<void>;
  /** Closes the window and forgets the files and the authoring session. */
  close(): Promise<void>;
}

export interface ReviewCodeWindowDeps {
  readonly locale?: () => Locale;
  readonly warn?: (message: string) => void;
  /**
   * Renderer dev server of a development build. The code window is a second HTML entry, and a dev
   * build does not emit it to `out/renderer`: loading it from `file://` fails with ERR_FILE_NOT_FOUND.
   */
  readonly devServerUrl?: string;
}

let served: ReadonlyMap<string, Uint8Array> = new Map();
let active: BrowserWindow | undefined;
let activeInput: ReviewCodeOpenInput | undefined;
let testsUnsubscribe: (() => void) | undefined;
let sessionUnsubscribe: (() => void) | undefined;
let flushWaiter: (() => void) | undefined;
let handlersInstalled = false;

const textOf = (data: Uint8Array): string | undefined => {
  // A NUL byte is the cheap signal of a binary file: the viewer is for source code.
  if (data.includes(0)) return undefined;
  return new TextDecoder().decode(data);
};

/** The IPC handler answers only the code window that owns `active`. */
const isActive = (event: IpcMainInvokeEvent): boolean =>
  active !== undefined && !active.isDestroyed() && event.sender === active.webContents;

const commentInputOf = (value: unknown): ReviewAuthoringCommentInput => {
  const record =
    value !== null && typeof value === 'object' && !Array.isArray(value)
      ? (value as Record<string, unknown>)
      : null;
  const path = record?.['path'];
  const startLine = record?.['startLine'];
  const endLine = record?.['endLine'];
  const body = record?.['body'];
  const suggestion = record?.['suggestion'];
  if (
    record === null ||
    typeof path !== 'string' ||
    path.trim() === '' ||
    typeof startLine !== 'number' ||
    !Number.isInteger(startLine) ||
    startLine < 1 ||
    typeof endLine !== 'number' ||
    !Number.isInteger(endLine) ||
    endLine < startLine ||
    typeof body !== 'string' ||
    body.trim() === '' ||
    body.length > REVIEW_AUTHORING_MAX_COMMENT ||
    (suggestion !== null && suggestion !== undefined && typeof suggestion !== 'string') ||
    (typeof suggestion === 'string' && suggestion.length > REVIEW_AUTHORING_MAX_SUGGESTION)
  ) {
    throw new Error('Invalid review comment.');
  }
  return {
    path,
    startLine,
    endLine,
    body,
    suggestion: typeof suggestion === 'string' ? suggestion : null,
  };
};

const summaryOf = (value: unknown): string | null => {
  if (value === null || value === undefined) return null;
  if (typeof value !== 'string' || value.length > REVIEW_AUTHORING_MAX_SUMMARY) {
    throw new Error('Invalid review summary.');
  }
  return value;
};

const commentIdOf = (value: unknown): string => {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new Error('Invalid review comment id.');
  }
  return value;
};

function subscribeTests(input: ReviewCodeOpenInput): void {
  testsUnsubscribe?.();
  testsUnsubscribe = input.tests.onChange((view) => {
    if (active === undefined || active.isDestroyed()) return;
    active.webContents.send(REVIEW_CODE_CHANNELS.testsChanged, view);
  });
}

function subscribeSession(input: ReviewCodeOpenInput): void {
  sessionUnsubscribe?.();
  sessionUnsubscribe = input.session.onChange((status) => {
    if (active === undefined || active.isDestroyed()) return;
    active.webContents.send(REVIEW_CODE_CHANNELS.sessionChanged, status);
  });
}

function installHandlers(): void {
  if (handlersInstalled) return;
  handlersInstalled = true;
  ipcMain.handle(REVIEW_CODE_CHANNELS.list, (event) => {
    if (!isActive(event)) return [];
    return [...served.keys()].sort();
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.read, (event, path: unknown): ReviewCodeReadResult => {
    if (!isActive(event) || typeof path !== 'string') return { kind: 'binary' };
    const data = served.get(path);
    if (data === undefined) return { kind: 'binary' };
    if (data.byteLength > REVIEW_CODE_MAX_TEXT_BYTES) {
      return { kind: 'too-large', bytes: data.byteLength };
    }
    const text = textOf(data);
    return text === undefined ? { kind: 'binary' } : { kind: 'text', text };
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.authoring, (event) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.authoring.state().then((state) => ({
      ...state,
      attemptId: activeInput?.attemptId,
      submittedSha: activeInput?.submittedSha,
    }));
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.addComment, (event, value: unknown) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.authoring.addComment(commentInputOf(value));
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.editComment, (event, id: unknown, value: unknown) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.authoring.editComment(commentIdOf(id), commentInputOf(value));
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.deleteComment, (event, id: unknown) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.authoring.deleteComment(commentIdOf(id));
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.saveDraft, (event, summary: unknown) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.authoring.saveDraft(summaryOf(summary));
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.tests, (event) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.tests.view();
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.startTests, (event) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.tests.start();
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.session, (event) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.session.view();
  });
  ipcMain.handle(REVIEW_CODE_CHANNELS.extendSession, (event) => {
    if (!isActive(event) || activeInput === undefined) {
      throw new Error('No active review.');
    }
    return activeInput.session.extend();
  });
  ipcMain.on(REVIEW_CODE_CHANNELS.flushDone, (event) => {
    if (active === undefined || active.isDestroyed() || event.sender !== active.webContents) return;
    flushWaiter?.();
  });
}

function harden(window: BrowserWindow): void {
  setupDefaultSessionPermissions(window.webContents.session);
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', (event) => {
    event.preventDefault();
  });
}

export function createReviewCodeWindow(deps: ReviewCodeWindowDeps): ReviewCodeWindow {
  let window: BrowserWindow | undefined;

  function close(): Promise<void> {
    served = new Map();
    activeInput = undefined;
    testsUnsubscribe?.();
    testsUnsubscribe = undefined;
    sessionUnsubscribe?.();
    sessionUnsubscribe = undefined;
    flushWaiter?.();
    flushWaiter = undefined;
    const current = window;
    window = undefined;
    active = undefined;
    if (current !== undefined && !current.isDestroyed()) current.destroy();
    return Promise.resolve();
  }

  return {
    async flush() {
      const current = window;
      if (current === undefined || current.isDestroyed() || activeInput === undefined) return;
      await new Promise<void>((resolve) => {
        let finished = false;
        const finish = (): void => {
          if (finished) return;
          finished = true;
          clearTimeout(timer);
          if (flushWaiter === finish) flushWaiter = undefined;
          resolve();
        };
        flushWaiter = finish;
        const timer = setTimeout(finish, 1_500);
        try {
          current.webContents.send(REVIEW_CODE_CHANNELS.flush);
        } catch {
          finish();
        }
      });
    },

    async open(input) {
      served = new Map(input.files.map((file) => [file.path, file.data]));
      activeInput = input;
      subscribeTests(input);
      subscribeSession(input);
      if (window !== undefined && !window.isDestroyed()) {
        window.webContents.send(REVIEW_CODE_CHANNELS.tab, input.initialTab ?? 'code');
        window.focus();
        return;
      }
      installHandlers();
      const created = new BrowserWindow({
        width: 1280,
        height: 820,
        minWidth: 980,
        minHeight: 560,
        show: false,
        title: 'Review code',
        webPreferences: {
          preload: join(__dirname, '../preload/review-code.js'),
          partition: 'tpi-review-code',
          contextIsolation: true,
          nodeIntegration: false,
          sandbox: true,
          webSecurity: true,
          devTools: false,
        },
      });
      window = created;
      active = created;
      created.on('closed', () => {
        if (window === created) window = undefined;
        if (active === created) active = undefined;
        activeInput = undefined;
        testsUnsubscribe?.();
        testsUnsubscribe = undefined;
      });
      created.once('ready-to-show', () => {
        created.show();
      });
      created.webContents.on('did-fail-load', (_event, _code, description) => {
        deps.warn?.(`The code window could not load: ${description}`);
        if (!created.isDestroyed()) created.destroy();
      });
      harden(created);
      try {
        const locale = deps.locale?.() ?? 'es';
        const devServerUrl = deps.devServerUrl?.replace(/\/+$/, '');
        if (devServerUrl !== undefined && devServerUrl !== '') {
          const page = new URL('review-code.html', `${devServerUrl}/`);
          page.searchParams.set('locale', locale);
          page.searchParams.set('tab', input.initialTab ?? 'code');
          await created.loadURL(page.href);
        } else {
          await created.loadFile(join(__dirname, '../renderer/review-code.html'), {
            query: { locale, tab: input.initialTab ?? 'code' },
          });
        }
      } catch (error) {
        deps.warn?.(
          `The code window could not be opened: ${error instanceof Error ? error.message : 'unknown error'}`,
        );
        if (!created.isDestroyed()) created.destroy();
        throw error;
      }
    },
    close,
  };
}
