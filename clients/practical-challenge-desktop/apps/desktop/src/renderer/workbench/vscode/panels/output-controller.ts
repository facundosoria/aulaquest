import type { WorkbenchTransport } from '../workbench-transport';

const ANSI_ESCAPE = new RegExp(`${String.fromCharCode(27)}\\[[0-?]*[ -/]*[@-~]`, 'g');
const DEFAULT_OUTPUT_LIMIT = 50_000;

/** Converts bounded guest output to plain text for textContent rendering. */
function safeOutput(
  value: unknown,
  limit = DEFAULT_OUTPUT_LIMIT,
): { readonly text: string; readonly truncated: boolean } {
  const raw =
    typeof value === 'string'
      ? value
      : typeof value === 'number' || typeof value === 'boolean'
        ? String(value)
        : JSON.stringify(value ?? '') || '';
  const text = raw.replace(ANSI_ESCAPE, '');
  return text.length > limit
    ? { text: text.slice(0, limit), truncated: true }
    : { text, truncated: false };
}

export interface RunOutputEvent {
  readonly s: 'runner';
  readonly t: 'run-output';
  readonly runId: string;
  readonly stream: 'stdout' | 'stderr';
  readonly data: string;
}

export interface RunDoneEvent {
  readonly s: 'runner';
  readonly t: 'run-done';
  readonly runId: string;
  readonly kind: 'BUILD' | 'TEST';
  readonly exitCode: number | null;
  readonly terminatedBy: 'EXIT' | 'SIGNAL';
  readonly durationMs: number;
}

export type RunnerSubscriptionEvent =
  RunOutputEvent | RunDoneEvent | { readonly [key: string]: unknown };

export interface OutputControllerOptions {
  readonly transport: WorkbenchTransport;
  readonly maxBufferLines?: number;
  readonly onUpdate?: (content: string) => void;
  readonly onRunCompleted?: (event: RunDoneEvent) => void;
}

export class VscodeOutputController {
  private buffer: string = '';
  private activeRunId: string | null = null;
  private readonly maxBufferLines: number;
  private unsubscribe: (() => void) | null = null;

  constructor(private readonly options: OutputControllerOptions) {
    this.maxBufferLines = options.maxBufferLines ?? 5000;
  }

  public start(): void {
    if (this.unsubscribe) return;

    this.unsubscribe = this.options.transport.onOutput((event: unknown) => {
      this.handleOutputEvent(event);
    });
  }

  public stop(): void {
    if (this.unsubscribe) {
      this.unsubscribe();
      this.unsubscribe = null;
    }
  }

  public clear(): void {
    this.buffer = '';
    this.options.onUpdate?.('');
  }

  public getOutput(): string {
    return this.buffer;
  }

  public getSafeOutput(): { readonly text: string; readonly truncated: boolean } {
    return safeOutput(this.buffer);
  }

  public handleOutputEvent(event: unknown): void {
    if (typeof event !== 'object' || event === null) return;
    const ev = event as { readonly t?: unknown };

    if (ev.t === 'run-output') {
      const outputEv = event as RunOutputEvent;
      this.activeRunId = outputEv.runId;
      const text = typeof outputEv.data === 'string' ? outputEv.data : '';
      this.append(text);
    } else if (ev.t === 'run-done') {
      const doneEv = event as RunDoneEvent;
      const statusText = `\n[Process completed with exit code ${doneEv.exitCode ?? 'unknown'} in ${doneEv.durationMs}ms]\n`;
      this.append(statusText);
      this.options.onRunCompleted?.(doneEv);
      if (this.activeRunId === doneEv.runId) {
        this.activeRunId = null;
      }
    }
  }

  public append(text: string): void {
    this.buffer += safeOutput(text, Number.MAX_SAFE_INTEGER).text;
    // Trim to max lines if buffer exceeds limit
    const lines = this.buffer.split('\n');
    if (lines.length > this.maxBufferLines) {
      this.buffer = lines.slice(lines.length - this.maxBufferLines).join('\n');
    }
    this.options.onUpdate?.(this.buffer);
  }
}
