import type { LogSink } from '@tpi/core';

type ConsoleTarget = Pick<Console, 'debug' | 'info' | 'warn' | 'error'>;

/** The development console: `[component] message {fields}` on the console method of the level. */
export function createConsoleLogSink(target: ConsoleTarget): LogSink {
  return {
    write(record) {
      const fields = record.fields === undefined ? '' : ` ${JSON.stringify(record.fields)}`;
      target[record.level](`[${record.component}] ${record.message}${fields}`);
    },
  };
}
