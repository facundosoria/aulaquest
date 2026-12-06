import { contextBridge, ipcRenderer } from 'electron';
import {
  REVIEW_CODE_CHANNELS,
  type ReviewCodeApi,
  type ReviewCodeReadResult,
} from '../shared/review-code';
import type {
  ReviewAuthoringComment,
  ReviewAuthoringCommentEdit,
  ReviewAuthoringCommentInput,
  ReviewAuthoringState,
} from '../shared/review-authoring';
import type { ReviewTestsView } from '../shared/ipc';
import type { ReviewSessionStatus } from '../shared/review-authoring';

const api: ReviewCodeApi = {
  list: () => ipcRenderer.invoke(REVIEW_CODE_CHANNELS.list) as Promise<readonly string[]>,
  read: (path: string) =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.read, path) as Promise<ReviewCodeReadResult>,
  authoring: () =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.authoring) as Promise<ReviewAuthoringState>,
  addComment: (input: ReviewAuthoringCommentInput) =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.addComment, input) as Promise<ReviewAuthoringComment>,
  editComment: (commentId: string, input: ReviewAuthoringCommentEdit) =>
    ipcRenderer.invoke(
      REVIEW_CODE_CHANNELS.editComment,
      commentId,
      input,
    ) as Promise<ReviewAuthoringComment>,
  deleteComment: (commentId: string) =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.deleteComment, commentId) as Promise<void>,
  saveDraft: (summary: string | null) =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.saveDraft, summary) as Promise<ReviewAuthoringState>,
  tests: () => ipcRenderer.invoke(REVIEW_CODE_CHANNELS.tests) as Promise<ReviewTestsView>,
  startTests: () => ipcRenderer.invoke(REVIEW_CODE_CHANNELS.startTests) as Promise<ReviewTestsView>,
  onTestsChange: (listener: (view: ReviewTestsView) => void) => {
    const handler = (_event: Electron.IpcRendererEvent, view: ReviewTestsView): void => {
      listener(view);
    };
    ipcRenderer.on(REVIEW_CODE_CHANNELS.testsChanged, handler);
    return () => {
      ipcRenderer.removeListener(REVIEW_CODE_CHANNELS.testsChanged, handler);
    };
  },
  onTab: (listener: (tab: 'code' | 'tests' | 'notes') => void) => {
    const handler = (_event: Electron.IpcRendererEvent, tab: 'code' | 'tests' | 'notes'): void => {
      listener(tab);
    };
    ipcRenderer.on(REVIEW_CODE_CHANNELS.tab, handler);
    return () => {
      ipcRenderer.removeListener(REVIEW_CODE_CHANNELS.tab, handler);
    };
  },
  session: () => ipcRenderer.invoke(REVIEW_CODE_CHANNELS.session) as Promise<ReviewSessionStatus>,
  extendSession: () =>
    ipcRenderer.invoke(REVIEW_CODE_CHANNELS.extendSession) as Promise<ReviewSessionStatus>,
  onSession: (listener: (status: ReviewSessionStatus) => void) => {
    const handler = (_event: Electron.IpcRendererEvent, status: ReviewSessionStatus): void => {
      listener(status);
    };
    ipcRenderer.on(REVIEW_CODE_CHANNELS.sessionChanged, handler);
    return () => {
      ipcRenderer.removeListener(REVIEW_CODE_CHANNELS.sessionChanged, handler);
    };
  },
  onFlush: (listener: () => void) => {
    const handler = (): void => {
      listener();
    };
    ipcRenderer.on(REVIEW_CODE_CHANNELS.flush, handler);
    return () => {
      ipcRenderer.removeListener(REVIEW_CODE_CHANNELS.flush, handler);
    };
  },
  flushDone: () => {
    ipcRenderer.send(REVIEW_CODE_CHANNELS.flushDone);
  },
};

contextBridge.exposeInMainWorld('reviewCode', api);
