import { randomUUID } from 'node:crypto';
import { Duplex } from 'node:stream';
import {
  MAX_VM_PORT_CONNECTIONS,
  MAX_VM_PORT_DATA_BYTES,
  MAX_VM_PORT_WINDOW_BYTES,
  vmPortFrameSchema,
  type VmPortFrame,
} from '@tpi/contracts';
import type { GuestVmChannel, GuestVmPort } from '@tpi/core';

const sessionMuxes = new WeakMap<GuestVmChannel, VmPortMux>();

/** Returns the single port mux attached to this VM session's shared channel. */
export function getVmPortMux(guestVm: Pick<GuestVmPort, 'channel'>, vmId: string): VmPortMux {
  return getChannelPortMux(guestVm.channel(vmId));
}

/** Used by channel routing when a logical control or runner process attaches. */
export function getChannelPortMux(channel: GuestVmChannel): VmPortMux {
  if (channel.isClosed) throw new Error('Channel is closed');
  let mux = sessionMuxes.get(channel);
  if (mux?.isClosed !== false) {
    mux = new VmPortMux(channel);
    sessionMuxes.set(channel, mux);
  }
  return mux;
}

type Connection = {
  stream: Duplex;
  dir: 'to-guest' | 'to-host';
  pending: number;
  waiting: Array<() => void>;
  deferredAcks: number[];
  opened: boolean;
};

/** TCP byte streams carried over the authenticated VM channel. */
export class VmPortMux {
  private readonly connections = new Map<string, Connection>();
  private readonly allowed = new Set<number>();
  private readonly handlers = new Map<'egress', (stream: Duplex) => void>();
  private readonly unsubscribe: () => void;
  private detached = false;

  get isClosed(): boolean {
    return this.detached;
  }

  constructor(
    private readonly channel: GuestVmChannel,
    private readonly log: (message: string) => void = () => undefined,
  ) {
    this.unsubscribe = channel.onMessage((frame) => {
      if (frame.s !== 'port') return;
      const parsed = vmPortFrameSchema.safeParse(frame);
      if (!parsed.success) {
        void this.channel.close();
        return;
      }
      void this.receive(parsed.data).catch(() => {
        void this.channel.close();
      });
    });
  }

  private send(frame: VmPortFrame): Promise<void> {
    return Promise.resolve(this.channel.send(frame));
  }

  async allow(ports: readonly number[]): Promise<void> {
    const frame = vmPortFrameSchema.parse({
      v: 1,
      s: 'port',
      t: 'allow',
      id: 'allow',
      ports: [...ports],
    });
    this.allowed.clear();
    for (const port of ports) this.allowed.add(port);
    await this.send(frame);
  }

  onToHost(target: 'egress', handler: (stream: Duplex) => void): () => void {
    this.handlers.set(target, handler);
    return () => {
      if (this.handlers.get(target) === handler) this.handlers.delete(target);
    };
  }

  async openToGuest(port: number): Promise<Duplex> {
    if (!this.allowed.has(port)) throw new Error('not-allowed');
    if (this.count('to-guest') >= MAX_VM_PORT_CONNECTIONS) throw new Error('limit');
    const id = randomUUID();
    const conn = this.create(id, 'to-guest', false);
    const opened = new Promise<Duplex>((resolve, reject) => {
      const timeout = setTimeout(() => {
        this.remove(id);
        reject(new Error('unavailable'));
      }, 30_000);
      conn.stream.once('connect', () => {
        clearTimeout(timeout);
        resolve(conn.stream);
      });
      conn.stream.once('error', (error) => {
        clearTimeout(timeout);
        reject(error);
      });
    });
    try {
      await this.send({ v: 1, s: 'port', t: 'open', id, dir: 'to-guest', port });
    } catch (error) {
      this.remove(id);
      throw error;
    }
    return opened;
  }

  private count(dir: Connection['dir']): number {
    return [...this.connections.values()].filter((conn) => conn.dir === dir).length;
  }

  private remove(id: string): void {
    const conn = this.connections.get(id);
    if (!conn) return;
    this.connections.delete(id);
    for (const wake of conn.waiting) wake();
    conn.stream.push(null);
  }

