import { contextBridge, ipcRenderer } from 'electron';
import type { EditorShellCommand, EditorShellSnapshot } from '../main/integrated-editor-window';
import {
  API_CHANNELS,
  type ApiDiscovery,
  type ApiRequest,
  type ApiResponse,
  type ApiState,
  type ApiStatus,
} from '../shared/api';

export interface EditorShellApi {
  command(action: EditorShellCommand, id?: string): Promise<void>;
  read(): Promise<EditorShellSnapshot>;
  resizeTools(width: number): Promise<void>;
  subscribe(listener: (state: EditorShellSnapshot) => void): () => void;
}

/** Superficie estrecha y separada de la pestaña API; el renderer jamás envía host ni puerto. */
export interface EditorShellApiClient {
  apiStatus(): Promise<ApiStatus>;
  apiEndpoints(): Promise<ApiDiscovery>;
  apiSend(request: ApiRequest): Promise<ApiResponse>;
  apiCancel(): Promise<void>;
  /** Elige uno de los listeners ofrecidos por su id opaco; el renderer jamás envía un puerto. */
  apiChoose(id: string): Promise<void>;
  apiSelect(id: string): Promise<void>;
  onApiState(listener: (state: ApiState) => void): () => void;
}

const api: EditorShellApi = {
  command: (action, id) =>
    (id === undefined
      ? ipcRenderer.invoke('editor-shell:command', action)
      : ipcRenderer.invoke('editor-shell:command', action, id)) as Promise<void>,
  read: () => ipcRenderer.invoke('editor-shell:read') as Promise<EditorShellSnapshot>,
  resizeTools: (width) => ipcRenderer.invoke('editor-shell:resize-tools', width) as Promise<void>,
  subscribe(listener) {
    const receive = (_event: unknown, state: EditorShellSnapshot): void => {
      listener(state);
    };
    ipcRenderer.on('editor-shell:state', receive);
    return () => {
      ipcRenderer.removeListener('editor-shell:state', receive);
    };
  },
};
contextBridge.exposeInMainWorld('editorShell', api);

const apiClient: EditorShellApiClient = {
  apiStatus: () => ipcRenderer.invoke(API_CHANNELS.status) as Promise<ApiStatus>,
  apiEndpoints: () => ipcRenderer.invoke(API_CHANNELS.endpoints) as Promise<ApiDiscovery>,
  apiSend: (request) => ipcRenderer.invoke(API_CHANNELS.send, request) as Promise<ApiResponse>,
  apiCancel: () => ipcRenderer.invoke(API_CHANNELS.cancel) as Promise<void>,
  apiChoose: (id) => ipcRenderer.invoke(API_CHANNELS.choose, id) as Promise<void>,
  apiSelect: (id) => ipcRenderer.invoke(API_CHANNELS.select, id) as Promise<void>,
  onApiState(listener) {
    const receive = (_event: unknown, state: ApiState): void => {
      listener(state);
    };
    ipcRenderer.on(API_CHANNELS.state, receive);
    return () => {
      ipcRenderer.removeListener(API_CHANNELS.state, receive);
    };
  },
};
contextBridge.exposeInMainWorld('editorShellApi', apiClient);
// La vista SQL corre en esta ventana, no en la principal: se le expone solo el puente SQL, no todo `tpi`.
// Cada preload debe quedar autocontenido: con `sandbox: true` un `require("./...")` (por ejemplo el
// chunk compartido que Rollup genera cuando dos preloads importan el mismo módulo) impide cargar el
// preload de la ventana principal y `window.tpi` desaparece. Por eso este archivo NO importa módulos
// compartidos con `preload/index.ts` y repite acá, de forma mínima, los canales `sql:*` con el mismo
// contrato que `buildApi(transport).sql`.
const invoke = (channel: string, ...args: unknown[]): Promise<unknown> =>
  ipcRenderer.invoke(channel, ...args) as Promise<unknown>;

contextBridge.exposeInMainWorld('sql', {
  target: () => invoke('sql:target'),
  view: () => invoke('sql:view'),
  run: (text: string) => invoke('sql:run', text),
  verify: (text: string) => invoke('sql:verify', text),
  cancel: () => invoke('sql:cancel'),
  open: () => invoke('sql:open'),
  edit: (text: string) => invoke('sql:edit', text),
  save: () => invoke('sql:save'),
  submit: () => invoke('sql:submit'),
  resolveConflict: (choice: 'keep-mine' | 'take-remote') => invoke('sql:resolve-conflict', choice),
  hasUnsavedChanges: () => invoke('sql:unsaved'),
  environmentStatus: () => invoke('sql:env-status'),
  environmentPrepare: () => invoke('sql:env-prepare'),
  environmentCancel: () => invoke('sql:env-cancel'),
});
