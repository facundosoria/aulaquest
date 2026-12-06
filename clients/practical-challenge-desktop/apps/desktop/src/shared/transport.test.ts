import { describe, expect, it } from 'vitest';
import { IPC_CHANNELS, type TpiApi } from './ipc';
import { buildApi, type TpiTransport } from './transport';

interface FakeTransport extends TpiTransport {
  readonly invocations: { readonly channel: string; readonly args: readonly unknown[] }[];
  readonly subscribed: string[];
  /** Listeners currently registered, per channel. */
  readonly listeners: Map<string, Set<(payload: unknown) => void>>;
  emit(channel: string, payload: unknown): void;
}

const fakeTransport = (): FakeTransport => {
  const invocations: { channel: string; args: unknown[] }[] = [];
  const subscribed: string[] = [];
  const listeners = new Map<string, Set<(payload: unknown) => void>>();
  return {
    invocations,
    subscribed,
    listeners,
    invoke: (channel, ...args) => {
      invocations.push({ channel, args });
      return Promise.resolve(`reply:${channel}`);
    },
    on: (channel, listener) => {
      subscribed.push(channel);
      const set = listeners.get(channel) ?? new Set();
      set.add(listener);
      listeners.set(channel, set);
      return () => {
        set.delete(listener);
      };
    },
    emit: (channel, payload) => {
      listeners.get(channel)?.forEach((listener) => {
        listener(payload);
      });
    },
  };
};

type Call = (api: TpiApi) => Promise<unknown>;

