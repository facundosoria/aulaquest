// Preload script: the renderer's only bridge to the main process. The channel mapping lives in
// `buildApi` (shared with the other transport flavours); this file only supplies the Electron
// transport. The raw `ipcRenderer` is never exposed.
import { contextBridge, ipcRenderer } from 'electron';
import { parseAppearance } from '../shared/appearance';
import { buildApi, type TpiTransport } from '../shared/transport';

const transport: TpiTransport = {
  invoke: (channel, ...args) => ipcRenderer.invoke(channel, ...args) as Promise<unknown>,
  on: (channel, listener) => {
    // The IpcRendererEvent is dropped: the renderer only ever sees the payload.
    const handler = (_event: unknown, payload: unknown): void => {
      listener(payload);
    };
    ipcRenderer.on(channel, handler);
    return () => {
      ipcRenderer.removeListener(channel, handler);
    };
  },
};

const appearanceArg = process.argv.find((arg) => arg.startsWith('--tpi-appearance='));
const initialAppearance = appearanceArg
  ? appearanceArg.slice('--tpi-appearance='.length)
  : undefined;
const parsed = parseAppearance(initialAppearance);
contextBridge.exposeInMainWorld(
  'tpi',
  buildApi(transport, parsed === undefined ? undefined : initialAppearance),
);

if (parsed && typeof document !== 'undefined') {
  const apply = (): boolean => {
    const root = document.documentElement as HTMLElement | null;
    if (root === null) return false;
    root.dataset.theme = parsed.theme;
    root.dataset.appearance = parsed.view;
    root.dataset.palette = parsed.palette;
    return true;
  };
  // Sandboxed preload can run before <html>; mutation callbacks run before rendering.
  if (!apply()) {
    const observer = new MutationObserver(() => {
      if (apply()) observer.disconnect();
    });
    observer.observe(document, { childList: true });
  }
}
