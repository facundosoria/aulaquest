/**
 * GuestVmPort: lifecycle and communication channel for the microVM guest.
 *
 * In the VM runtime (TPI_RUNTIME=vm), Electron runs natively on the host, while
 * the student code, JDT LS, and the execution engine run inside an isolated Linux
 * guest without network interfaces (DSK-036..DSK-039).
 *
 * All interaction between host and guest takes place over a single multiplexed channel
 * carrying framed messages.
 */

export type GuestVmHealth = 'starting' | 'healthy' | 'unhealthy' | 'stopped';

export interface GuestVmStartRequest {
  readonly sessionId: string;
  readonly attemptKey?: string;
  readonly diskPath?: string;
  readonly timeoutMs?: number;
}

export interface GuestVmHandle {
  readonly vmId: string;
  readonly sessionId: string;
  readonly engineVersion?: string;
}

export type GuestVmStreamName = 'control' | 'runner' | 'lsp' | 'fs' | 'git' | 'sys' | 'port';

export interface GuestVmFrame<T = unknown> {
  readonly v: 1;
  readonly s: GuestVmStreamName;
  readonly id?: string;
  readonly t: string;
  readonly payload?: T;
  readonly [key: string]: unknown;
}

export interface GuestVmChannel {
  send(frame: GuestVmFrame | string): Promise<void> | void;
  onMessage(listener: (frame: GuestVmFrame) => void): () => void;
  close(): Promise<void> | void;
  readonly isClosed?: boolean;
}

export interface GuestVmPort {
  start(request: GuestVmStartRequest): Promise<GuestVmHandle>;
  stop(vmId: string): Promise<void>;
  health(vmId: string): Promise<GuestVmHealth>;
  channel(vmId: string): GuestVmChannel;
}

export interface FakeGuestVmChannel extends GuestVmChannel {
  readonly sentFrames: (GuestVmFrame | string)[];
  receiveFrame(frame: GuestVmFrame): void;
  close(): void;
}

export interface FakeGuestVm extends GuestVmPort {
  readonly starts: GuestVmStartRequest[];
  readonly stops: string[];
  setHealth(health: GuestVmHealth): void;
  getChannel(vmId: string): FakeGuestVmChannel;
}

export function createFakeGuestVmChannel(): FakeGuestVmChannel {
  const sentFrames: (GuestVmFrame | string)[] = [];
  const listeners = new Set<(frame: GuestVmFrame) => void>();
  let closed = false;

  return {
    sentFrames,
    get isClosed() {
      return closed;
    },
    send(frame) {
      if (closed) throw new Error('Channel is closed');
      sentFrames.push(frame);
    },
    onMessage(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    receiveFrame(frame) {
      if (closed) return;
      for (const listener of listeners) {
        listener(frame);
      }
    },
    close(): void {
      closed = true;
      listeners.clear();
    },
  };
}

export function createFakeGuestVm(initialHealth: GuestVmHealth = 'healthy'): FakeGuestVm {
  let currentHealth = initialHealth;
  const starts: GuestVmStartRequest[] = [];
  const stops: string[] = [];
  const channels = new Map<string, FakeGuestVmChannel>();

  const getOrCreateChannel = (vmId: string): FakeGuestVmChannel => {
    let chan = channels.get(vmId);
    if (!chan) {
      chan = createFakeGuestVmChannel();
      channels.set(vmId, chan);
    }
    return chan;
  };

  return {
    starts,
    stops,
    setHealth(health) {
      currentHealth = health;
    },
    getChannel(vmId) {
      return getOrCreateChannel(vmId);
    },
    start(request) {
      starts.push(request);
      currentHealth = 'healthy';
      const vmId = `vm-${request.sessionId}`;
      // A boot has its own channel, as the launcher's: a channel closed by the previous stop is replaced.
      if (channels.get(vmId)?.isClosed !== false) channels.delete(vmId);
      getOrCreateChannel(vmId);
      return Promise.resolve({
        vmId,
        sessionId: request.sessionId,
        engineVersion: 'fake-vm-1.0.0',
      });
    },
    stop(vmId) {
      stops.push(vmId);
      currentHealth = 'stopped';
      const chan = channels.get(vmId);
      if (chan) {
        chan.close();
      }
      return Promise.resolve();
    },
    health() {
      return Promise.resolve(currentHealth);
    },
    channel(vmId) {
      return getOrCreateChannel(vmId);
    },
  };
}
