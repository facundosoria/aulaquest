import { unzipSync } from 'fflate';
import type { RequirementsReport, SetupRecord, SetupView } from '@tpi/core';
import { describe, expect, it, vi } from 'vitest';
import {
  buildDiagnosticsSummary,
  buildDiagnosticsZip,
  createDiagnosticsService,
  fingerprint,
  type DiagnosticsDeps,
  type DiagnosticsInput,
} from './diagnostics';

const SESSION_ID = '5d5551ee-1c2b-4d6e-9a7f-0123456789ab';
const BEARER = 'Bq7Zx2LmN9pR4tVw8YcD1eFgHjKs3UaX5oIb6';
const BASIC = 'dXNlcjpTdXBlclNlY3JldFBhc3N3b3JkMQ==';
const PAIRING = 'K7MX-92QP';
const ASSESSMENT_TOKEN = 'at_9fK2mQ7xL4vB8nZ1cD5hJ3sP6wRtY0uE';
const DEVICE_KEY_HEX = 'a3f1c9e07b5d2486a3f1c9e07b5d2486a3f1c9e07b5d2486a3f1c9e07b5d2486';
const BASE64_SECRET = 'MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQC7VJTUt9Us8cKj';
const URL_PASSWORD = 'hunter2hunter2Zq9';
const URL_QUERY = 'sig=Zr8Lp3KdQw7Xv2NbMc5Y';
const CONSENT_TEXT = 'I authorize the platform to record my keystrokes during the attempt';
const JWT =
  'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJzdHVkZW50LTQyIn0.dBjftJeZ4CVP7mB92K27uhbUJU1p1r';

const SECRETS = [
  BEARER,
  BASIC,
  PAIRING,
  ASSESSMENT_TOKEN,
  DEVICE_KEY_HEX,
  BASE64_SECRET,
  URL_PASSWORD,
  URL_QUERY,
  CONSENT_TEXT,
  JWT,
  SESSION_ID,
];

/** A log full of planted secrets: some in clean records, some in raw lines an older version wrote. */
function plantedLog(): string[] {
  const record = (message: string, fields?: Record<string, unknown>): string =>
    JSON.stringify({
      ts: '2026-10-06T12:00:00.000Z',
      level: 'info',
      component: 'test',
      message,
      ...(fields === undefined ? {} : { fields }),
    });
  return [
    record(`GET https://student:${URL_PASSWORD}@api.example.test/ping?${URL_QUERY} 200`),
    record(`Authorization: Bearer ${BEARER}`),
    record(`Authorization: Basic ${BASIC}`),
    record(`pairing code ${PAIRING} accepted`),
    record('headers', {
      Authorization: `Bearer ${ASSESSMENT_TOKEN}`,
      consentPayload: CONSENT_TEXT,
    }),
    record(`device key ${DEVICE_KEY_HEX}`),
    record(`blob ${BASE64_SECRET}`),
    record(`session ${SESSION_ID} started`),
    `plain line from an old version: sessionToken=${JWT} Authorization: Bearer ${ASSESSMENT_TOKEN}`,
    record('consent', { consent: { text: CONSENT_TEXT } }),
  ];
}

const report: RequirementsReport = {
  passed: true,
  checks: [
    { id: 'docker-running', status: 'pass' },
    { id: 'ram', status: 'pass', detail: '31.9 GB' },
    { id: 'disk', status: 'fail', detail: '3.0 GB free', remediation: 'Free some space.' },
  ],
  system: { os: 'windows', dockerVersion: '29.8.0', totalRamBytes: 34_000_000_000 },
};

const setupView: SetupView = {
  state: 'failed',
  steps: [
    { id: 'images', status: 'failed' },
    { id: 'editor', status: 'pending' },
  ],
  failure: {
    step: 'images',
    class: 'CHECK_CONNECTION',
    message: 'The environment could not be prepared.',
    code: 'images/network',
    retryable: true,
  },
  canCancel: false,
  canRetry: true,
};

