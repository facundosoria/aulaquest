/* eslint-disable @typescript-eslint/no-non-null-assertion */
import { createHash } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import canonicalize from 'canonicalize';
import { canonicalizeJcs } from '@tpi/contracts';
import { buildClipboardCopy, buildClipboardPaste } from '../../../agent/src/clipboard-capture';

const repoRoot = resolve(import.meta.dirname, '../../..');
const fixturesDir = resolve(repoRoot, 'contracts/assessment/fixtures');

function sha256Hex(data: string): string {
  return createHash('sha256').update(data, 'utf8').digest('hex');
}

function sha256Jcs(value: unknown): string {
  return sha256Hex(canonicalizeJcs(value));
}

function generateEnvReportedFixture(): void {
  const stack = {
    toolchains: [
      {
        alias: 'maven',
        image: 'maven@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5',
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: {
          cpus: 2,
          memoryMb: 1536,
          timeoutSec: 300,
          pids: 256,
        },
      },
    ],
    services: [],
  };

  const stackHash = sha256Jcs(stack);
  const payload = {
    appVersion: '0.1.0-beta.1',
    dockerVersion: 'qemu-9.0.0 (microvm-kvm)',
    ideImageDigest: 'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069',
    os: 'linux-x64',
    stackHash,
    toolchainImageDigests: [
      'sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5',
    ],
  };

  const canonicalPayload = canonicalize(payload)!;
  const payloadHash = sha256Hex(canonicalPayload);
  const prevHash = '0000000000000000000000000000000000000000000000000000000000000000';

  const eventInput = {
    eventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a201',
    sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102',
    seq: 1,
    clientTs: '2026-10-16T02:00:00.000Z',
    type: 'ENV_REPORTED',
    typeVersion: 1,
    payload,
    source: 'APP',
  };

  const canonicalEventObj = {
    clientTs: eventInput.clientTs,
    payloadHash,
    prevHash,
    seq: eventInput.seq,
    sessionId: eventInput.sessionId,
    source: eventInput.source,
    stream: 'CLIENT',
    type: eventInput.type,
    typeVersion: eventInput.typeVersion,
  };
  const canonicalEvent = canonicalize(canonicalEventObj)!;
  const eventHash = sha256Hex(canonicalEvent);

  const fixture = {
    name: 'CON-101-env-reported-vm-v1',
    input: eventInput,
    expected: {
      canonicalPayload,
      payloadHash,
      prevHash,
      canonicalEvent,
      eventHash,
    },
  };

  const targetPath = resolve(fixturesDir, 'env-reported-vm-v1.json');
  writeFileSync(targetPath, `${JSON.stringify(fixture, null, 2)}\n`, 'utf8');
  console.log(`Generated: ${targetPath}`);
}

function generatePtyExecutionFixture(): void {
  const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';
  const commandEventId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a301';
  const commandStartedAt = '2026-10-16T02:00:01.000Z';

  const cmdPayload = {
    command: 'mvn test -B',
    cwd: '.',
    startedAt: commandStartedAt,
  };
  const cmdCanonicalPayload = canonicalize(cmdPayload)!;
  const cmdPayloadHash = sha256Hex(cmdCanonicalPayload);
  const cmdPrevHash = '0000000000000000000000000000000000000000000000000000000000000000';

  const cmdEventInput = {
    eventId: commandEventId,
    sessionId,
    seq: 1,
    clientTs: commandStartedAt,
    type: 'PTY_COMMAND',
    typeVersion: 1,
    payload: cmdPayload,
    source: 'AGENT',
  };
  const cmdCanonicalEventObj = {
    clientTs: cmdEventInput.clientTs,
    payloadHash: cmdPayloadHash,
    prevHash: cmdPrevHash,
    seq: cmdEventInput.seq,
    sessionId: cmdEventInput.sessionId,
    source: cmdEventInput.source,
    stream: 'CLIENT',
    type: cmdEventInput.type,
    typeVersion: cmdEventInput.typeVersion,
  };
  const cmdCanonicalEvent = canonicalize(cmdCanonicalEventObj)!;
  const cmdEventHash = sha256Hex(cmdCanonicalEvent);

  // PTY_OUTPUT chunk
  const outPayload = {
    commandEventId,
    chunk:
      '[INFO] Running utn.frc.tpi.AppTest\n[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0\n',
    truncated: false,
  };
  const outCanonicalPayload = canonicalize(outPayload)!;
  const outPayloadHash = sha256Hex(outCanonicalPayload);
  const outClientTs = '2026-10-16T02:00:01.500Z';
  const outEventInput = {
    eventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a302',
    sessionId,
    seq: 2,
    clientTs: outClientTs,
    type: 'PTY_OUTPUT',
    typeVersion: 1,
    payload: outPayload,
    source: 'AGENT',
  };
  const outCanonicalEventObj = {
    clientTs: outEventInput.clientTs,
    payloadHash: outPayloadHash,
    prevHash: cmdEventHash,
    seq: outEventInput.seq,
    sessionId: outEventInput.sessionId,
    source: outEventInput.source,
    stream: 'CLIENT',
    type: outEventInput.type,
    typeVersion: outEventInput.typeVersion,
  };
  const outCanonicalEvent = canonicalize(outCanonicalEventObj)!;
  const outEventHash = sha256Hex(outCanonicalEvent);

  const fixture = {
    name: 'WBK-004-pty-execution-v1',
    command: {
      input: cmdEventInput,
      expected: {
        canonicalPayload: cmdCanonicalPayload,
        payloadHash: cmdPayloadHash,
        prevHash: cmdPrevHash,
        canonicalEvent: cmdCanonicalEvent,
        eventHash: cmdEventHash,
      },
    },
    output: {
      input: outEventInput,
      expected: {
        canonicalPayload: outCanonicalPayload,
        payloadHash: outPayloadHash,
        prevHash: cmdEventHash,
        canonicalEvent: outCanonicalEvent,
        eventHash: outEventHash,
      },
    },
  };

  const targetPath = resolve(fixturesDir, 'pty-execution-v1.json');
  writeFileSync(targetPath, `${JSON.stringify(fixture, null, 2)}\n`, 'utf8');
  console.log(`Generated: ${targetPath}`);
}

