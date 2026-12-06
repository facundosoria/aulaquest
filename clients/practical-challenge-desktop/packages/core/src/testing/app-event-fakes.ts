/**
 * A sink that records what it was handed, for the unit tests of the setup and the headless demo. It
 * can answer `queued` (a transport that is not ready) or reject (a sink that is broken). Not part of
 * the production build.
 */
import type { AppEvent, AppEventReceipt, AppEventSink } from '../ports/app-event-sink';

export interface RecordingAppEventSink extends AppEventSink {
  /** Every event accepted, oldest first. */
  readonly events: AppEvent[];
  /** What `append` answers. Default `handed`. */
  receipt: AppEventReceipt;
  /** Makes `append` reject, like a sink that cannot even queue. */
  failing: boolean;
  /** Makes `append` never answer, like a transport that hangs. */
  hanging: boolean;
  /** Accepted events of one type. */
  ofType<T extends AppEvent['type']>(type: T): Extract<AppEvent, { type: T }>[];
}

export function createRecordingAppEventSink(): RecordingAppEventSink {
  const sink: RecordingAppEventSink = {
    events: [],
    receipt: 'handed',
    failing: false,
    hanging: false,
    append(event) {
      if (sink.hanging) return new Promise<AppEventReceipt>(() => undefined);
      if (sink.failing) return Promise.reject(new Error('the sink is broken'));
      sink.events.push(event);
      return Promise.resolve(sink.receipt);
    },
    ofType<T extends AppEvent['type']>(type: T) {
      return sink.events.filter(
        (event): event is Extract<AppEvent, { type: T }> => event.type === type,
      );
    },
  };
  return sink;
}
