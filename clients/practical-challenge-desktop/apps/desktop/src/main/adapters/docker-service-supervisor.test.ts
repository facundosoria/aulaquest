import { beforeEach, describe, expect, it, vi } from 'vitest';
import type {
  Clock,
  ContainerEnginePort,
  Schedule,
  ServiceSupervisorDeps,
  ServiceSupervisorPort,
} from '@tpi/core';
import { serviceForwarderNetworkName } from '@tpi/core';
import { egressResourceNames } from './docker-egress-gateway';
import type { IdeImageSource } from './docker-ide-provider';
import { createDockerServiceSupervisor } from './docker-service-supervisor';

const mockCreateServiceSupervisor = vi.fn<(deps: ServiceSupervisorDeps) => ServiceSupervisorPort>();

vi.mock('@tpi/core', async (importOriginal) => {
  const actual = await importOriginal<Record<string, unknown>>();
  return {
    ...actual,
    createServiceSupervisor: (deps: ServiceSupervisorDeps) => mockCreateServiceSupervisor(deps),
  };
});

function fakeClock(): Pick<Clock, 'monotonicMs'> {
  let time = 1000;
  return { monotonicMs: () => (time += 10) };
}

function fakeSchedule(): Schedule {
  return vi.fn().mockReturnValue(vi.fn());
}

function fakeEngine(): ContainerEnginePort {
  return {
    ping: vi.fn().mockResolvedValue(true),
    hasImage: vi.fn().mockResolvedValue(true),
    listContainers: vi.fn().mockResolvedValue([]),
    listNetworks: vi.fn().mockResolvedValue([]),
    listVolumes: vi.fn().mockResolvedValue([]),
    createContainer: vi.fn().mockResolvedValue('container-id'),
    startContainer: vi.fn().mockResolvedValue(undefined),
    stopContainer: vi.fn().mockResolvedValue(undefined),
    removeContainer: vi.fn().mockResolvedValue(undefined),
    inspectContainer: vi.fn().mockResolvedValue({ id: 'cid', name: 'cname', state: 'running' }),
    createNetwork: vi.fn().mockResolvedValue('network-id'),
    removeNetwork: vi.fn().mockResolvedValue(undefined),
    inspectNetwork: vi.fn().mockResolvedValue({ id: 'nid', name: 'nname' }),
    connectNetwork: vi.fn().mockResolvedValue(undefined),
    disconnectNetwork: vi.fn().mockResolvedValue(undefined),
    createVolume: vi.fn().mockResolvedValue('vol-id'),
    removeVolume: vi.fn().mockResolvedValue(undefined),
    attachProcess: vi.fn().mockResolvedValue({
      writes: [],
      write: vi.fn(),
      done: Promise.resolve({ exitCode: 0 }),
    }),
    execInContainer: vi.fn().mockResolvedValue({ exitCode: 0, stdout: '', stderr: '' }),
    streamLogs: vi.fn().mockReturnValue(vi.fn()),
    readArchive: vi.fn().mockResolvedValue(Buffer.alloc(0)),
    extractArchive: vi.fn().mockResolvedValue(undefined),
  } as unknown as ContainerEnginePort;
}

function fakeImage(resolver: () => Promise<string>): IdeImageSource {
  return { resolve: vi.fn(resolver) };
}

function fakeSupervisor(): ServiceSupervisorPort {
  return {
    ensureStarted: vi.fn().mockResolvedValue(undefined),
    publishToolchainPorts: vi.fn().mockResolvedValue({ ports: [], release: vi.fn() }),
  };
}

