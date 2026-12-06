import { join } from 'node:path';
import { unzipSync } from 'fflate';
import type { LogRecord } from '@tpi/core';
import { createLogger } from '@tpi/core';
import { describe, expect, it, vi } from 'vitest';
import { IPC_CHANNELS } from '../shared/ipc';
import { buildDiagnosticsZip } from './diagnostics';
import { registerDiagnosticsIpc, WEB_ZIP_MAX_BYTES } from './diagnostics-ipc';
import { assertTrustedSender } from './ipc-guard';
import { createElectronIpcBus } from './ipc-bus';

type Listener = (event: { sender: unknown }, ...args: unknown[]) => unknown;

function setup(overrides: { chosenPath?: string | undefined; writeFails?: boolean } = {}) {
  const handlers = new Map<string, Listener>();
  const trustedSender = { id: 'main-window', send: () => undefined };
  // The real Electron bus over a fake `ipcMain`: the sender guard is the bus's, not the module's.
  const bus = createElectronIpcBus({
    ipcMain: {
      handle: (channel, listener) => {
        handlers.set(channel, listener);
      },
    },
    getMainWindow: () => ({ webContents: trustedSender, isDestroyed: () => false }),
    assertTrustedSender,
  });
  const records: LogRecord[] = [];
  const log = createLogger({
    sink: {
      write: (record) => {
        records.push(record);
      },
    },
    now: () => 0,
  });
  const written: { path: string; data: Uint8Array }[] = [];
  const copied: string[] = [];
  const zipRequests: true[] = [];
  registerDiagnosticsIpc({
    bus,
    service: {
      summary: () => Promise.resolve('summary text'),
      zip: () => {
        zipRequests.push(true);
        return Promise.resolve(
          buildDiagnosticsZip({
            generatedAt: '2026-10-06T12:30:00.000Z',
            app: {
              version: '1',
              flavour: 'demo',
              electron: 'e',
              chrome: 'c',
              node: 'n',
              os: 'o',
              arch: 'a',
            },
            sessionIds: [],
            logLines: [],
          }),
        );
      },
    },
    clipboard: {
      writeText: (text) => {
        copied.push(text);
      },
    },
    chooseSavePath: () =>
      Promise.resolve(
        'chosenPath' in overrides
          ? overrides.chosenPath
          : join('home', 'Users', 's', 'Desktop', 'out.zip'),
      ),
    writeFile: (path, data) => {
      if (overrides.writeFails === true) return Promise.reject(new Error('EACCES'));
      written.push({ path, data });
      return Promise.resolve();
    },
    now: () => Date.UTC(2026, 9, 6, 12, 30, 5),
    log,
  });
  const call = (channel: string, sender: unknown, ...args: unknown[]) => {
    const handler = handlers.get(channel);
    if (handler === undefined) throw new Error(`no handler for ${channel}`);
    return handler({ sender }, ...args);
  };
  return { call, trustedSender, written, copied, zipRequests, records, handlers };
}

