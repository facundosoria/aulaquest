import { describe, expect, it } from 'vitest';
import type { RunSummary } from '@tpi/core';
import type { EgressBlockedPayload } from '@tpi/contracts';
import { describeBlocked, describeRun, latestRuns } from './runner-log';

const base: RunSummary = {
  runId: 'r-1',
  alias: 'maven',
  kind: 'TEST',
  command: 'mvn test',
  status: 'starting',
};

describe('describeRun', () => {
  it('shows an unfinished run as busy, without exit data', () => {
    expect(describeRun(base)).toMatchObject({ status: 'Iniciando', tone: 'busy', exitCode: '' });
    expect(describeRun({ ...base, status: 'running' })).toMatchObject({ status: 'En curso' });
  });

  it('shows a clean exit as ok with exit code and duration', () => {
    expect(
      describeRun({
        ...base,
        status: 'finished',
        exitCode: 0,
        durationMs: 12_345,
        terminatedBy: 'EXIT',
      }),
    ).toEqual({
      id: 'r-1',
      toolchain: 'maven',
      kind: 'TEST',
      command: 'mvn test',
      status: 'Terminó',
      exitCode: '0',
      duration: '12.3 s',
      terminatedBy: 'Terminó solo',
      tone: 'ok',
    });
  });

  it('tells failures, timeouts and cancellations apart', () => {
    const done = { ...base, status: 'finished' as const, durationMs: 400 };
    expect(describeRun({ ...done, exitCode: 1, terminatedBy: 'EXIT' })).toMatchObject({
      tone: 'fail',
      duration: '400 ms',
    });
    expect(describeRun({ ...done, exitCode: 137, terminatedBy: 'TIMEOUT' })).toMatchObject({
      tone: 'fail',
      terminatedBy: 'Se agotó el tiempo',
    });
    expect(describeRun({ ...done, exitCode: 137, terminatedBy: 'CANCELLED' })).toMatchObject({
      tone: 'neutral',
      terminatedBy: 'Cancelada',
    });
    expect(
      describeRun({ ...done, exitCode: null, durationMs: 125_000, terminatedBy: 'DAEMON_ERROR' }),
    ).toMatchObject({ exitCode: '', terminatedBy: 'Error del motor', duration: '2 min 5 s' });
  });
});

const blocked = (extra: Partial<EgressBlockedPayload> = {}): EgressBlockedPayload => ({
  origin: 'RUNNER',
  runId: 'r-1',
  destinationHost: 'example.com',
  destinationPort: 443,
  protocol: 'tcp',
  count: 3,
  ...extra,
});

describe('describeBlocked', () => {
  it('shows the destination, the run, the protocol and how many attempts', () => {
    expect(describeBlocked(blocked())).toEqual({
      destination: 'example.com:443',
      run: 'r-1',
      protocol: 'TCP',
      count: '3',
    });
    expect(describeBlocked(blocked({ protocol: 'http', destinationPort: 80 }))).toMatchObject({
      destination: 'example.com:80',
      protocol: 'HTTP',
    });
  });

  it('names the IDE as the source of an attempt made from the editor', () => {
    const fromIde: EgressBlockedPayload = {
      origin: 'IDE',
      destinationHost: 'evil.example',
      destinationPort: 443,
      protocol: 'tcp',
      count: 2,
    };
    expect(describeBlocked(fromIde)).toMatchObject({ run: 'IDE', destination: 'evil.example:443' });
  });

  it('leaves the run empty when the attempt could not be attributed', () => {
    const unattributed: EgressBlockedPayload = {
      origin: 'RUNNER',
      destinationHost: 'example.com',
      destinationPort: 443,
      protocol: 'tcp',
      count: 1,
    };
    expect(describeBlocked(unattributed).run).toBe('');
  });
});

describe('latestRuns', () => {
  it('lists the newest first and caps the length', () => {
    const runs = ['a', 'b', 'c'].map((runId) => ({ ...base, runId }));
    expect(latestRuns(runs, 2).map((r) => r.runId)).toEqual(['c', 'b']);
  });
});