describe('createDockerServiceSupervisor', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockCreateServiceSupervisor.mockReturnValue(fakeSupervisor());
  });

  it('delegates to createServiceSupervisor forwarding engine, clock and schedule', () => {
    const engine = fakeEngine();
    const clock = fakeClock();
    const schedule = fakeSchedule();
    const image = fakeImage(() => Promise.resolve('tpi-node:latest'));
    const dummySupervisor = fakeSupervisor();
    mockCreateServiceSupervisor.mockReturnValue(dummySupervisor);

    const supervisor = createDockerServiceSupervisor({
      engine,
      clock,
      schedule,
      image,
    });

    expect(supervisor).toBe(dummySupervisor);
    expect(mockCreateServiceSupervisor).toHaveBeenCalledTimes(1);

    const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
    expect(callOptions?.engine).toBe(engine);
    expect(callOptions?.clock).toBe(clock);
    expect(callOptions?.schedule).toBe(schedule);
  });

  it('wires the internal network to egressResourceNames internal network of the session', () => {
    const engine = fakeEngine();
    const clock = fakeClock();
    const schedule = fakeSchedule();
    const image = fakeImage(() => Promise.resolve('image:tag'));

    createDockerServiceSupervisor({ engine, clock, schedule, image });

    const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
    expect(callOptions).toBeDefined();

    const internalNetwork = callOptions?.internalNetwork;
    expect(internalNetwork).toBeDefined();
    if (internalNetwork) {
      expect(internalNetwork('session-123')).toBe(egressResourceNames('session-123').internal);
      expect(internalNetwork('session-abc')).toBe('tpi-egi-session-abc');
      expect(internalNetwork('custom-test')).toBe('tpi-egi-custom-test');
    }
  });

  it('wires the forwarder network to serviceForwarderNetworkName', () => {
    const engine = fakeEngine();
    const clock = fakeClock();
    const schedule = fakeSchedule();
    const image = fakeImage(() => Promise.resolve('image:tag'));

    createDockerServiceSupervisor({ engine, clock, schedule, image });

    const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
    expect(callOptions?.forwarderNetwork).toBe(serviceForwarderNetworkName);
    expect(callOptions?.forwarderNetwork('s999')).toBe('tpi-svcp-s999');
  });

  describe('forwarderImage resolution and caching behavior', () => {
    it('resolves image once and caches the resolved promise across multiple invocations', async () => {
      const resolveMock = vi.fn().mockResolvedValue('tpi-egress-proxy@sha256:abcd1234');
      const image: IdeImageSource = { resolve: resolveMock };

      createDockerServiceSupervisor({
        engine: fakeEngine(),
        clock: fakeClock(),
        schedule: fakeSchedule(),
        image,
      });

      const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
      const forwarderImage = callOptions?.forwarderImage;
      expect(forwarderImage).toBeDefined();
      if (!forwarderImage) return;

      // First call triggers resolution
      const firstResult = await forwarderImage();
      expect(firstResult).toBe('tpi-egress-proxy@sha256:abcd1234');
      expect(resolveMock).toHaveBeenCalledTimes(1);

      // Second and third calls return cached promise without calling resolve again
      const secondResult = await forwarderImage();
      const thirdResult = await forwarderImage();
      expect(secondResult).toBe('tpi-egress-proxy@sha256:abcd1234');
      expect(thirdResult).toBe('tpi-egress-proxy@sha256:abcd1234');
      expect(resolveMock).toHaveBeenCalledTimes(1);
    });

    it('clears cached promise on failure allowing subsequent retries to re-resolve', async () => {
      const error = new Error('Docker build failed: missing layer');
      const resolveMock = vi
        .fn<() => Promise<string>>()
        .mockRejectedValueOnce(error)
        .mockResolvedValueOnce('tpi-egress-proxy@sha256:recovered');
      const image: IdeImageSource = { resolve: resolveMock };

      createDockerServiceSupervisor({
        engine: fakeEngine(),
        clock: fakeClock(),
        schedule: fakeSchedule(),
        image,
      });

      const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
      const forwarderImage = callOptions?.forwarderImage;
      expect(forwarderImage).toBeDefined();
      if (!forwarderImage) return;

      // First call fails and throws error
      await expect(forwarderImage()).rejects.toThrow('Docker build failed: missing layer');
      expect(resolveMock).toHaveBeenCalledTimes(1);

      // Cache was cleared on failure: next call attempts to resolve again instead of staying stuck
      const secondResult = await forwarderImage();
      expect(secondResult).toBe('tpi-egress-proxy@sha256:recovered');
      expect(resolveMock).toHaveBeenCalledTimes(2);

      // Subsequent successful call uses cache
      const thirdResult = await forwarderImage();
      expect(thirdResult).toBe('tpi-egress-proxy@sha256:recovered');
      expect(resolveMock).toHaveBeenCalledTimes(2);
    });
  });

  describe('healthPollIntervalMs parameter forwarding', () => {
    it('passes custom healthPollIntervalMs when provided', () => {
      createDockerServiceSupervisor({
        engine: fakeEngine(),
        clock: fakeClock(),
        schedule: fakeSchedule(),
        image: fakeImage(() => Promise.resolve('img:1')),
        healthPollIntervalMs: 250,
      });

      const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
      expect(callOptions?.healthPollIntervalMs).toBe(250);
    });

    it('omits healthPollIntervalMs when undefined', () => {
      createDockerServiceSupervisor({
        engine: fakeEngine(),
        clock: fakeClock(),
        schedule: fakeSchedule(),
        image: fakeImage(() => Promise.resolve('img:1')),
      });

      const callOptions = mockCreateServiceSupervisor.mock.calls[0]?.[0];
      expect(callOptions).toBeDefined();
      expect(callOptions).not.toHaveProperty('healthPollIntervalMs');
    });
  });
});
