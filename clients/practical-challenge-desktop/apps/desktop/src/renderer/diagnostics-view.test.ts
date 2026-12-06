import { describe, expect, it } from 'vitest';
import {
  crashDumpNote,
  describeCopyResult,
  describeSaveResult,
  planDiagnosticsCopy,
  planDiagnosticsSave,
} from './diagnostics-view';

describe('planDiagnosticsCopy', () => {
  it('asks the renderer to copy when the result carries the text (web mode)', () => {
    expect(planDiagnosticsCopy({ kind: 'copied', text: 'summary' })).toEqual({
      action: 'clipboard',
      text: 'summary',
    });
  });

  it('is done when main already copied (no text) or the copy failed', () => {
    expect(planDiagnosticsCopy({ kind: 'copied' })).toEqual({ action: 'done' });
    expect(planDiagnosticsCopy({ kind: 'failed' })).toEqual({ action: 'done' });
  });
});

describe('planDiagnosticsSave', () => {
  it('asks the renderer to download when the result carries the base64 (web mode)', () => {
    expect(
      planDiagnosticsSave({ kind: 'saved', fileName: 'out.zip', bytes: 3, base64: 'AAEC' }),
    ).toEqual({ action: 'download', fileName: 'out.zip', base64: 'AAEC' });
  });

  it('is done when main already wrote the file, or on cancel and failure', () => {
    expect(planDiagnosticsSave({ kind: 'saved', fileName: 'out.zip', bytes: 3 })).toEqual({
      action: 'done',
    });
    expect(planDiagnosticsSave({ kind: 'canceled' })).toEqual({ action: 'done' });
    expect(planDiagnosticsSave({ kind: 'failed' })).toEqual({ action: 'done' });
  });
});

describe('diagnostics view texts', () => {
  it('confirms a copy and explains a failure', () => {
    expect(describeCopyResult({ kind: 'copied' })).toMatch(/Copiamos/);
    expect(describeCopyResult({ kind: 'failed' })).toMatch(/No pudimos/);
  });

  it('names the saved file without any path', () => {
    const text = describeSaveResult({ kind: 'saved', fileName: 'out.zip', bytes: 2048 });
    expect(text).toContain('out.zip');
    expect(text).toContain('2 KB');
    expect(describeSaveResult({ kind: 'canceled' })).toBe('');
    expect(describeSaveResult({ kind: 'failed' })).toMatch(/No pudimos/);
  });

  it('says crash reports are never in the file and stay on this computer', () => {
    expect(crashDumpNote()).toMatch(/nunca/i);
    expect(crashDumpNote()).toMatch(/esta computadora/i);
    expect(crashDumpNote()).toMatch(/memoria/i);
  });
});
