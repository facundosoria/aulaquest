import { describe, expect, it } from 'vitest';

import { helpManualFileKind, toHelpManual, validateHelpManualFile } from './help-manuals.models';

describe('toHelpManual', () => {
  it('adapts the backend answer: prefixed version and nested file', () => {
    expect(
      toHelpManual({
        id: 'm1',
        audience: 'STUDENT',
        version: 2,
        status: 'ACTIVE',
        fileName: 'manual.pdf',
        fileSizeBytes: 2048,
      }),
    ).toEqual({
      id: 'm1',
      audience: 'STUDENT',
      version: 'v2',
      status: 'ACTIVE',
      file: { name: 'manual.pdf', size: 2048 },
      failureReason: null,
      sourceFormat: 'PDF',
      report: null,
      activatedAt: null,
    });
  });

  it('adapts a Markdown manual with its report and the activation date', () => {
    const manual = toHelpManual({
      id: 'm3',
      audience: 'STUDENT',
      version: 3,
      status: 'ACTIVE',
      fileName: 'manual.zip',
      fileSizeBytes: 4096,
      sourceFormat: 'MARKDOWN',
      activatedAt: '2026-11-13T15:04:05Z',
      createdAt: '2026-11-13T15:00:00Z',
      report: {
        publishedFeatures: 49,
        skippedFeatures: 1,
        imageCount: 9,
        warningCount: 0,
        entries: [
          {
            severity: 'SKIPPED',
            code: 'FEATURE_WITHOUT_BLOCKS',
            featureNumber: '1.1',
            featureTitle: 'Titulo',
            message: 'Motivo',
            line: 9,
          },
          { severity: 'SKIPPED', code: 'FEATURE_NUMBER_INVALID', message: 'Sin numero' },
        ],
      },
    });
    expect(manual.sourceFormat).toBe('MARKDOWN');
    expect(manual.activatedAt).toBe('2026-11-13T15:04:05Z');
    expect(manual.report?.publishedFeatures).toBe(49);
    expect(manual.report?.entries[0]).toEqual({
      severity: 'SKIPPED',
      code: 'FEATURE_WITHOUT_BLOCKS',
      featureNumber: '1.1',
      featureTitle: 'Titulo',
      message: 'Motivo',
      line: 9,
    });
    expect(manual.report?.entries[1].featureNumber).toBeNull();
    expect(manual.report?.entries[1].line).toBeNull();
  });

  it('falls back to the upload date when the backend sends no activation date', () => {
    const manual = toHelpManual({
      id: 'm4',
      audience: 'ADMIN',
      version: 1,
      status: 'ACTIVE',
      fileName: 'a.pdf',
      fileSizeBytes: 1,
      createdAt: '2026-11-01T10:00:00Z',
    });
    expect(manual.activatedAt).toBe('2026-11-01T10:00:00Z');
  });

  it('keeps the failure reason and tolerates an empty name', () => {
    const manual = toHelpManual({
      id: 'm2',
      audience: 'ADMIN',
      version: 1,
      status: 'FAILED',
      fileName: '',
      fileSizeBytes: 0,
      failureReason: 'Estructura inválida',
    });
    expect(manual.file).toBeNull();
    expect(manual.failureReason).toBe('Estructura inválida');
  });
});

describe('validateHelpManualFile', () => {
  const pdf = (name: string, content: string, type = 'application/pdf'): File =>
    new File([content], name, { type });

  it('accepts a non-empty .pdf', () => {
    expect(validateHelpManualFile(pdf('manual.PDF', '%PDF'))).toEqual({ ok: true });
  });

  it('refuses a name that is not .pdf even when the media type says pdf', () => {
    expect(validateHelpManualFile(pdf('manual.exe', '%PDF'))).toEqual({
      ok: false,
      reason: 'type',
    });
  });

  it('refuses an empty file', () => {
    expect(validateHelpManualFile(pdf('manual.pdf', ''))).toEqual({ ok: false, reason: 'empty' });
  });

  it('refuses a file over the size limit', () => {
    const big = pdf('manual.pdf', '%PDF');
    Object.defineProperty(big, 'size', { value: 26 * 1024 * 1024 });
    expect(validateHelpManualFile(big)).toEqual({ ok: false, reason: 'size' });
  });

  it('accepts a non-empty .zip and does not apply the PDF size limit to the export', () => {
    const zip = pdf('Manual.ZIP', 'PK', 'application/zip');
    Object.defineProperty(zip, 'size', { value: 80 * 1024 * 1024 });
    expect(validateHelpManualFile(zip)).toEqual({ ok: true });
  });
});

describe('helpManualFileKind', () => {
  it('tells a PDF from a ZIP by name and ignores anything else', () => {
    expect(helpManualFileKind({ name: 'a.PDF' })).toBe('pdf');
    expect(helpManualFileKind({ name: 'a.zip' })).toBe('zip');
    expect(helpManualFileKind({ name: 'a.docx' })).toBeNull();
  });
});