describe('registerDiagnosticsIpc', () => {
  it('registers exactly the copy and save channels', () => {
    const { handlers } = setup();
    expect([...handlers.keys()].sort()).toEqual(
      [IPC_CHANNELS.diagnosticsCopy, IPC_CHANNELS.diagnosticsSave].sort(),
    );
  });

  it('refuses a sender that is not the main window, for both channels', async () => {
    const { call, written, copied, zipRequests } = setup();
    const stranger = { id: 'editor-window' };
    await expect(call(IPC_CHANNELS.diagnosticsCopy, stranger)).rejects.toThrow(
      'Unauthorized sender',
    );
    await expect(call(IPC_CHANNELS.diagnosticsSave, stranger)).rejects.toThrow(
      'Unauthorized sender',
    );
    await expect(call(IPC_CHANNELS.diagnosticsSave, undefined, undefined)).rejects.toThrow(
      'Unauthorized sender',
    );
    expect(written).toEqual([]);
    expect(copied).toEqual([]);
    expect(zipRequests).toEqual([]);
  });

  it('copies the text summary to the clipboard in the main process', async () => {
    const { call, trustedSender, copied } = setup();
    expect(await call(IPC_CHANNELS.diagnosticsCopy, trustedSender)).toEqual({ kind: 'copied' });
    expect(copied).toEqual(['summary text']);
  });

  it('saves the zip where the student chose, and returns only the file name', async () => {
    const { call, trustedSender, written, zipRequests } = setup();
    const result = (await call(IPC_CHANNELS.diagnosticsSave, trustedSender)) as {
      kind: string;
      fileName: string;
      bytes: number;
    };
    expect(result.kind).toBe('saved');
    expect(result.fileName).toBe('out.zip');
    expect(JSON.stringify(result)).not.toContain('Users');
    expect(result.bytes).toBe(written[0]?.data.length);
    expect(Object.keys(unzipSync(written[0]?.data ?? new Uint8Array())).sort()).toEqual([
      'logs/main.log',
      'summary.txt',
    ]);
    expect(zipRequests).toEqual([true]);
  });

  it('answers canceled when the dialog is closed and writes nothing', async () => {
    const { call, trustedSender, written } = setup({ chosenPath: undefined });
    expect(await call(IPC_CHANNELS.diagnosticsSave, trustedSender)).toEqual({
      kind: 'canceled',
    });
    expect(written).toEqual([]);
  });

  it('adds the .zip extension when the student typed none', async () => {
    const { call, trustedSender, written } = setup({ chosenPath: 'C:\\tmp\\report' });
    await call(IPC_CHANNELS.diagnosticsSave, trustedSender);
    expect(written[0]?.path).toBe('C:\\tmp\\report.zip');
  });

  it('answers failed (without the reason) when the file cannot be written, and logs it', async () => {
    const { call, trustedSender, records } = setup({ writeFails: true });
    expect(await call(IPC_CHANNELS.diagnosticsSave, trustedSender)).toEqual({
      kind: 'failed',
    });
    expect(records.some((record) => record.level === 'warn')).toBe(true);
  });

  it('logs that a bundle was saved, never with the path', async () => {
    const { call, trustedSender, records } = setup();
    await call(IPC_CHANNELS.diagnosticsSave, trustedSender);
    const saved = records.find((record) => record.message.includes('saved'));
    expect(typeof saved?.fields?.['bytes']).toBe('number');
    expect(JSON.stringify(records)).not.toContain('Desktop');
  });

  it('proposes a timestamped default file name', async () => {
    const chooseSavePath = vi.fn(() => Promise.resolve(undefined));
    const handlers = new Map<string, Listener>();
    const sender = { id: 'main-window' };
    registerDiagnosticsIpc({
      bus: {
        handle: (channel, fn) => void handlers.set(channel, () => fn()),
      },
      service: { summary: () => Promise.resolve(''), zip: () => Promise.resolve(new Uint8Array()) },
      clipboard: { writeText: () => undefined },
      chooseSavePath,
      writeFile: () => Promise.resolve(),
      now: () => Date.UTC(2026, 9, 6, 12, 30, 5),
      log: createLogger({ sink: { write: () => undefined }, now: () => 0 }),
    });
    await handlers.get(IPC_CHANNELS.diagnosticsSave)?.({ sender });
    expect(chooseSavePath).toHaveBeenCalledWith('tpi-diagnostics-20261006-123005.zip');
  });
});

