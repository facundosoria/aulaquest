import { describe, expect, it, vi } from 'vitest';
import {
  SessionEndedError,
  createCancellationToken,
  createFakeGuestVm,
  type ContainerEnginePort,
  type FakeGuestVmChannel,
  type GuestVmFrame,
  type ProvisionOptions,
  type ProvisionProgress,
  type ProvisionRequest,
  type WorkspaceRef,
} from '@tpi/core';
import { FakeGuest } from '../../../../../tools/fake-guest/src/fake-guest';
import { VM_PROVISIONER_KIND, createVmRepositoryProvisioner } from './vm-repository-provisioner';

const workspace: WorkspaceRef = {
  volume: 'vm-ws-s1',
  mountPath: '/workspace',
  owner: { uid: 1000, gid: 1000 },
};

const fakeRequest = (overrides: Partial<ProvisionRequest> = {}): ProvisionRequest => ({
  sessionId: 's1',
  attemptKey: 'a-s1',
  repo: {
    url: 'https://backend.test/git/repo.git',
    branch: 'main',
  },
  workspace,
  credentials: {
    token: vi.fn().mockResolvedValue('test-token-123'),
  },
  context: {
    engine: {} as ContainerEnginePort,
    ideImage: { repository: 'tpi-ide', digest: 'sha256:123' },
    backendOrigin: 'https://backend.test',
    packaged: false,
  },
  ...overrides,
});

const fakeOptions = (
  overrides: Partial<ProvisionOptions> = {},
): {
  options: ProvisionOptions;
  progressList: ProvisionProgress[];
} => {
  const progressList: ProvisionProgress[] = [];
  return {
    progressList,
    options: {
      signal: createCancellationToken(),
      onProgress: (p) => progressList.push(p),
      ...overrides,
    },
  };
};

function attachFakeGuest(fakeChannel: FakeGuestVmChannel, guest: FakeGuest): void {
  const originalSend = fakeChannel.send.bind(fakeChannel);
  fakeChannel.send = (frame) => {
    void originalSend(frame);
    const line = typeof frame === 'string' ? frame : JSON.stringify(frame);
    const responses = guest.processLine(line);
    if (responses) {
      for (const resp of responses) {
        fakeChannel.receiveFrame(JSON.parse(resp) as GuestVmFrame);
      }
    }
  };
}

