import type { AppEvent, AppEventReceipt, AppEventSink } from './ports/app-event-sink';

/**
 * Sinks for the events the app produces about the environment (DSK-015, DSK-019). Telemetry's
 * transport is owned by another teammate (desktop PR #9): these only guarantee that the setup never
 * blocks on it and never loses an event while it is not ready.
 */

export interface QueuedAppEventSink extends AppEventSink {
  /** Connects the transport and hands it everything queued so far, in order. */
  attach(target: AppEventSink): Promise<void>;
  /** Tries to hand the queue to the attached transport again (after it recovered). */
  flush(): Promise<void>;
  /** Events still waiting for a transport, oldest first. */
  pending(): readonly AppEvent[];
}

export interface QueuedAppEventSinkOptions {
  /** Most events kept while there is no transport. Default 200: the setup produces a handful. */
  readonly capacity?: number;
  /** Called with the oldest event when the queue is full and it had to be dropped. */
  readonly onDrop?: (event: AppEvent) => void;
}

/**
 * A sink with an in-memory queue. Without a transport (or while it refuses) `append` queues and
 * answers `queued`; once a transport is attached the queue is handed over in order and `append` goes
 * straight through. An event is never handed twice and a later event never overtakes a queued one.
 *
 * The queue lives in memory: a transport that must survive a crash keeps its own durable buffer.
 */
export function createQueuedAppEventSink(
  options: QueuedAppEventSinkOptions = {},
): QueuedAppEventSink {
  const capacity = Math.max(1, options.capacity ?? 200);
  const queue: AppEvent[] = [];
  let target: AppEventSink | undefined;
  let flushing: Promise<void> | undefined;

  function enqueue(event: AppEvent): void {
    queue.push(event);
    while (queue.length > capacity) {
      const dropped = queue.shift();
      if (dropped === undefined) break;
      try {
        options.onDrop?.(dropped);
      } catch {
        // Reporting a drop is best effort.
      }
    }
  }

  async function drain(): Promise<void> {
    const transport = target;
    if (transport === undefined) return;
    while (queue.length > 0) {
      const head = queue[0];
      if (head === undefined) return;
      try {
        await transport.append(head);
      } catch {
        // Still not ready: keep it (and everything behind it) for the next flush.
        return;
      }
      // The queue may have dropped its head while the transport was busy.
      if (queue[0] === head) queue.shift();
    }
  }

  function flush(): Promise<void> {
    // One flush at a time: a second caller waits for the first instead of handing the head twice.
    flushing ??= drain().finally(() => {
      flushing = undefined;
    });
    return flushing;
  }

  return {
    async append(event): Promise<AppEventReceipt> {
      const transport = target;
      if (transport !== undefined && queue.length === 0 && flushing === undefined) {
        try {
          return await transport.append(event);
        } catch {
          enqueue(event);
          return 'queued';
        }
      }
      enqueue(event);
      if (transport !== undefined) await flush();
      return 'queued';
    },
    async attach(next) {
      target = next;
      await flush();
    },
    flush,
    pending: () => [...queue],
  };
}

/**
 * One line for the developer log, built from an allow-list of fields per event type: whatever else an
 * object carries (a token that slipped into a payload, a URL) never reaches the log.
 */
export function describeAppEvent(event: AppEvent): string {
  switch (event.type) {
    case 'ENV_REPORTED': {
      const p = event.payload;
      return [
        'ENV_REPORTED',
        `appVersion=${p.appVersion}`,
        `os=${p.os}`,
        `dockerVersion=${p.dockerVersion}`,
        `ideImageDigest=${p.ideImageDigest}`,
        `ideImageOrigin=${event.annotations.ideImageOrigin}`,
        `toolchainImageDigests=[${p.toolchainImageDigests.join(',')}]`,
        `stackHash=${p.stackHash}`,
      ].join(' ');
    }
    case 'ENV_DEGRADED':
      return `ENV_DEGRADED component=${event.payload.component} reason=${event.payload.reason} detectedAt=${event.payload.detectedAt}`;
    case 'APP_QUIT':
      return `APP_QUIT during=${event.payload.during} quitAt=${event.payload.quitAt}`;
    case 'IDE_RESTARTED':
      return `IDE_RESTARTED previousStartedAt=${event.payload.previousStartedAt} restartedAt=${event.payload.restartedAt}${event.payload.reason === undefined ? '' : ` reason=${event.payload.reason}`}`;
  }
}

/** Logs each event once (with what the inner sink did with it), then behaves as the inner sink. */
export function withAppEventLogging(
  inner: AppEventSink,
  log: (line: string) => void,
): AppEventSink {
  const say = (line: string): void => {
    try {
      log(line);
    } catch {
      // Logging is best effort.
    }
  };
  return {
    async append(event) {
      try {
        const receipt = await inner.append(event);
        say(`${describeAppEvent(event)} (${receipt})`);
        return receipt;
      } catch (error) {
        // Name only: the message of an error may carry a path or a value that must not be logged.
        say(`${event.type} was not accepted (${error instanceof Error ? error.name : 'error'})`);
        throw error;
      }
    },
  };
}