  private create(id: string, dir: Connection['dir'], opened: boolean): Connection {
    const conn: Connection = {
      stream: undefined as unknown as Duplex,
      dir,
      pending: 0,
      waiting: [],
      deferredAcks: [],
      opened,
    };
    conn.stream = new Duplex({
      read: () => {
        for (const bytes of conn.deferredAcks.splice(0)) {
          void this.send({ v: 1, s: 'port', t: 'ack', id, bytes });
        }
      },
      write: (chunk: Buffer, _encoding, callback) => {
        void (async () => {
          if (!conn.opened)
            await new Promise<void>((resolve, reject) => {
              conn.stream.once('connect', resolve);
              conn.stream.once('error', reject);
            });
          for (let offset = 0; offset < chunk.length; offset += MAX_VM_PORT_DATA_BYTES) {
            const piece = chunk.subarray(offset, offset + MAX_VM_PORT_DATA_BYTES);
            while (conn.pending + piece.length > MAX_VM_PORT_WINDOW_BYTES) {
              await new Promise<void>((resolve) => conn.waiting.push(resolve));
              if (!this.connections.has(id)) throw new Error('closed');
            }
            conn.pending += piece.length;
            await this.send({ v: 1, s: 'port', t: 'data', id, b64: piece.toString('base64') });
          }
        })().then(
          () => {
            callback();
          },
          (error: unknown) => {
            callback(error as Error);
          },
        );
      },
      final: (callback) => {
        void this.send({ v: 1, s: 'port', t: 'close', id, reason: 'eof' }).finally(() => {
          this.remove(id);
          callback();
        });
      },
      destroy: (error, callback) => {
        if (this.connections.has(id)) {
          void this.send({ v: 1, s: 'port', t: 'close', id, reason: 'error' });
          this.remove(id);
        }
        callback(error);
      },
    });
    this.connections.set(id, conn);
    return conn;
  }

  private async receive(frame: VmPortFrame): Promise<void> {
    if (frame.t === 'allow') return; // host is the authority for allowed guest ports
    if (frame.t === 'open') {
      if (frame.dir !== 'to-host') {
        await this.send({
          v: 1,
          s: 'port',
          t: 'open-ack',
          id: frame.id,
          ok: false,
          reason: 'not-allowed',
        });
        return;
      }
      const handler = this.handlers.get(frame.target);
      if (
        !handler ||
        this.count('to-host') >= MAX_VM_PORT_CONNECTIONS ||
        this.connections.has(frame.id)
      ) {
        await this.send({
          v: 1,
          s: 'port',
          t: 'open-ack',
          id: frame.id,
          ok: false,
          reason: handler ? 'limit' : 'unavailable',
        });
        return;
      }
      const conn = this.create(frame.id, 'to-host', true);
      await this.send({ v: 1, s: 'port', t: 'open-ack', id: frame.id, ok: true });
      handler(conn.stream);
      return;
    }
    const conn = this.connections.get(frame.id);
    if (!conn) {
      this.log(`unknown port connection: ${frame.id}`);
      return;
    }
    if (frame.t === 'open-ack') {
      if (frame.ok) {
        conn.opened = true;
        conn.stream.emit('connect');
      } else {
        conn.stream.emit('error', new Error(frame.reason));
        this.remove(frame.id);
      }
    } else if (frame.t === 'data') {
      const bytes = Buffer.from(frame.b64, 'base64');
      if (conn.stream.push(bytes))
        await this.send({ v: 1, s: 'port', t: 'ack', id: frame.id, bytes: bytes.length });
      else conn.deferredAcks.push(bytes.length);
    } else if (frame.t === 'close') {
      this.remove(frame.id);
    } else {
      if (frame.bytes > conn.pending) {
        await this.channel.close();
        return;
      }
      conn.pending -= frame.bytes;
      for (const wake of conn.waiting.splice(0)) wake();
    }
  }

  close(): void {
    if (this.detached) return;
    this.detached = true;
    this.unsubscribe();
    for (const id of this.connections.keys()) this.remove(id);
  }
}
