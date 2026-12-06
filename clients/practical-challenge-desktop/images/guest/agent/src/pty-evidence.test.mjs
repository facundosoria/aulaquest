import { describe, expect, it } from 'vitest';
import { PTY_CHUNK_BYTES, PTY_OUTPUT_BYTES, createPtyEvidenceCollector } from './pty-evidence.mjs';

describe('pty-evidence', () => {
  it('instantiates collector with defaults', () => {
    const collector = createPtyEvidenceCollector();
    expect(collector).toBeDefined();
    expect(typeof collector.emitPtyCommand).toBe('function');
    expect(typeof collector.createOutputSink).toBe('function');
  });

  it('uses the golden PTY payload shape for an accepted canonical command', async () => {
    const frames = [];
    const collector = createPtyEvidenceCollector({
      capture: async (frame) => {
        frames.push(frame);
        return frame.t === 'pty-command' ? 'd9428888-122b-4a3b-8b5a-55b1e3f6a301' : undefined;
      },
    });
    const commandEventId = await collector.emitPtyCommand('tpi-run build');
    const output = collector.createOutputSink(commandEventId);
    await output.write('[INFO] BUILD SUCCESS\n');
    await output.finish();

    expect(frames[0]).toMatchObject({ t: 'pty-command', command: 'tpi-run build', cwd: '.' });
    expect(frames[0].startedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);
    expect(frames[1]).toMatchObject({
      t: 'pty-output',
      commandEventId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a301',
      chunk: '[INFO] BUILD SUCCESS\n',
      truncated: false,
      final: true,
    });
  });

  it('bounds output at 256 KiB in chunks no larger than 16 KiB', async () => {
    const frames = [];
    const collector = createPtyEvidenceCollector({
      capture: async (frame) => {
        frames.push(frame);
        return frame.t === 'pty-command' ? 'd9428888-122b-4a3b-8b5a-55b1e3f6a301' : undefined;
      },
    });
    const sink = collector.createOutputSink(await collector.emitPtyCommand('tpi-run build'));
    await sink.write('a'.repeat(PTY_OUTPUT_BYTES + 1));
    await sink.finish();
    const output = frames.filter((frame) => frame.t === 'pty-output');

    expect(output.every((frame) => Buffer.byteLength(frame.chunk, 'utf8') <= PTY_CHUNK_BYTES)).toBe(
      true,
    );
    expect(output.reduce((sum, frame) => sum + Buffer.byteLength(frame.chunk, 'utf8'), 0)).toBe(
      PTY_OUTPUT_BYTES,
    );
    expect(output.at(-1).truncated).toBe(true);
  });
});
