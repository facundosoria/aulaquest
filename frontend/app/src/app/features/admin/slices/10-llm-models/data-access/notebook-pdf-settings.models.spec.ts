import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, type ProblemDetails } from '../../../../../core/models/problem-details.model';
import {
  NOTEBOOK_PDF_TECHNICAL_MAX_PAGES,
  pdfFieldOf,
  pdfServerErrors,
  pdfTechnicalMax,
  pdfValuesOf,
  samePdfValues,
  validateNotebookPdf,
  withServiceFields,
} from './notebook-pdf-settings.models';

function problem(errors: ProblemDetails['errors']): ProblemDetails {
  return {
    type: 'about:blank',
    title: 'Validation error',
    status: 422,
    detail: 'Invalid',
    instance: '/api/llm/admin/notebook/settings/pdf',
    requestId: 'req-1',
    code: 'VALIDATION_ERROR',
    params: {},
    errors,
  };
}

describe('notebook PDF settings', () => {
  describe('validateNotebookPdf', () => {
    it('accepts from one page up to the technical cap', () => {
      expect(validateNotebookPdf({ pdfEnabled: true, pdfMaxPages: 1 }, 100)).toEqual({});
      expect(validateNotebookPdf({ pdfEnabled: false, pdfMaxPages: 100 }, 100)).toEqual({});
    });

    it('asks for at least one page', () => {
      expect(validateNotebookPdf({ pdfEnabled: true, pdfMaxPages: 0 }, 100)).toEqual({
        pdfMaxPages: { key: 'min' },
      });
    });

    it('stops at the technical cap and says it', () => {
      expect(validateNotebookPdf({ pdfEnabled: true, pdfMaxPages: 101 }, 100)).toEqual({
        pdfMaxPages: { key: 'max', max: 100 },
      });
    });

    it('asks for a whole number, also while the field is empty', () => {
      expect(validateNotebookPdf({ pdfEnabled: true, pdfMaxPages: 2.5 }, 100)).toEqual({
        pdfMaxPages: { key: 'integer' },
      });
      expect(validateNotebookPdf({ pdfEnabled: true, pdfMaxPages: Number.NaN }, 100)).toEqual({
        pdfMaxPages: { key: 'integer' },
      });
    });
  });

  it('uses the backend cap when it sends a valid one, else the service default', () => {
    expect(pdfTechnicalMax(null)).toBe(NOTEBOOK_PDF_TECHNICAL_MAX_PAGES);
    expect(pdfTechnicalMax({ pdfEnabled: true, pdfMaxPages: 10 })).toBe(100);
    expect(pdfTechnicalMax({ pdfEnabled: true, pdfMaxPages: 10, technicalMaxPages: 40 })).toBe(40);
    expect(pdfTechnicalMax({ pdfEnabled: true, pdfMaxPages: 10, technicalMaxPages: 0 })).toBe(100);
  });

  it('keeps only the editable values', () => {
    expect(
      pdfValuesOf({
        pdfEnabled: true,
        pdfMaxPages: 12,
        serviceEnabled: false,
        technicalMaxPages: 100,
        updatedAt: '2026-11-23T10:00:00Z',
        updatedBy: 'admin-1',
      } as never),
    ).toEqual({ pdfEnabled: true, pdfMaxPages: 12 });
  });

  it('compares the two editable values, and an empty field differs from any number', () => {
    const base = { pdfEnabled: true, pdfMaxPages: 10 };
    expect(samePdfValues(base, { ...base })).toBe(true);
    expect(samePdfValues(base, { ...base, pdfEnabled: false })).toBe(false);
    expect(samePdfValues(base, { ...base, pdfMaxPages: 11 })).toBe(false);
    expect(samePdfValues(base, { ...base, pdfMaxPages: Number.NaN })).toBe(false);
  });

  it('maps the backend field names to the form control', () => {
    expect(pdfFieldOf('pdf_max_pages')).toBe('pdfMaxPages');
    expect(pdfFieldOf('pdfMaxPages')).toBe('pdfMaxPages');
    expect(pdfFieldOf('pdf_enabled')).toBeNull();
    expect(pdfFieldOf(undefined)).toBeNull();
  });

  describe('pdfServerErrors', () => {
    it('takes the top of a rejected page count', () => {
      const error = new ApiError(
        problem([
          { field: 'pdf_max_pages', code: 'VALIDATION_OUT_OF_RANGE', params: { max: 100 } },
        ]),
        'validation',
      );
      expect(pdfServerErrors(error)).toEqual({ pdfMaxPages: { key: 'max', max: 100 } });
    });

    it('reads a rejection without a top as the minimum', () => {
      const error = new ApiError(
        problem([{ field: 'pdf_max_pages', code: 'VALIDATION_OUT_OF_RANGE', params: { min: 1 } }]),
        'validation',
      );
      expect(pdfServerErrors(error)).toEqual({ pdfMaxPages: { key: 'min' } });
    });

    it('leaves out fields the section does not have and errors without a body', () => {
      const error = new ApiError(
        problem([{ field: 'pdf_enabled', code: 'VALIDATION_REQUIRED', params: {} }]),
        'validation',
      );
      expect(pdfServerErrors(error)).toEqual({});
      expect(pdfServerErrors(new HttpErrorResponse({ status: 422 }))).toEqual({});
    });
  });

  describe('withServiceFields', () => {
    const previous = {
      pdfEnabled: false,
      pdfMaxPages: 10,
      serviceEnabled: false,
      technicalMaxPages: 40,
      updatedAt: '2026-11-20T10:00:00Z',
    };

    it('keeps what the service said about itself when the answer leaves it out', () => {
      expect(withServiceFields({ pdfEnabled: true, pdfMaxPages: 12 }, previous)).toEqual({
        pdfEnabled: true,
        pdfMaxPages: 12,
        serviceEnabled: false,
        technicalMaxPages: 40,
      });
    });

    it('takes the answer when it repeats them, and never keeps an old change date', () => {
      const saved = withServiceFields(
        { pdfEnabled: true, pdfMaxPages: 12, serviceEnabled: true, technicalMaxPages: 100 },
        previous,
      );
      expect(saved.serviceEnabled).toBe(true);
      expect(saved.technicalMaxPages).toBe(100);
      expect(saved.updatedAt).toBeUndefined();
    });

    it('works without a previous answer', () => {
      const saved = withServiceFields({ pdfEnabled: true, pdfMaxPages: 12 }, null);
      expect(saved.pdfEnabled).toBe(true);
      expect(saved.pdfMaxPages).toBe(12);
      expect(saved.serviceEnabled).toBeUndefined();
      expect(saved.technicalMaxPages).toBeUndefined();
    });
  });
});
