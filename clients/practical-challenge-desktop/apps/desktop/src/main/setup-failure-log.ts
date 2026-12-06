import { redactText, type SetupStepId, type StepFailure } from '@tpi/core';

/** Strip header-bearing lines before applying the shared secret and URL redactor. */
export function setupFailureFields(
  step: SetupStepId,
  failure: StepFailure,
): Record<string, string> {
  const detail = failure.detail
    ?.replace(/\bheaders?["']?\s*[:=][^\n]*/gi, '[headers removed]')
    .replace(/\b(?:authorization|cookie|x-[\w-]+)["']?\s*:[^\n]*/gi, '[header removed]');
  return {
    step,
    reason: failure.reason,
    ...(detail === undefined ? {} : { detail: redactText(detail).slice(0, 500) }),
  };
}