/** Every invoke method of the API, the channel it must use and the payload it must forward. */
const INVOKE_CASES: readonly (readonly [string, string, readonly unknown[], Call])[] = [
  ['checks.run', IPC_CHANNELS.runChecks, [], (a) => a.checks.run()],
  ['setup.state', IPC_CHANNELS.setupState, [], (a) => a.setup.state()],
  ['setup.retry', IPC_CHANNELS.setupRetry, [], (a) => a.setup.retry()],
  ['setup.cancel', IPC_CHANNELS.setupCancel, [], (a) => a.setup.cancel()],
  ['ide.stop', IPC_CHANNELS.ideStop, [], (a) => a.ide.stop()],
  ['ide.resume', IPC_CHANNELS.ideResume, [], (a) => a.ide.resume()],
  ['ide.close', IPC_CHANNELS.ideClose, [], (a) => a.ide.close()],
  ['ide.open', IPC_CHANNELS.ideOpen, [], (a) => a.ide.open()],
  ['ide.status', IPC_CHANNELS.ideStatus, [], (a) => a.ide.status()],
  ['session.state', IPC_CHANNELS.sessionState, [], (a) => a.session.state()],
  ['session.logout', IPC_CHANNELS.sessionLogout, [], (a) => a.session.logout()],
  ['session.submit', IPC_CHANNELS.sessionSubmit, [], (a) => a.session.submit()],
  [
    'session.deadlineSubmitState',
    IPC_CHANNELS.deadlineSubmitState,
    [],
    (a) => a.session.deadlineSubmitState(),
  ],
  ['session.openWeb', IPC_CHANNELS.sessionOpenWeb, [], (a) => a.session.openWeb()],
  ['session.copyWebUrl', IPC_CHANNELS.sessionCopyWebUrl, [], (a) => a.session.copyWebUrl()],
  ['app.info', IPC_CHANNELS.appInfo, [], (a) => a.app.info()],
  ['app.setLocale', IPC_CHANNELS.appSetLocale, ['pt'], (a) => a.app.setLocale('pt')],
  ['pairing.consent', IPC_CHANNELS.pairingConsent, [], (a) => a.pairing.consent()],
  ['pairing.accept', IPC_CHANNELS.pairingAccept, [], (a) => a.pairing.accept()],
  ['pairing.decline', IPC_CHANNELS.pairingDecline, [], (a) => a.pairing.decline()],
  [
    'pairing.submitCode',
    IPC_CHANNELS.pairingSubmitCode,
    ['7K-XP'],
    (a) => a.pairing.submitCode('7K-XP'),
  ],
  ['authoring.state', IPC_CHANNELS.authoringState, [], (a) => a.authoring.state()],
  ['authoring.startDev', IPC_CHANNELS.authoringDevStart, [], (a) => a.authoring.startDev()],
  ['authoring.end', IPC_CHANNELS.authoringEnd, [], (a) => a.authoring.end()],
  [
    'authoring.publish',
    IPC_CHANNELS.authoringPublish,
    [{ title: 't' }],
    (a) => a.authoring.publish({ title: 't' }),
  ],
  [
    'authoring.pickStarter',
    IPC_CHANNELS.authoringPickStarter,
    [],
    (a) => a.authoring.pickStarter(),
  ],
  ['authoring.pickZip', IPC_CHANNELS.authoringPickZip, [], (a) => a.authoring.pickZip()],
  ['runner.runs', IPC_CHANNELS.runnerRuns, [], (a) => a.runner.runs()],
  ['runner.blocked', IPC_CHANNELS.runnerBlocked, [], (a) => a.runner.blocked()],
  [
    'runner.startComposition',
    IPC_CHANNELS.runnerStartComposition,
    [{ commands: { api: ['mvn', 'spring-boot:run'] } }],
    (a) => a.runner.startComposition({ commands: { api: ['mvn', 'spring-boot:run'] } }),
  ],
  [
    'runner.stopComposition',
    IPC_CHANNELS.runnerStopComposition,
    [],
    (a) => a.runner.stopComposition(),
  ],
  ['sql.target', IPC_CHANNELS.sqlTarget, [], (a) => a.sql.target()],
  ['sql.view', IPC_CHANNELS.sqlView, [], (a) => a.sql.view()],
  ['sql.run', IPC_CHANNELS.sqlRun, ['SELECT 1'], (a) => a.sql.run('SELECT 1')],
  ['sql.verify', IPC_CHANNELS.sqlVerify, ['SELECT 1'], (a) => a.sql.verify('SELECT 1')],
  ['sql.cancel', IPC_CHANNELS.sqlCancel, [], (a) => a.sql.cancel()],
  ['sql.open', IPC_CHANNELS.sqlOpen, [], (a) => a.sql.open()],
  ['sql.edit', IPC_CHANNELS.sqlEdit, ['SELECT 2'], (a) => a.sql.edit('SELECT 2')],
  ['sql.save', IPC_CHANNELS.sqlSave, [], (a) => a.sql.save()],
  ['sql.submit', IPC_CHANNELS.sqlSubmit, [], (a) => a.sql.submit()],
  [
    'sql.resolveConflict',
    IPC_CHANNELS.sqlResolveConflict,
    ['keep-mine'],
    (a) => a.sql.resolveConflict('keep-mine'),
  ],
  ['sql.hasUnsavedChanges', IPC_CHANNELS.sqlUnsaved, [], (a) => a.sql.hasUnsavedChanges()],
  ['sql.environmentStatus', IPC_CHANNELS.sqlEnvStatus, [], (a) => a.sql.environmentStatus()],
  ['sql.environmentPrepare', IPC_CHANNELS.sqlEnvPrepare, [], (a) => a.sql.environmentPrepare()],
  ['sql.environmentCancel', IPC_CHANNELS.sqlEnvCancel, [], (a) => a.sql.environmentCancel()],
  ['telemetry.status', IPC_CHANNELS.telemetryStatus, [], (a) => a.telemetry.status()],
  ['diagnostics.copy', IPC_CHANNELS.diagnosticsCopy, [], (a) => a.diagnostics.copy()],
  ['diagnostics.save', IPC_CHANNELS.diagnosticsSave, [], (a) => a.diagnostics.save()],
  [
    'dataRemoval.inventory',
    IPC_CHANNELS.dataRemovalInventory,
    [],
    (a) => a.dataRemoval.inventory(),
  ],
  [
    'dataRemoval.run',
    IPC_CHANNELS.dataRemovalRun,
    [{ workspaceVolumes: [] }],
    (a) => a.dataRemoval.run({ workspaceVolumes: [] }),
  ],
  ['dataRemoval.finish', IPC_CHANNELS.dataRemovalFinish, [], (a) => a.dataRemoval.finish()],
  ['tutorial.state', IPC_CHANNELS.tutorialState, [], (a) => a.tutorial.state()],
  ['tutorial.open', IPC_CHANNELS.tutorialOpen, [], (a) => a.tutorial.open()],
  [
    'tutorial.setIncludeNodeAndCsharp',
    IPC_CHANNELS.tutorialSetIncludeExtra,
    [true],
    (a) => a.tutorial.setIncludeNodeAndCsharp(true),
  ],
  ['tutorial.accept', IPC_CHANNELS.tutorialAccept, [], (a) => a.tutorial.accept()],
  ['tutorial.cancel', IPC_CHANNELS.tutorialCancel, [], (a) => a.tutorial.cancel()],
  [
    'tutorial.finishEditor',
    IPC_CHANNELS.tutorialFinishEditor,
    [],
    (a) => a.tutorial.finishEditor(),
  ],
  ['tutorial.leave', IPC_CHANNELS.tutorialLeave, [], (a) => a.tutorial.leave()],
  [
    'tutorial.retryCleanup',
    IPC_CHANNELS.tutorialRetryCleanup,
    [],
    (a) => a.tutorial.retryCleanup(),
  ],
  ['tutorial.quit', IPC_CHANNELS.tutorialQuit, [], (a) => a.tutorial.quit()],
  ['workbench.listFiles', IPC_CHANNELS.workbenchListFiles, [], (a) => a.workbench.listFiles()],
  [
    'workbench.readFile',
    IPC_CHANNELS.workbenchReadFile,
    ['src/Main.java'],
    (a) => a.workbench.readFile('src/Main.java'),
  ],
  [
    'workbench.writeFile',
    IPC_CHANNELS.workbenchWriteFile,
    ['src/Main.java', 'content'],
    (a) => a.workbench.writeFile('src/Main.java', 'content'),
  ],
  [
    'workbench.renameFile',
    IPC_CHANNELS.workbenchRenameFile,
    ['a', 'b'],
    (a) => a.workbench.renameFile('a', 'b'),
  ],
  [
    'workbench.deleteFile',
    IPC_CHANNELS.workbenchDeleteFile,
    ['a'],
    (a) => a.workbench.deleteFile('a'),
  ],
  ['workbench.run', IPC_CHANNELS.workbenchRun, [], (a) => a.workbench.run()],
  [
    'workbench.lsp',
    IPC_CHANNELS.workbenchLsp,
    [{ method: 'initialize' }],
    (a) => a.workbench.lsp({ method: 'initialize' }),
  ],
  [
    'workbench.capture',
    IPC_CHANNELS.workbenchCapture,
    [{ t: 'copy' }],
    (a) => a.workbench.capture({ t: 'copy' }),
  ],
  ['workbench.state', IPC_CHANNELS.workbenchState, [], (a) => a.workbench.state()],
  [
    'workbench.tutor',
    IPC_CHANNELS.workbenchTutor,
    [{ action: 'state' }],
    (a) => a.workbench.tutor({ action: 'state' }),
  ],
  [
    'workbench.terminal.exec',
    IPC_CHANNELS.workbenchTerminalExec,
    [{ line: 'ls' }],
    (a) => a.workbench.terminal.exec('ls'),
  ],
  [
    'workbench.terminal.cancel',
    IPC_CHANNELS.workbenchTerminalCancel,
    [{ execId: 'exec-1' }],
    (a) => a.workbench.terminal.cancel('exec-1'),
  ],
  ['workbench.push', IPC_CHANNELS.workbenchPush, [], (a) => a.workbench.push()],
  ['preview.status', IPC_CHANNELS.previewStatus, [], (a) => a.preview.status()],
  ['preview.open', IPC_CHANNELS.previewOpen, ['preview:api'], (a) => a.preview.open('preview:api')],
  ['review.state', IPC_CHANNELS.reviewState, [], (a) => a.review.state()],
  ['review.stop', IPC_CHANNELS.reviewStop, [], (a) => a.review.stop()],
  ['review.openPreview', IPC_CHANNELS.reviewOpenPreview, [], (a) => a.review.openPreview()],
  ['review.openCode', IPC_CHANNELS.reviewOpenCode, [], (a) => a.review.openCode()],
  ['review.close', IPC_CHANNELS.reviewClose, [], (a) => a.review.close()],
  ['review.logs', IPC_CHANNELS.reviewLogs, [], (a) => a.review.logs()],
  ['review.session', IPC_CHANNELS.reviewSession, [], (a) => a.review.session()],
  ['review.extendSession', IPC_CHANNELS.reviewSessionExtend, [], (a) => a.review.extendSession()],
];

