// View model of step 1 ("Tu equipo"): pure, so the grouping of the report (what is wrong, what is
// fine, what does not apply) and the Docker-still-starting case are unit tested. The renderer only
// turns the result into DOM nodes.
import type { RequirementCheck, RequirementCheckId, RequirementsReport } from '@tpi/core';
import { t, type MessageKey } from './i18n';

/** The student-facing name of a requirement check. */
export function checkTitle(id: RequirementCheckId): string {
  return t(`check.${id}` satisfies MessageKey);
}

/** The title of a FAILED check's card: it names the problem ("Docker no está corriendo"). */
export function checkProblemTitle(id: RequirementCheckId): string {
  return t(`check.problem.${id}` satisfies MessageKey);
}

/** The accessible label of a check status. */
export function checkStatusLabel(status: RequirementCheck['status']): string {
  return t(`checks.status.${status}` satisfies MessageKey);
}

/**
 * Splits a remediation written as one paragraph into the problem (its first sentence) and the
 * steps that follow. A single sentence is only the problem: it is not made up into a list. The
 * text is the core's own; nothing is added or reworded here.
 */
export function splitRemediation(text: string): { problem: string; steps: readonly string[] } {
  const sentences = text
    .trim()
    .split(/(?<=[.!?])\s+(?=[A-ZÁÉÍÓÚÑ¿¡"“])/)
    .map((sentence) => sentence.trim())
    .filter((sentence) => sentence !== '');
  const [problem, ...steps] = sentences;
  if (problem === undefined) return { problem: '', steps: [] };
  return { problem, steps };
}

/** One thing to fix: the problem as a title, its first sentence, and the ordered steps. */
export interface FixItem {
  readonly id: RequirementCheckId;
  readonly title: string;
  readonly problem: string;
  readonly steps: readonly string[];
  /** The observed value or raw cause (`4.0 GB`, `OS type: windows`), for support. */
  readonly detail?: string;
}

export interface CheckRow {
  readonly id: RequirementCheckId;
  readonly title: string;
  readonly status: RequirementCheck['status'];
  readonly statusLabel: string;
  readonly detail?: string;
}

export type ChecksCard =
  /** The report is in and everything passed (or does not apply). */
  | {
      readonly kind: 'ok';
      readonly passedCount: number;
      readonly notApplicableCount: number;
      /** Every check that ran, without the ones that do not apply. */
      readonly rows: readonly CheckRow[];
    }
  /**
   * Nothing failed but the gate is closed: the engine answered `ping` and not `docker info` in time
   * (the core reports those checks as `skipped`, never as `fail`). The old screen said "0
   * requirements not met" with Continue disabled.
   */
  | { readonly kind: 'starting' }
  /** At least one check failed: only those, each with its steps, and the rest apart. */
  | {
      readonly kind: 'failed';
      readonly fixes: readonly FixItem[];
      /** Correct, skipped or not applicable. */
      readonly restCount: number;
      readonly rows: readonly CheckRow[];
    };

function rowOf(check: RequirementCheck): CheckRow {
  return {
    id: check.id,
    title: checkTitle(check.id),
    status: check.status,
    statusLabel: checkStatusLabel(check.status),
    ...(check.detail === undefined || check.detail === '' ? {} : { detail: check.detail }),
  };
}

function fixOf(check: RequirementCheck): FixItem {
  const { problem, steps } = splitRemediation(check.remediation ?? '');
  return {
    id: check.id,
    title: checkProblemTitle(check.id),
    problem,
    steps,
    ...(check.detail === undefined || check.detail === '' ? {} : { detail: check.detail }),
  };
}

/** Whether the report is closed without any failure: Docker is still starting. */
export function isEngineStarting(report: RequirementsReport): boolean {
  return !report.passed && !report.checks.some((check) => check.status === 'fail');
}

export function describeChecks(report: RequirementsReport): ChecksCard {
  const failed = report.checks.filter((check) => check.status === 'fail');
  if (failed.length > 0) {
    const rest = report.checks.filter((check) => check.status !== 'fail');
    return {
      kind: 'failed',
      fixes: failed.map(fixOf),
      restCount: rest.length,
      rows: rest.filter((check) => check.status !== 'not-applicable').map(rowOf),
    };
  }
  if (isEngineStarting(report)) return { kind: 'starting' };
  const applicable = report.checks.filter((check) => check.status !== 'not-applicable');
  return {
    kind: 'ok',
    passedCount: report.checks.filter((check) => check.status === 'pass' || check.status === 'warn')
      .length,
    notApplicableCount: report.checks.length - applicable.length,
    rows: applicable.map(rowOf),
  };
}