const setupRecord: SetupRecord = {
  version: 1,
  sessionId: SESSION_ID,
  attemptKey: 'attempt-key-should-not-appear-7788',
  attemptKeySource: 'exchange',
  workspaceVolume: `tpi-ws-${SESSION_ID}`,
  stackHash: 'f'.repeat(64),
  lastStep: 'images',
  failure: {
    step: 'images',
    reason: 'network',
    failureClass: 'CHECK_CONNECTION',
    retryable: true,
  },
  updatedAt: '2026-10-06T12:00:00.000Z',
};

function input(overrides: Partial<DiagnosticsInput> = {}): DiagnosticsInput {
  return {
    generatedAt: '2026-10-06T12:30:00.000Z',
    app: {
      version: '0.1.0-beta.1',
      flavour: 'demo',
      electron: '44.5.1',
      chrome: '140.0.0.0',
      node: '24.0.0',
      os: 'Windows 10 (build 19045)',
      arch: 'x64',
    },
    checks: report,
    engine: [
      'docker client=29.8.0 server=29.8.0',
      `container tpi-ide-${SESSION_ID} localhost:5000/tpi-ide Up`,
    ],
    setup: { view: setupView, record: setupRecord },
    imageLock: {
      lockId: 'demo-local-20261006T145648Z',
      stub: false,
      images: [
        { name: 'ide', ref: `localhost:5000/tpi-ide@sha256:${'1a'.repeat(32)}`, present: true },
      ],
    },
    sessionIds: [SESSION_ID],
    logLines: plantedLog(),
    ...overrides,
  };
}

const decode = (bytes: Uint8Array): string => new TextDecoder().decode(bytes);

describe('buildDiagnosticsSummary', () => {
  it('reports the versions, the checks, the setup state and the images', () => {
    const text = buildDiagnosticsSummary(input());
    expect(text).toContain('0.1.0-beta.1');
    expect(text).toContain('demo');
    expect(text).toContain('Windows 10 (build 19045)');
    expect(text).toContain('44.5.1');
    expect(text).toContain('docker-running: pass');
    expect(text).toContain('disk: fail');
    expect(text).toContain('3.0 GB free');
    expect(text).toContain('images=failed');
    expect(text).toContain('images/network');
    expect(text).toContain('demo-local-20261006T145648Z');
    expect(text).toContain(`sha256:${'1a'.repeat(32)}`);
    expect(text).toContain('docker client=29.8.0');
  });

  it('reports VM facts when running in VM mode', () => {
    const text = buildDiagnosticsSummary({
      ...input(),
      runtime: 'vm',
      checks: {
        passed: true,
        checks: [{ id: 'vm-accelerator', status: 'pass', detail: 'KVM available' }],
        system: { os: 'linux', runtime: 'vm', vmEngineVersion: '1.2.0', hypervisor: 'kvm' },
      },
      vm: ['engine=qemu-kvm', 'guest=guest-2026.qcow2'],
    });
    expect(text).toContain('MicroVM:');
    expect(text).toContain('engine=qemu-kvm');
    expect(text).toContain('vm-accelerator: pass');
    expect(text).toContain('runtime=vm vmEngine=1.2.0 hypervisor=kvm');
  });

  it('shows a session only as a short fingerprint', () => {
    const text = buildDiagnosticsSummary(input());
    expect(text).not.toContain(SESSION_ID);
    expect(text).toContain(`session#${fingerprint(SESSION_ID)}`);
    expect(fingerprint(SESSION_ID)).toMatch(/^[0-9a-f]{8}$/);
    expect(fingerprint(SESSION_ID)).toBe(fingerprint(SESSION_ID));
    expect(fingerprint('another')).not.toBe(fingerprint(SESSION_ID));
  });

  it('leaves out the attempt key, the workspace volume name and environment variables', () => {
    const text = buildDiagnosticsSummary(input());
    expect(text).not.toContain('attempt-key-should-not-appear-7788');
    expect(text).not.toContain('tpi-ws-');
    expect(text).not.toMatch(/PATH=|APPDATA|USERPROFILE/);
  });

  it('lists the supervision state of every component with its restarts (DSK-024)', () => {
    const text = buildDiagnosticsSummary(
      input({
        supervision: {
          engine: { phase: 'healthy', restartsInWindow: 0, consecutiveFailures: 0 },
          ide: { phase: 'failed', restartsInWindow: 3, consecutiveFailures: 4 },
          editor: { phase: 'healthy', restartsInWindow: 0, consecutiveFailures: 0 },
          'editor-gateway': { phase: 'healthy', restartsInWindow: 0, consecutiveFailures: 0 },
          'ide-proxy': { phase: 'healthy', restartsInWindow: 0, consecutiveFailures: 0 },
          'toolchain-proxy': { phase: 'recovering', restartsInWindow: 1, consecutiveFailures: 1 },
        },
      }),
    );
    expect(text).toContain('Supervision:');
    expect(text).toContain('  engine: healthy');
    expect(text).toContain('  ide: failed restarts=3 failures=4');
    expect(text).toContain('  toolchain-proxy: recovering restarts=1');
  });

  it('says so when supervision is not running', () => {
    expect(buildDiagnosticsSummary(input())).toContain('Supervision: not running');
  });

  it('says so when a section is unavailable', () => {
    const text = buildDiagnosticsSummary(
      input({ checks: undefined, setup: undefined, imageLock: undefined, engine: [] }),
    );
    expect(text).toContain('Requirement checks: not run yet');
    expect(text).toContain('Setup: no information');
    expect(text).toContain('Platform images: not available');
  });
});