// Each listener takes a different payload type, so the shared test listener cannot be typed tighter.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Subscribe = (api: TpiApi, listener: (payload: any) => void) => () => void;

/** Every push-event subscription of the API and the channel it must listen on. */
const EVENT_CASES: readonly (readonly [string, string, Subscribe])[] = [
  ['setup.onState', IPC_CHANNELS.setupStateChanged, (a, l) => a.setup.onState(l)],
  ['ide.onStatus', IPC_CHANNELS.ideStatusChanged, (a, l) => a.ide.onStatus(l)],
  ['session.onState', IPC_CHANNELS.sessionStateChanged, (a, l) => a.session.onState(l)],
  [
    'session.onDeadlineSubmitState',
    IPC_CHANNELS.deadlineSubmitStateChanged,
    (a, l) => a.session.onDeadlineSubmitState(l),
  ],
  ['session.onSubmitted', IPC_CHANNELS.sessionSubmitted, (a, l) => a.session.onSubmitted(l)],
  ['pairing.onNotice', IPC_CHANNELS.pairingNotice, (a, l) => a.pairing.onNotice(l)],
  ['authoring.onState', IPC_CHANNELS.authoringStateChanged, (a, l) => a.authoring.onState(l)],
  [
    'authoring.onPublishProgress',
    IPC_CHANNELS.authoringPublishProgress,
    (a, l) => a.authoring.onPublishProgress(l),
  ],
  ['runner.onRun', IPC_CHANNELS.runnerRunChanged, (a, l) => a.runner.onRun(l)],
  ['runner.onBlocked', IPC_CHANNELS.runnerEgressBlocked, (a, l) => a.runner.onBlocked(l)],
  ['telemetry.onStatus', IPC_CHANNELS.telemetryStatusChanged, (a, l) => a.telemetry.onStatus(l)],
  ['tutorial.onChange', IPC_CHANNELS.tutorialChanged, (a, l) => a.tutorial.onChange(l)],
  ['workbench.onRun', IPC_CHANNELS.workbenchRunChanged, (a, l) => a.workbench.onRun(l)],
  ['workbench.onOutput', IPC_CHANNELS.workbenchOutput, (a, l) => a.workbench.onOutput(l)],
  ['workbench.onState', IPC_CHANNELS.workbenchStateChanged, (a, l) => a.workbench.onState(l)],
  ['workbench.onTutor', IPC_CHANNELS.workbenchTutorChanged, (a, l) => a.workbench.onTutor(l)],
  [
    'workbench.terminal.onOutput',
    IPC_CHANNELS.workbenchOutput,
    (a, l) => a.workbench.terminal.onOutput(l),
  ],
  ['preview.onStatus', IPC_CHANNELS.previewStatusChanged, (a, l) => a.preview.onStatus(l)],
  ['review.onState', IPC_CHANNELS.reviewStateChanged, (a, l) => a.review.onState(l)],
  ['review.onSession', IPC_CHANNELS.reviewSessionChanged, (a, l) => a.review.onSession(l)],
];

