import type { RequirementsReport } from '@tpi/core';

export interface RequirementsGate {
  /** Records the report of a checks run, replacing the previous one. */
  record(report: RequirementsReport): void;
  /** Throws when the last checks run did not pass (or never ran). */
  assertPassed(): void;
  /** Whether the last checks run passed (false before any run). The setup gate reads this. */
  isPassed(): boolean;
  /** The last report (for the diagnostics bundle); undefined before any run. */
  report(): RequirementsReport | undefined;
}

/**
 * DSK-002 gate at the main process: the IDE cannot start until the last requirement checks run
 * passed. The renderer disables the button, but the main process must not trust that.
 */
export function createRequirementsGate(): RequirementsGate {
  let report: RequirementsReport | undefined;

  return {
    record(next) {
      report = next;
    },
    isPassed: () => report?.passed === true,
    report: () => report,
    assertPassed() {
      if (report === undefined) {
        throw new Error('Run the requirement checks before starting the IDE.');
      }
      if (!report.passed) {
        throw new Error(
          'The requirement checks did not pass. Fix the reported problems and run them again.',
        );
      }
    },
  };
}
