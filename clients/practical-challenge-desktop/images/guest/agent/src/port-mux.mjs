import { randomUUID } from 'node:crypto';
import { connect } from 'node:net';
import { Duplex } from 'node:stream';

const MAX_DATA = 256 * 1024;
const WINDOW = 1024 * 1024;
const MAX_CONNECTIONS = 32;
const validId = (id) => typeof id === 'string' && id.length > 0 && id.length <= 128;
const validPort = (port) => Number.isInteger(port) && port >= 1024 && port <= 65535;
const validData = (b64) =>
  typeof b64 === 'string' &&
  /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(b64) &&
  b64.length > 0 &&
  Buffer.from(b64, 'base64').length <= MAX_DATA;

export function createPortMux(send, { connectTcp = connect, log = () => {} } = {}) {
  const allowed = new Set();
  const connections = new Map();
  const count = (dir) => [...connections.values()].filter((item) => item.dir === dir).length;
  const remove = (id) => {
    const item = connections.get(id);
    if (!item) return;
    connections.delete(id);
    for (const wake of item.waiting) wake();
    item.stream.push(null);
    item.tcp?.destroy();
  };
  const create = (id, dir, opened) => {
    const item = {
      dir,
      opened,
      pending: 0,
      waiting: [],
      deferredAcks: [],
      stream: undefined,
      tcp: undefined,
    };
    item.stream = new Duplex({
      read() {
        for (const bytes of item.deferredAcks.splice(0)) {
          void send({ v: 1, s: 'port', t: 'ack', id, bytes });
        }
      },
      write(chunk, _encoding, callback) {
        void (async () => {
          if (!item.opened)
            await new Promise((resolve, reject) => {
              item.stream.once('connect', resolve);
              item.stream.once('error', reject);
            });
          for (let offset = 0; offset < chunk.length; offset += MAX_DATA) {
            const part = chunk.subarray(offset, offset + MAX_DATA);
            while (item.pending + part.length > WINDOW) {
              await new Promise((resolve) => item.waiting.push(resolve));
              if (!connections.has(id)) throw new Error('closed');
            }
            item.pending += part.length;
            await send({ v: 1, s: 'port', t: 'data', id, b64: part.toString('base64') });
          }
        })().then(() => callback(), callback);
      },
      final(callback) {
        void Promise.resolve(send({ v: 1, s: 'port', t: 'close', id, reason: 'eof' })).finally(
          () => {
            remove(id);
            callback();
          },
        );
      },
      destroy(error, callback) {
        if (connections.has(id)) {
          void send({ v: 1, s: 'port', t: 'close', id, reason: 'error' });
          remove(id);
        }
        callback(error);
      },
    });
    connections.set(id, item);
    return item;
  };
  return {
    async openToHost(target = 'egress') {
      if (target !== 'egress') throw new Error('unavailable');
      if (count('to-host') >= MAX_CONNECTIONS) throw new Error('limit');
      const id = randomUUID();
      const item = create(id, 'to-host', false);
      const opened = new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          remove(id);
          reject(new Error('unavailable'));
        }, 30_000);
        item.stream.once('connect', () => {
          clearTimeout(timer);
          resolve(item.stream);
        });
        item.stream.once('error', (error) => {
          clearTimeout(timer);
          reject(error);
        });
      });
      try {
        await send({ v: 1, s: 'port', t: 'open', id, dir: 'to-host', target });
      } catch (error) {
        remove(id);
        throw error;
      }
      return opened;
    },
    async receive(frame) {
      const { t, id } = frame;
      if (!validId(id)) throw new Error('invalid-port-frame');
      if (t === 'allow') {
        if (!Array.isArray(frame.ports) || frame.ports.length > 8 || !frame.ports.every(validPort))
          throw new Error('invalid-port-frame');
        allowed.clear();
        for (const port of frame.ports) allowed.add(port);
        return;
      }
      if (t === 'open') {
        if (frame.dir !== 'to-guest' || !validPort(frame.port))
          throw new Error('invalid-port-frame');
        if (
          !allowed.has(frame.port) ||
          count('to-guest') >= MAX_CONNECTIONS ||
          connections.has(id)
        ) {
          await send({
            v: 1,
            s: 'port',
            t: 'open-ack',
            id,
            ok: false,
            reason: !allowed.has(frame.port) ? 'not-allowed' : 'limit',
          });
          return;
        }
        const item = create(id, 'to-guest', true);
        const tcp = connectTcp({ host: '127.0.0.1', port: frame.port });
        item.tcp = tcp;
        tcp.once('connect', () => {
          void send({ v: 1, s: 'port', t: 'open-ack', id, ok: true });
          item.stream.pipe(tcp).pipe(item.stream);
        });
        tcp.once('error', () => {
          void send({ v: 1, s: 'port', t: 'open-ack', id, ok: false, reason: 'refused' });
          remove(id);
        });
        tcp.once('close', () => {
          if (connections.has(id)) item.stream.end();
        });
        return;
      }
      const item = connections.get(id);
      if (!item) {
        log(`unknown port connection: ${id}`);
        return;
      }
      if (t === 'open-ack') {
        if (frame.ok === true) {
          item.opened = true;
          item.stream.emit('connect');
        } else if (
          frame.ok === false &&
          ['not-allowed', 'refused', 'limit', 'unavailable'].includes(frame.reason)
        ) {
          item.stream.emit('error', new Error(frame.reason));
          remove(id);
        } else throw new Error('invalid-port-frame');
      } else if (t === 'data') {
        if (!validData(frame.b64)) throw new Error('invalid-port-frame');
        const data = Buffer.from(frame.b64, 'base64');
        if (item.stream.push(data))
          await send({ v: 1, s: 'port', t: 'ack', id, bytes: data.length });
        else item.deferredAcks.push(data.length);
      } else if (t === 'ack') {
        if (!Number.isInteger(frame.bytes) || frame.bytes < 1 || frame.bytes > item.pending)
          throw new Error('invalid-port-frame');
        item.pending -= frame.bytes;
        for (const wake of item.waiting.splice(0)) wake();
      } else if (t === 'close') remove(id);
      else throw new Error('invalid-port-frame');
    },
    allowedPorts() {
      return [...allowed];
    },
    close() {
      for (const id of connections.keys()) remove(id);
    },
  };
}