/** `group.method` names of every function in the API. */
const methodNames = (api: TpiApi): string[] =>
  Object.entries(api).flatMap(([group, methods]) =>
    Object.entries(methods as Record<string, unknown>).flatMap(([name, value]) => {
      if (typeof value === 'function') {
        return [`${group}.${name}`];
      }
      if (value !== null && typeof value === 'object') {
        return Object.keys(value as Record<string, unknown>).map(
          (subName) => `${group}.${name}.${subName}`,
        );
      }
      return [];
    }),
  );

describe('preview status', () => {
  it('carries the preview list unchanged', async () => {
    const list = {
      previews: [
        { id: 'preview', alias: 'frontend', kind: 'frontend', state: 'ready' },
        { id: 'preview:api', alias: 'api', kind: 'backend', state: 'error', message: 'down' },
      ],
    } as const;
    const transport = fakeTransport();
    transport.invoke = () => Promise.resolve(list);
    const api = buildApi(transport);
    await expect(api.preview.status()).resolves.toBe(list);
    const received: unknown[] = [];
    api.preview.onStatus((status) => received.push(status));
    transport.emit(IPC_CHANNELS.previewStatusChanged, list);
    expect(received).toEqual([list]);
  });
});

describe('buildApi', () => {
  it('exposes exactly the methods the invoke and event tables cover', () => {
    const api = buildApi(fakeTransport());
    const covered = [...INVOKE_CASES.map(([name]) => name), ...EVENT_CASES.map(([name]) => name)];
    expect(methodNames(api).sort()).toEqual(covered.sort());
  });

  it.each(INVOKE_CASES)(
    '%s invokes its channel with its payload',
    async (_n, channel, args, call) => {
      const transport = fakeTransport();
      const result = await call(buildApi(transport));
      expect(transport.invocations).toEqual([{ channel, args }]);
      expect(result).toBe(`reply:${channel}`);
    },
  );

  it.each(EVENT_CASES)(
    '%s subscribes through the transport and unsubscribes',
    (_n, channel, subscribe) => {
      const transport = fakeTransport();
      const received: unknown[] = [];
      const off = subscribe(buildApi(transport), (payload) => received.push(payload));
      expect(transport.subscribed).toEqual([channel]);

      transport.emit(channel, 'one');
      expect(received).toEqual(['one']);

      off();
      transport.emit(channel, 'two');
      expect(received).toEqual(['one']);
      expect(transport.listeners.get(channel)?.size).toBe(0);
    },
  );

  it('forwards the uploaded file as the single argument of the pick methods', async () => {
    const transport = fakeTransport();
    const api = buildApi(transport);
    const upload = { name: 'Main.java', base64: 'eA==' };
    await api.authoring.pickStarter(upload);
    await api.authoring.pickZip({ name: 'p.zip', base64: 'eA==' });
    expect(transport.invocations).toEqual([
      { channel: IPC_CHANNELS.authoringPickStarter, args: [upload] },
      { channel: IPC_CHANNELS.authoringPickZip, args: [{ name: 'p.zip', base64: 'eA==' }] },
    ]);
  });

  it('sends no argument at all when the pick methods get no upload', async () => {
    const transport = fakeTransport();
    const api = buildApi(transport);
    await api.authoring.pickStarter(undefined);
    await api.authoring.pickZip(undefined);
    expect(transport.invocations.map((i) => i.args)).toEqual([[], []]);
  });

  it('uses every IPC channel and no other', async () => {
    const transport = fakeTransport();
    const api = buildApi(transport);
    for (const [, , , call] of INVOKE_CASES) await call(api);
    for (const [, , subscribe] of EVENT_CASES) subscribe(api, () => undefined);
    const used = new Set([...transport.invocations.map((i) => i.channel), ...transport.subscribed]);
    expect([...used].sort()).toEqual(Object.values(IPC_CHANNELS).sort());
  });
});