describe('buildDiagnosticsZip (S11: the bundle contains no secret)', () => {
  it.each([0, 6])(
    'no planted secret appears in the zip bytes or in any entry (compression level %i)',
    (level) => {
      const zip = buildDiagnosticsZip(input(), { level: level as 0 | 6 });
      const entries = unzipSync(zip);
      expect(Object.keys(entries).sort()).toEqual(['logs/main.log', 'summary.txt']);
      const everything = Object.values(entries)
        .map((bytes) => decode(bytes))
        .join('\n');
      const rawZip = Buffer.from(zip).toString('latin1');
      for (const secret of SECRETS) {
        expect(everything, `entry text leaks ${secret.slice(0, 8)}`).not.toContain(secret);
        expect(rawZip, `zip bytes leak ${secret.slice(0, 8)}`).not.toContain(secret);
      }
      // The scan is not vacuous: the redaction markers and the safe context are there.
      expect(everything).toContain('[REDACTED]');
      expect(decode(entries['logs/main.log'] ?? new Uint8Array())).toContain(
        'api.example.test/ping',
      );
    },
  );

  it('keeps the log lines in order and replaces the raw session id by its fingerprint', () => {
    const entries = unzipSync(buildDiagnosticsZip(input(), { level: 0 }));
    const log = decode(entries['logs/main.log'] ?? new Uint8Array());
    expect(log).toContain(`session#${fingerprint(SESSION_ID)} started`);
    const lines = log.trimEnd().split('\n');
    expect(lines[0]).toContain('GET https://');
    expect(lines).toHaveLength(plantedLog().length);
  });

  it('never puts crash dumps in the bundle, even if a caller still hands some over', () => {
    // Minidumps are process memory (tokens, codes, keys): they stay on this computer.
    const legacy = {
      ...input(),
      crashDumps: [{ name: 'crash-1.dmp', data: new Uint8Array([1, 2, 3]) }],
    } as DiagnosticsInput;
    const entries = unzipSync(buildDiagnosticsZip(legacy, { level: 0 }));
    expect(Object.keys(entries).some((n) => n.startsWith('crash/') || n.endsWith('.dmp'))).toBe(
      false,
    );
    expect(decode(entries['summary.txt'] ?? new Uint8Array())).toContain(
      'Crash dumps: never included',
    );
  });
});