describe('registerDiagnosticsIpc in web mode', () => {
  const zipBytes = new Uint8Array([0, 1, 2, 250, 251, 252, 253, 254, 255, 80, 75]);

  function webSetup(
    overrides: { summaryFails?: boolean; zipFails?: boolean; zip?: Uint8Array } = {},
  ) {
    const handlers = new Map<string, Listener>();
    const trustedSender = { id: 'main-window', send: () => undefined };
    const bus = createElectronIpcBus({
      ipcMain: {
        handle: (channel, listener) => {
          handlers.set(channel, listener);
        },
      },
      getMainWindow: () => ({ webContents: trustedSender, isDestroyed: () => false }),
      assertTrustedSender,
    });
    const records: LogRecord[] = [];
    const log = createLogger({
      sink: {
        write: (record) => {
          records.push(record);
        },
      },
      now: () => 0,
    });
    const writeText = vi.fn();
    const chooseSavePath = vi.fn(() => Promise.resolve('/tmp/never.zip'));
    const writeFile = vi.fn(() => Promise.resolve());
    registerDiagnosticsIpc({
      bus,
      service: {
        summary: () =>
          overrides.summaryFails === true
            ? Promise.reject(new Error('boom'))
            : Promise.resolve('summary text'),
        zip: () =>
          overrides.zipFails === true
            ? Promise.reject(new Error('boom'))
            : Promise.resolve(overrides.zip ?? zipBytes),
      },
      clipboard: { writeText },
      chooseSavePath,
      writeFile,
      now: () => Date.UTC(2026, 9, 6, 12, 30, 5),
      log,
      webMode: true,
    });
    const call = (channel: string, sender: unknown) => {
      const handler = handlers.get(channel);
      if (handler === undefined) throw new Error(`no handler for ${channel}`);
      return handler({ sender });
    };
    return { call, trustedSender, writeText, chooseSavePath, writeFile, records };
  }

  it('returns the summary text and leaves the main-process clipboard alone', async () => {
    const { call, trustedSender, writeText } = webSetup();
    expect(await call(IPC_CHANNELS.diagnosticsCopy, trustedSender)).toEqual({
      kind: 'copied',
      text: 'summary text',
    });
    expect(writeText).not.toHaveBeenCalled();
  });

  it('returns the zip as canonical base64 with the server-generated name, no dialog, no write', async () => {
    const { call, trustedSender, chooseSavePath, writeFile } = webSetup();
    const result = (await call(IPC_CHANNELS.diagnosticsSave, trustedSender)) as {
      kind: string;
      fileName: string;
      bytes: number;
      base64: string;
    };
    expect(result.kind).toBe('saved');
    expect(result.fileName).toBe('tpi-diagnostics-20261006-123005.zip');
    expect(result.bytes).toBe(zipBytes.length);
    expect(new Uint8Array(Buffer.from(result.base64, 'base64'))).toEqual(zipBytes);
    expect(result.base64).toBe(Buffer.from(zipBytes).toString('base64'));
    expect(chooseSavePath).not.toHaveBeenCalled();
    expect(writeFile).not.toHaveBeenCalled();
  });

  it('sends a zip of exactly the cap, with its base64', async () => {
    const { call, trustedSender } = webSetup({ zip: new Uint8Array(WEB_ZIP_MAX_BYTES) });
    const result = (await call(IPC_CHANNELS.diagnosticsSave, trustedSender)) as {
      kind: string;
      base64?: string;
    };
    expect(result.kind).toBe('saved');
    expect(typeof result.base64).toBe('string');
  });

  it('answers failed, without base64, when the zip is over the cap, and logs only the size', async () => {
    const { call, trustedSender, records } = webSetup({
      zip: new Uint8Array(WEB_ZIP_MAX_BYTES + 1),
    });
    const result = await call(IPC_CHANNELS.diagnosticsSave, trustedSender);
    expect(result).toEqual({ kind: 'failed' });
    const warning = records.find((record) => record.level === 'warn');
    expect(warning?.fields?.['bytes']).toBe(WEB_ZIP_MAX_BYTES + 1);
  });

  it('answers failed when the summary or the zip cannot be built', async () => {
    const copyFailing = webSetup({ summaryFails: true });
    expect(await copyFailing.call(IPC_CHANNELS.diagnosticsCopy, copyFailing.trustedSender)).toEqual(
      { kind: 'failed' },
    );
    const saveFailing = webSetup({ zipFails: true });
    expect(await saveFailing.call(IPC_CHANNELS.diagnosticsSave, saveFailing.trustedSender)).toEqual(
      { kind: 'failed' },
    );
    expect(saveFailing.records.some((record) => record.level === 'warn')).toBe(true);
  });

  it('still refuses a sender that is not the main window', async () => {
    const { call, writeText, chooseSavePath, writeFile } = webSetup();
    const stranger = { id: 'editor-window' };
    await expect(call(IPC_CHANNELS.diagnosticsCopy, stranger)).rejects.toThrow(
      'Unauthorized sender',
    );
    await expect(call(IPC_CHANNELS.diagnosticsSave, stranger)).rejects.toThrow(
      'Unauthorized sender',
    );
    expect(writeText).not.toHaveBeenCalled();
    expect(chooseSavePath).not.toHaveBeenCalled();
    expect(writeFile).not.toHaveBeenCalled();
  });
});
