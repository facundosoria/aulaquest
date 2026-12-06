import { contextBridge, ipcRenderer } from 'electron';
import { REVIEW_PREVIEW_CHANNELS, type ReviewPreviewTabs } from '../shared/review-preview';
import type { EditorShellApiClient } from './editor-shell';

/**
 * The only bridge of the preview window: the tabs it shows and the Postman client of the reviewed
 * backend. The reviewed front runs in an iframe without this preload, so no student page can reach
 * the backend through it.
 */
contextBridge.exposeInMainWorld('reviewPreview', {
  tabs: () => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.tabs) as Promise<ReviewPreviewTabs>,
});

const api: EditorShellApiClient = {
  apiStatus: () => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiStatus),
  apiEndpoints: () => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiEndpoints),
  apiSend: (request) => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiSend, request),
  apiCancel: () => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiCancel),
  apiChoose: (id) => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiChoose, id),
  apiSelect: (id) => ipcRenderer.invoke(REVIEW_PREVIEW_CHANNELS.apiSelect, id),
  // The bridge is request/response. The client reads the initial status itself, so there is
  // nothing to push; the shape stays the one the shared view expects.
  onApiState: () => () => undefined,
};

contextBridge.exposeInMainWorld('reviewPreviewApi', api);
