export type AcceptanceStatus = 'passed' | 'failed' | 'blocked' | 'not_run';
export interface Evidence {
  status: AcceptanceStatus;
  evidence: string[];
}
/** `extraIds` adds scenarios beyond A01-A20 (the multi-backend M-series); they start as not run too. */
export function acceptanceReport(sessionId: string, extraIds: readonly string[] = []) {
  const ids = [
    ...Array.from({ length: 20 }, (_, i) => `A${String(i + 1).padStart(2, '0')}`),
    ...extraIds,
  ];
  return {
    schema: 'tpi.integrated-preview-probe/v1',
    sessionId,
    acceptance: Object.fromEntries(
      ids.map((id) => [id, { status: 'not_run', evidence: ['Scenario has not been executed.'] }]),
    ) as Record<string, Evidence>,
    observations: [] as unknown[],
  };
}
export function record(
  report: ReturnType<typeof acceptanceReport>,
  id: string,
  status: AcceptanceStatus,
  evidence: string,
): void {
  if (!(id in report.acceptance)) throw new Error(`Unknown acceptance: ${id}`);
  if (evidence.trim() === '') throw new Error('Evidence required');
  report.acceptance[id] = { status, evidence: [evidence] };
}
export async function withinDeadline<T>(operation: Promise<T>, ms: number): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  try {
    return await Promise.race([
      operation,
      new Promise<never>((_, reject) => {
        timer = setTimeout(() => {
          reject(new Error('Probe deadline exceeded'));
        }, ms);
      }),
    ]);
  } finally {
    clearTimeout(timer);
  }
}