describe('createVmRepositoryProvisioner (DSK-018, Stage 1.5)', () => {
  it('has kind vm-provisioner and requires no container images', () => {
    const guestVm = createFakeGuestVm('healthy');
    const provisioner = createVmRepositoryProvisioner({ guestVm });

    expect(provisioner.kind).toBe(VM_PROVISIONER_KIND);
    expect(provisioner.requiredImages()).toEqual([]);
  });

  it('provisions repository against FakeGuest when workspace is empty', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const fakeChannel = guestVm.getChannel('vm-s1');
    const fakeGuest = new FakeGuest();
    attachFakeGuest(fakeChannel, fakeGuest);

    const provisioner = createVmRepositoryProvisioner({ guestVm });
    const { options, progressList } = fakeOptions();

    const outcome = await provisioner.provision(fakeRequest(), options);
    expect(outcome.kind).toBe('provisioned');
    expect(progressList.map((p) => p.phase)).toEqual(['connecting', 'finalizing']);

    // Verify the guest clone handler persisted the attempt marker.
    const read = fakeGuest.fs.read('.tpi-ready');
    expect(read).toBeDefined();
    expect(JSON.parse(read?.content ?? '{}')).toMatchObject({
      version: 1,
      attemptKey: 'a-s1',
      branch: 'main',
    });
  });

  it.each([
    [
      { authorLogin: ' student-1 ', authorEmail: ' student@example.com ' },
      { authorLogin: 'student-1', authorEmail: 'student@example.com' },
    ],
    [{}, {}],
    [{ authorLogin: 'student', authorEmail: 'invalid' }, {}],
    [{ authorLogin: 'student', authorEmail: `${'a'.repeat(250)}@example.com` }, {}],
  ])('sends only a valid delivered identity: %o', async (identity, expected) => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const channel = guestVm.getChannel('vm-s1');
    attachFakeGuest(channel, new FakeGuest());
    const request = fakeRequest();
    const result = await createVmRepositoryProvisioner({ guestVm }).provision(
      { ...request, repo: { ...request.repo, ...identity } },
      fakeOptions().options,
    );
    expect(result.kind).toBe('provisioned');
    const frame = channel.sentFrames[0] as GuestVmFrame;
    expect({
      ...(frame.authorLogin === undefined ? {} : { authorLogin: frame.authorLogin }),
      ...(frame.authorEmail === undefined ? {} : { authorEmail: frame.authorEmail }),
    }).toEqual(expected);
  });

  it('answers already-present against FakeGuest when workspace already has repository (A1)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const fakeChannel = guestVm.getChannel('vm-s1');
    const fakeGuest = new FakeGuest({
      initialFiles: {
        '.tpi-ready': '{"version":1,"attemptKey":"a-s1","branch":"main"}\n',
      },
    });
    attachFakeGuest(fakeChannel, fakeGuest);

    const provisioner = createVmRepositoryProvisioner({ guestVm });
    const { options, progressList } = fakeOptions();

    const outcome = await provisioner.provision(fakeRequest(), options);
    expect(outcome.kind).toBe('already-present');
    expect(progressList.some((p) => p.phase === 'finalizing')).toBe(true);
  });

  it('consumes scripted failures in order (A10)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const provisioner = createVmRepositoryProvisioner({
      guestVm,
      failureScript: [{ reason: 'network' }, { reason: 'unavailable', retryAfterSec: 30 }],
    });

    expect(provisioner.remainingScript()).toBe(2);

    const { options: opt1 } = fakeOptions();
    const res1 = await provisioner.provision(fakeRequest(), opt1);
    expect(res1.kind).toBe('failed');
    if (res1.kind === 'failed') {
      expect(res1.reason).toBe('network');
    }

    expect(provisioner.remainingScript()).toBe(1);

    const { options: opt2 } = fakeOptions();
    const res2 = await provisioner.provision(fakeRequest(), opt2);
    expect(res2.kind).toBe('failed');
    if (res2.kind === 'failed') {
      expect(res2.reason).toBe('unavailable');
      expect(res2.retryAfterSec).toBe(30);
    }

    expect(provisioner.remainingScript()).toBe(0);

    // Can queue more via scriptFailure
    provisioner.scriptFailure('repo-not-ready');
    expect(provisioner.remainingScript()).toBe(1);
    const { options: opt3 } = fakeOptions();
    const res3 = await provisioner.provision(fakeRequest(), opt3);
    expect(res3.kind).toBe('failed');
    if (res3.kind === 'failed') {
      expect(res3.reason).toBe('repo-not-ready');
    }
  });

  it('fails with cancelled when token is aborted (A6)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const provisioner = createVmRepositoryProvisioner({ guestVm });
    const { options } = fakeOptions();
    options.signal.abort();

    const outcome = await provisioner.provision(fakeRequest(), options);
    expect(outcome.kind).toBe('failed');
    if (outcome.kind === 'failed') {
      expect(outcome.reason).toBe('cancelled');
    }
  });

  it('fails with session-ended or auth-rejected when token acquisition fails (P6)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const provisioner = createVmRepositoryProvisioner({ guestVm });

    // SessionEndedError
    const reqEnded = fakeRequest({
      credentials: {
        token: vi.fn().mockRejectedValue(new SessionEndedError('Session finished')),
      },
    });
    const { options: opt1 } = fakeOptions();
    const res1 = await provisioner.provision(reqEnded, opt1);
    expect(res1.kind).toBe('failed');
    if (res1.kind === 'failed') {
      expect(res1.reason).toBe('session-ended');
    }

    // Generic error
    const reqErr = fakeRequest({
      credentials: {
        token: vi.fn().mockRejectedValue(new Error('Network error')),
      },
    });
    const { options: opt2 } = fakeOptions();
    const res2 = await provisioner.provision(reqErr, opt2);
    expect(res2.kind).toBe('failed');
    if (res2.kind === 'failed') {
      expect(res2.reason).toBe('auth-rejected');
    }
  });

  it('fails with unavailable when guest VM is stopped or unhealthy', async () => {
    const guestVm = createFakeGuestVm('stopped');
    const provisioner = createVmRepositoryProvisioner({ guestVm });
    const { options } = fakeOptions();

    const outcome = await provisioner.provision(fakeRequest(), options);
    expect(outcome.kind).toBe('failed');
    if (outcome.kind === 'failed') {
      expect(outcome.reason).toBe('unavailable');
    }
  });

  it('classifies Git HTTP errors to appropriate taxonomy reasons', async () => {
    const testStatus = async (status: number, expectedReason: string) => {
      const guestVm = createFakeGuestVm('healthy');
      await guestVm.start({ sessionId: `s-${status}` });
      const fakeChannel = guestVm.getChannel(`vm-s-${status}`);

      const fakeGuest = new FakeGuest({ cloneErrorStatus: status });
      attachFakeGuest(fakeChannel, fakeGuest);

      const provisioner = createVmRepositoryProvisioner({ guestVm });
      const { options } = fakeOptions();
      const outcome = await provisioner.provision(
        fakeRequest({ sessionId: `s-${status}` }),
        options,
      );
      expect(outcome.kind).toBe('failed');
      if (outcome.kind === 'failed') {
        expect(outcome.reason).toBe(expectedReason);
      }
    };

    await testStatus(401, 'auth-rejected');
    await testStatus(403, 'auth-rejected');
    await testStatus(404, 'repo-not-ready');
    await testStatus(500, 'internal');
  });
});