function generateEditorEventsFixture(): void {
  const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

  // 1. Editor Copy
  const copyBuilt = buildClipboardCopy({
    file: 'src/ñandú.java',
    range: { startLine: 10, startColumn: 1, endLine: 12, endColumn: 20 },
    text: 'int result = calculateScore();',
    truncated: false,
    characters: 30,
    lines: 1,
  });

  const copyCanonicalPayload = canonicalize(copyBuilt.payload)!;
  const copyPayloadHash = sha256Hex(copyCanonicalPayload);
  const copyPrevHash = '0000000000000000000000000000000000000000000000000000000000000000';
  const copyClientTs = '2026-10-16T02:00:02.000Z';

  const copyEventInput = {
    eventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a401',
    sessionId,
    seq: 1,
    clientTs: copyClientTs,
    type: 'EDITOR_COPY',
    typeVersion: 1,
    payload: copyBuilt.payload,
    source: 'AGENT',
  };

  const copyCanonicalEventObj = {
    clientTs: copyEventInput.clientTs,
    payloadHash: copyPayloadHash,
    prevHash: copyPrevHash,
    seq: copyEventInput.seq,
    sessionId: copyEventInput.sessionId,
    source: copyEventInput.source,
    stream: 'CLIENT',
    type: copyEventInput.type,
    typeVersion: copyEventInput.typeVersion,
  };
  const copyCanonicalEvent = canonicalize(copyCanonicalEventObj)!;
  const copyEventHash = sha256Hex(copyCanonicalEvent);

  // 2. Editor Paste
  const pasteBuilt = buildClipboardPaste({
    file: 'src/ñandú.java',
    range: { startLine: 15, startColumn: 5, endLine: 15, endColumn: 35 },
    text: 'int result = calculateScore();',
    applied: true,
    originalBytes: 30,
  });

  const pasteCanonicalPayload = canonicalize(pasteBuilt.payload)!;
  const pastePayloadHash = sha256Hex(pasteCanonicalPayload);
  const pasteClientTs = '2026-10-16T02:00:03.000Z';

  const pasteEventInput = {
    eventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a402',
    sessionId,
    seq: 2,
    clientTs: pasteClientTs,
    type: 'EDITOR_PASTE',
    typeVersion: 1,
    payload: pasteBuilt.payload,
    source: 'AGENT',
  };

  const pasteCanonicalEventObj = {
    clientTs: pasteEventInput.clientTs,
    payloadHash: pastePayloadHash,
    prevHash: copyEventHash,
    seq: pasteEventInput.seq,
    sessionId: pasteEventInput.sessionId,
    source: pasteEventInput.source,
    stream: 'CLIENT',
    type: pasteEventInput.type,
    typeVersion: pasteEventInput.typeVersion,
  };
  const pasteCanonicalEvent = canonicalize(pasteCanonicalEventObj)!;
  const pasteEventHash = sha256Hex(pasteCanonicalEvent);

  const fixture = {
    name: 'WBK-004-editor-events-v1',
    copy: {
      input: copyEventInput,
      expected: {
        canonicalPayload: copyCanonicalPayload,
        payloadHash: copyPayloadHash,
        prevHash: copyPrevHash,
        canonicalEvent: copyCanonicalEvent,
        eventHash: copyEventHash,
      },
    },
    paste: {
      input: pasteEventInput,
      expected: {
        canonicalPayload: pasteCanonicalPayload,
        payloadHash: pastePayloadHash,
        prevHash: copyEventHash,
        canonicalEvent: pasteCanonicalEvent,
        eventHash: pasteEventHash,
      },
    },
  };

  const targetPath = resolve(fixturesDir, 'editor-events-v1.json');
  writeFileSync(targetPath, `${JSON.stringify(fixture, null, 2)}\n`, 'utf8');
  console.log(`Generated: ${targetPath}`);
}

generateEnvReportedFixture();
generatePtyExecutionFixture();
generateEditorEventsFixture();
