import { describe, expect, it, vi } from 'vitest';
import { buildEnvDegradedEvent } from '@tpi/core';
import { createDesktopAppEventSink } from './app-event-sink';

describe('desktop app event sink', () => {
  it.each([false, true])(
    'warns safely on overflow and continues queueing (logger throws: %s)',
    async (throws) => {
      const info = vi.fn();
      const warn = vi.fn(() => {
        if (throws) throw new Error('private diagnostic');
      });
      const sink = createDesktopAppEventSink({ info, warn });
      const event = buildEnvDegradedEvent({
        component: 'DOCKER',
        reason: 'private-payload',
        detectedAtMs: 0,
      });
      for (let n = 0; n < 200; n += 1) expect(await sink.append(event)).toBe('queued');
      expect(warn).not.toHaveBeenCalled();
      expect(await sink.append(event)).toBe('queued');
      expect(warn).toHaveBeenCalledExactlyOnceWith(
        '[events] Event queue is full; the oldest pending event was dropped.',
      );
      expect(await sink.append(event)).toBe('queued');
      expect(warn).toHaveBeenCalledTimes(2);
      expect(info).toHaveBeenCalledTimes(202);
      expect(info.mock.calls[0]).toEqual([
        '[events] ENV_DEGRADED component=DOCKER reason=private-payload detectedAt=1970-01-01T00:00:00.000Z (queued)',
      ]);
    },
  );
});