describe('attempt key and install id (review F6)', () => {
  const ATTEMPT_KEY = 'attempt-key-should-not-appear-7788';
  const INSTALL_ID = '2c0a09f7-3b1d-4e8a-8f6c-5d4e3f2a1b0c';

  const planted = (): DiagnosticsInput =>
    input({
      engine: [
        'docker client=29.8.0 server=29.8.0',
        `volume: tpi-ws-${ATTEMPT_KEY}`,
        `volume: tpi-ws-${ATTEMPT_KEY}.data`,
      ],
      installId: INSTALL_ID,
      logLines: [
        `{"message":"workspace tpi-ws-${ATTEMPT_KEY} ready"}`,
        `{"message":"paired","fields":{"installId":"${INSTALL_ID}"}}`,
        `plain line install-id=${INSTALL_ID} and again ${INSTALL_ID}`,
      ],
    });

  it('neither the attempt key nor the install id appears anywhere in the bundle', () => {
    const entries = unzipSync(buildDiagnosticsZip(planted(), { level: 0 }));
    const everything = Object.values(entries)
      .map((bytes) => decode(bytes))
      .join('\n');
    expect(everything).not.toContain(ATTEMPT_KEY);
    expect(everything).not.toContain(INSTALL_ID);
    expect(everything).toContain(`attempt#${fingerprint(ATTEMPT_KEY)}`);
  });

  it('also scrubs an attempt key given only through the known keys', () => {
    const text = buildDiagnosticsSummary(
      input({
        setup: undefined,
        attemptKeys: ['other-attempt-key-9911'],
        engine: ['x other-attempt-key-9911'],
      }),
    );
    expect(text).not.toContain('other-attempt-key-9911');
  });

  it('any stray UUID in the summary becomes a fingerprint (not only the known ones)', () => {
    const stray = '9b2f6c1e-4d3a-4f5b-8c7d-0e1f2a3b4c5d';
    const text = buildDiagnosticsSummary(input({ engine: [`something ${stray}`] }));
    expect(text).not.toContain(stray);
    expect(text).toContain(`id#${fingerprint(stray)}`);
  });
});

describe('createDiagnosticsService', () => {
  function deps(overrides: Partial<DiagnosticsDeps> = {}): DiagnosticsDeps {
    return {
      now: () => Date.UTC(2026, 9, 6, 12, 30),
      app: input().app,
      checks: () => report,
      engine: () => Promise.resolve(['docker client=29.8.0']),
      setup: () => ({ view: setupView, record: setupRecord }),
      imageLock: () => input().imageLock,
      sessionIds: () => [SESSION_ID],
      readLogTail: () => Promise.resolve(plantedLog()),
      ...overrides,
    };
  }

  it('asks for the last 2000 log lines', async () => {
    const readLogTail = vi.fn(() => Promise.resolve([] as string[]));
    await createDiagnosticsService(deps({ readLogTail })).zip();
    expect(readLogTail).toHaveBeenCalledWith(2000);
  });

  it('a section that fails does not stop the bundle', async () => {
    const service = createDiagnosticsService(
      deps({
        engine: () => Promise.reject(new Error('docker is gone')),
        readLogTail: () => Promise.reject(new Error('disk')),
        setup: () => {
          throw new Error('boom');
        },
      }),
    );
    const entries = unzipSync(await service.zip());
    const summary = decode(entries['summary.txt'] ?? new Uint8Array());
    expect(summary).toContain('Engine: unavailable');
    expect(summary).toContain('Setup: no information');
    expect(decode(entries['logs/main.log'] ?? new Uint8Array())).toBe('');
  });

  it('the text summary for the clipboard has no secret either', async () => {
    const text = await createDiagnosticsService(deps()).summary();
    for (const secret of SECRETS) expect(text).not.toContain(secret);
    expect(text).toContain('0.1.0-beta.1');
  });
});
