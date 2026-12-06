import { createServer } from 'node:net';
import { describe, expect, it } from 'vitest';
import { GitControlChannel } from './git-control-channel';

const frame = (kind: number, id: number, payload = Buffer.alloc(0)): Buffer => {
  const result = Buffer.alloc(9 + payload.length);
  result[0] = kind;
  result.writeUInt32BE(id, 1);
  result.writeUInt32BE(payload.length, 5);
  payload.copy(result, 9);
  return result;
};

describe('Git control channel', () => {
  it('sends an internal submit-trigger command over the protected control stream', () => {
    const sent: Buffer[] = [];
    const process = {
      write(chunk: Uint8Array) {
        sent.push(Buffer.from(chunk));
        return true;
      },
      onDrain() {},
      endInput() {},
      stop() {},
      done: new Promise<{ exitCode: number | null }>(() => undefined),
    };
    const channel = new GitControlChannel(process, 43125);

    channel.setNextPushTrigger('SUBMIT', 'f'.repeat(36));

    expect(sent).toHaveLength(1);
    expect(sent[0]?.[0]).toBe(11);
    expect(JSON.parse(sent[0]?.subarray(9).toString('utf8') ?? '')).toEqual({
      trigger: 'SUBMIT',
      requestId: 'f'.repeat(36),
    });
    channel.close();
  });

  it('sends the app-owned claim only with a deadline arm', () => {
    const sent: Buffer[] = [];
    const process = {
      write(chunk: Uint8Array) {
        sent.push(Buffer.from(chunk));
        return true;
      },
      onDrain() {},
      endInput() {},
      stop() {},
      done: new Promise<{ exitCode: number | null }>(() => undefined),
    };
    const channel = new GitControlChannel(process, 43125);
    const uploadId = '0f8fad5b-d9cb-469f-a165-70867728950e';

    channel.setNextPushTrigger('DEADLINE', 'f'.repeat(36), uploadId);

    expect(JSON.parse(sent[0]?.subarray(9).toString('utf8') ?? '')).toEqual({
      trigger: 'DEADLINE',
      requestId: 'f'.repeat(36),
      deadlineUploadId: uploadId,
    });
    channel.close();
  });

  it.each([
    ['a deadline arm without a claim', 'DEADLINE', undefined],
    ['a claim without a deadline arm', 'SUBMIT', '0f8fad5b-d9cb-469f-a165-70867728950e'],
    ['a claim that is not a uuid', 'DEADLINE', 'grant-1'],
  ] as const)('refuses %s instead of killing the relay', (_name, trigger, uploadId) => {
    const sent: Buffer[] = [];
    const process = {
      write(chunk: Uint8Array) {
        sent.push(Buffer.from(chunk));
        return true;
      },
      onDrain() {},
      endInput() {},
      stop() {},
      done: new Promise<{ exitCode: number | null }>(() => undefined),
    };
    const channel = new GitControlChannel(process, 43125);

    expect(() => {
      channel.setNextPushTrigger(trigger, 'f'.repeat(36), uploadId);
    }).toThrow();
    expect(sent).toHaveLength(0);
    channel.close();
  });

  it('forwards binary Git bytes exactly over the bounded multiplexed attachment', async () => {
    const backend = createServer((socket) => socket.on('data', (bytes) => socket.write(bytes)));
    await new Promise<void>((resolve) => backend.listen(0, '127.0.0.1', resolve));
    const port = (backend.address() as { port: number }).port;
    const sent: Buffer[] = [];
    const process = {
      write(chunk: Uint8Array) {
        sent.push(Buffer.from(chunk));
        return true;
      },
      onDrain() {},
      endInput() {},
      stop() {},
      done: new Promise<{ exitCode: number | null }>(() => undefined),
    };
    const channel = new GitControlChannel(process, port);
    const request = Buffer.from([0, 1, 2, 0, 255, 128, 10, 13]);
    channel.onBytes(frame(1, 7));
    channel.onBytes(frame(2, 7, request));
    const endAt = Date.now() + 5000;
    while (Date.now() < endAt) {
      const output = Buffer.concat(sent);
      if (output.length > 0) {
        let at = 0;
        while (at + 9 <= output.length) {
          const size = output.readUInt32BE(at + 5);
          if (at + 9 + size > output.length) break;
          if (output[at] === 2) {
            expect(output.subarray(at + 9, at + 9 + size)).toEqual(request);
            channel.close();
            await new Promise<void>((resolve) => {
              backend.close(() => {
                resolve();
              });
            });
            return;
          }
          at += 9 + size;
        }
      }
      await new Promise<void>((resolve) => setTimeout(resolve, 10));
    }
    channel.close();
    await new Promise<void>((resolve) => {
      backend.close(() => {
        resolve();
      });
    });
    throw new Error('control bytes did not reach local relay');
  }, 7000);
});
