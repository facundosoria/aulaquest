/* eslint-disable @typescript-eslint/no-unnecessary-condition, @typescript-eslint/no-unnecessary-type-assertion */
import { randomUUID } from 'node:crypto';
import type { AssessmentBatch, ClientEventEnvelope } from '@tpi/contracts';

export interface RecordedCaptureEvent {
  readonly eventId: string;
  readonly sessionId: string;
  readonly seq: number;
  readonly clientTs: string;
  readonly type: string;
  readonly typeVersion: number;
  readonly payload: Record<string, unknown>;
  readonly source: 'AGENT' | 'APP' | 'IDE' | 'RUNNER';
}

export class FakeControlAgent {
  private sessionId: string = '';
  private isBootstrapped: boolean = false;
  private seqCounter: number = 0;
  private recordedEvents: RecordedCaptureEvent[] = [];
  private outbox: Array<Record<string, unknown>> = [];

  constructor(private readonly emitFrame?: (frame: Record<string, unknown>) => void) {}

  get bootstrapped(): boolean {
    return this.isBootstrapped;
  }

  get currentSessionId(): string {
    return this.sessionId;
  }

  get events(): readonly RecordedCaptureEvent[] {
    return this.recordedEvents;
  }

  handleFrame(frame: Record<string, unknown>): Record<string, unknown> | undefined {
    const t = frame['t'];
    const requestId = typeof frame['requestId'] === 'string' ? frame['requestId'] : undefined;

    switch (t) {
      case 'bootstrap': {
        this.sessionId =
          typeof frame['sessionId'] === 'string' ? frame['sessionId'] : 'fake-session';
        this.isBootstrapped = true;
        this.seqCounter = 0;
        const response = { t: 'ready', sessionId: this.sessionId };
        this.send(response);
        return response;
      }

      case 'capture': {
        const eventInput = frame['event'] as Record<string, unknown> | undefined;
        if (!eventInput || typeof eventInput['type'] !== 'string') {
          return { t: 'capture-result', requestId, ok: false };
        }
        this.seqCounter += 1;
        const eventId = randomUUID();
        const recorded: RecordedCaptureEvent = {
          eventId,
          sessionId: this.sessionId,
          seq: this.seqCounter,
          clientTs: new Date().toISOString(),
          type: eventInput['type'] as string,
          typeVersion:
            typeof eventInput['typeVersion'] === 'number' ? eventInput['typeVersion'] : 1,
          payload: (eventInput['payload'] as Record<string, unknown>) ?? {},
          source: (eventInput['source'] as 'AGENT') ?? 'AGENT',
        };
        this.recordedEvents.push(recorded);
        const response = { t: 'capture-result', requestId, ok: true, eventIds: [eventId] };
        this.send(response);
        return response;
      }

      case 'clipboard': {
        const response = { t: 'clipboard-result', requestId, ok: true };
        this.send(response);
        return response;
      }

      case 'push-attempt': {
        const response = { t: 'push-result', requestId, result: 'pushed' };
        this.send(response);
        return response;
      }

      case 'flush': {
        const response = { t: 'flush-result', requestId, ok: true };
        this.send(response);
        return response;
      }

      case 'batch-result': {
        return undefined;
      }

      case 'shutdown': {
        this.isBootstrapped = false;
        const response = { t: 'stopped', queuedEvents: 0 };
        this.send(response);
        return response;
      }

      default:
        return undefined;
    }
  }

  emitBatch(events: readonly ClientEventEnvelope[] = []): AssessmentBatch {
    const batchId = randomUUID();
    const batch: AssessmentBatch = {
      batchId,
      sessionId: this.sessionId,
      stream: 'CLIENT',
      firstSeq: events[0]?.seq ?? 1,
      lastSeq: events[events.length - 1]?.seq ?? events.length,
      events,
      prevReceiptHash: '0000000000000000000000000000000000000000000000000000000000000000',
      clientSentAt: new Date().toISOString(),
      keyId: 'fake-device-key-id',
      batchHash: '7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5',
      signature: 'MCowBQYDK2VwAyEAF23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=',
    };
    this.send({ t: 'batch', requestId: randomUUID(), batch });
    return batch;
  }

  emitStatus(): Record<string, unknown> {
    const status = {
      t: 'status',
      state: 'online',
      queuedEvents: this.recordedEvents.length,
      queuedBytes: 1024,
      capacityBytes: 1048576,
    };
    this.send(status);
    return status;
  }

  private send(frame: Record<string, unknown>): void {
    this.outbox.push(frame);
    this.emitFrame?.(frame);
  }
}
