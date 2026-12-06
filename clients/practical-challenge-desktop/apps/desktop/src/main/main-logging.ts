import {
  createLogger,
  fanOutSink,
  parseLogLevel,
  type LogSink,
  type Logger,
  type Schedule,
} from '@tpi/core';
import { createConsoleLogSink } from './adapters/console-log';
import { createFileLogSink, type FileLogSink, type LogFs } from './adapters/file-log';

export interface MainLoggingOptions {
  /** `userData/logs`. */
  readonly dir: string;
  readonly fs: LogFs;
  readonly now: () => number;
  readonly schedule: Schedule;
  /** An unpackaged development run: records are also printed to the console. */
  readonly development: boolean;
  /**
   * A container flavour: records are also printed (already redacted) because the container's stdout is
   * what `docker logs` shows, and the log file may sit on tmpfs. The level stays `info`.
   */
  readonly containerConsole?: boolean;
  readonly console: Pick<Console, 'debug' | 'info' | 'warn' | 'error'>;
  /** Only read in development (`TPI_LOG_LEVEL`): a packaged build is always `info`. */
  readonly env: Readonly<Record<string, string | undefined>>;
}

export interface MainLogging {
  readonly log: Logger;
  readonly file: FileLogSink;
}

/**
 * The logger of the main process (DSK-025): redacted JSON lines in the rotating file, plus the console
 * in development and in a container flavour. A packaged build writes no console output and does not read the environment.
 */
export function createMainLogging(options: MainLoggingOptions): MainLogging {
  const file = createFileLogSink({
    dir: options.dir,
    fs: options.fs,
    schedule: options.schedule,
  });
  const sinks: LogSink[] = [file];
  if (options.development || options.containerConsole === true)
    sinks.push(createConsoleLogSink(options.console));
  const log = createLogger({
    sink: fanOutSink(...sinks),
    now: options.now,
    level: options.development ? parseLogLevel(options.env['TPI_LOG_LEVEL'], 'info') : 'info',
    component: 'app',
  });
  return { log, file };
}
