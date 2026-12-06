import { createQueuedAppEventSink, withAppEventLogging, type AppEventSink } from '@tpi/core';

export function createDesktopAppEventSink(log: {
  info(line: string): void;
  warn(line: string): void;
}): AppEventSink {
  const queue = createQueuedAppEventSink({
    onDrop: () => {
      log.warn('[events] Event queue is full; the oldest pending event was dropped.');
    },
  });
  return withAppEventLogging(queue, (line) => {
    log.info(`[events] ${line}`);
  });
}
