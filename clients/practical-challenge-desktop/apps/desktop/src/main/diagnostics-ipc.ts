import { basename } from 'node:path';
import { describeError, type Logger } from '@tpi/core';
import {
  IPC_CHANNELS,
  type DiagnosticsCopyResult,
  type DiagnosticsSaveResult,
} from '../shared/ipc';
import type { DiagnosticsService } from './diagnostics';
import type { IpcBus } from './ipc-bus';

export interface DiagnosticsIpcDeps {
  /** The bus guards both handlers: only the main window's web contents is answered. */
  readonly bus: Pick<IpcBus, 'handle'>;
  readonly service: DiagnosticsService;
  readonly clipboard: { writeText(text: string): void };
  /** The save dialog: the chosen path, or `undefined` if the student cancelled. */
  readonly chooseSavePath: (defaultFileName: string) => Promise<string | undefined>;
  readonly writeFile: (path: string, data: Uint8Array) => Promise<void>;
  readonly now: () => number;
  readonly log: Logger;
  /**
   * Web mode: the page runs in the student's browser, so the server can neither copy to its clipboard
   * nor open a save dialog. The results carry the redacted text and zip instead. Default false.
   */
  readonly webMode?: boolean;
}

/** Largest zip the web path answers inline as base64 in one JSON response (8 MiB). */
export const WEB_ZIP_MAX_BYTES = 8 * 1024 * 1024;

function defaultFileName(nowMs: number): string {
  const stamp = new Date(nowMs).toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
  return `tpi-diagnostics-${stamp}.zip`;
}

/** The "Copy diagnostics" and "Save diagnostics zip" handlers (DSK-025). */
export function registerDiagnosticsIpc(deps: DiagnosticsIpcDeps): void {
  const { bus, log } = deps;
  const webMode = deps.webMode === true;

  bus.handle(IPC_CHANNELS.diagnosticsCopy, (): Promise<DiagnosticsCopyResult> => {
    return deps.service.summary().then(
      (text): DiagnosticsCopyResult => {
        if (webMode) {
          log.info('diagnostics summary sent to the page');
          return { kind: 'copied', text };
        }
        deps.clipboard.writeText(text);
        log.info('diagnostics summary copied');
        return { kind: 'copied' };
      },
      (error: unknown) => {
        log.warn('diagnostics summary failed', describeError(error));
        return { kind: 'failed' } as const;
      },
    );
  });

  // The renderer sends nothing: it cannot choose a path, a section or any content.
  bus.handle(IPC_CHANNELS.diagnosticsSave, (): Promise<DiagnosticsSaveResult> => {
    return (async (): Promise<DiagnosticsSaveResult> => {
      try {
        if (webMode) {
          // The browser saves the file: the name is ours, never the page's.
          const zip = await deps.service.zip();
          if (zip.length > WEB_ZIP_MAX_BYTES) {
            log.warn('diagnostics zip too large for the page', { bytes: zip.length });
            return { kind: 'failed' };
          }
          log.info('diagnostics zip sent to the page', { bytes: zip.length });
          return {
            kind: 'saved',
            fileName: defaultFileName(deps.now()),
            bytes: zip.length,
            base64: Buffer.from(zip).toString('base64'),
          };
        }
        const chosen = await deps.chooseSavePath(defaultFileName(deps.now()));
        if (chosen === undefined) return { kind: 'canceled' };
        const path = chosen.toLowerCase().endsWith('.zip') ? chosen : `${chosen}.zip`;
        const zip = await deps.service.zip();
        await deps.writeFile(path, zip);
        log.info('diagnostics zip saved', { bytes: zip.length });
        return { kind: 'saved', fileName: basename(path), bytes: zip.length };
      } catch (error) {
        log.warn('diagnostics zip failed', describeError(error));
        return { kind: 'failed' };
      }
    })();
  });
}
