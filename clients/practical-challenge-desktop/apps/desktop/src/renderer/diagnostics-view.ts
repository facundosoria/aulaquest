import type { DiagnosticsCopyResult, DiagnosticsSaveResult } from '../shared/ipc';
import { t } from './i18n';

/** Crash dumps are never part of the file (DSK-025): they can hold app memory, so they stay local. */
export const crashDumpNote = (): string => t('diag.crashNote');

export function describeCopyResult(result: DiagnosticsCopyResult): string {
  return result.kind === 'copied' ? t('diag.copied') : t('diag.copyFailed');
}

/** What the page does after a copy: web mode hands it the text; otherwise main already copied it. */
export type DiagnosticsCopyPlan =
  { readonly action: 'clipboard'; readonly text: string } | { readonly action: 'done' };

export function planDiagnosticsCopy(result: DiagnosticsCopyResult): DiagnosticsCopyPlan {
  return result.kind === 'copied' && result.text !== undefined
    ? { action: 'clipboard', text: result.text }
    : { action: 'done' };
}

/** What the page does after a save: web mode hands it the zip; otherwise main already wrote it. */
export type DiagnosticsSavePlan =
  | { readonly action: 'download'; readonly fileName: string; readonly base64: string }
  | { readonly action: 'done' };

export function planDiagnosticsSave(result: DiagnosticsSaveResult): DiagnosticsSavePlan {
  return result.kind === 'saved' && result.base64 !== undefined
    ? { action: 'download', fileName: result.fileName, base64: result.base64 }
    : { action: 'done' };
}

/** Empty when the student closed the dialog: nothing to say. */
export function describeSaveResult(result: DiagnosticsSaveResult): string {
  switch (result.kind) {
    case 'saved':
      return t('diag.saved', {
        file: result.fileName,
        kb: Math.max(1, Math.round(result.bytes / 1024)),
      });
    case 'canceled':
      return '';
    case 'failed':
      return t('diag.saveFailed');
  }
}
