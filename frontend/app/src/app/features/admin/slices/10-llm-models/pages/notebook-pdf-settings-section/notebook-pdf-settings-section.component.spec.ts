import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { RegionalFormatService } from '../../../../../../core/format/regional-format.service';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError, type ProblemDetails } from '../../../../../../core/models/problem-details.model';
import type {
  NotebookPdfSettings,
  NotebookPdfSettingsValues,
} from '../../data-access/notebook-pdf-settings.models';
import { NotebookSettingsService } from '../../data-access/notebook-settings.service';
import { NotebookPdfSettingsSectionComponent } from './notebook-pdf-settings-section.component';

const PREFIX = 'admin.llm.notebookSettings.pdf';

/** An organization that never saved the PDF summaries: off and 10 pages. */
const stored: NotebookPdfSettings = { pdfEnabled: false, pdfMaxPages: 10 };

/** Reaches the protected members the template uses, as a person would through the controls. */
type Section = NotebookPdfSettingsSectionComponent & {
  draft: () => NotebookPdfSettingsValues | null;
  technicalMax: () => number;
  serviceOff: () => boolean;
  invalid: () => boolean;
  errorOf: (field: 'pdfMaxPages') => string;
  saveError: () => string;
  saved: () => boolean;
  saving: () => boolean;
  setEnabled: (checked: boolean) => void;
  setMaxPages: (value: string) => void;
  discard: () => void;
  save: () => void;
};

function validation(errors: ProblemDetails['errors'], status = 422): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Validation error',
    status,
    detail: 'Invalid',
    instance: '/api/llm/admin/notebook/settings/pdf',
    requestId: 'req-1',
    code: 'VALIDATION_ERROR',
    params: {},
    errors,
  };
  return new ApiError(problem, 'validation');
}

describe('NotebookPdfSettingsSectionComponent', () => {
  let service: { pdfSettings: ReturnType<typeof vi.fn>; savePdf: ReturnType<typeof vi.fn> };

  async function render(
    dictionary: Record<string, string> = {},
  ): Promise<{ section: Section; element: HTMLElement; detect: () => Promise<void> }> {
    TestBed.configureTestingModule({
      imports: [NotebookPdfSettingsSectionComponent],
      providers: [
        provideFakeI18n(dictionary),
        { provide: NotebookSettingsService, useValue: service },
        {
          provide: RegionalFormatService,
          useValue: { dateTime: (): string => '23/11/2026 10:00' },
        },
      ],
    });
    const fixture = TestBed.createComponent(NotebookPdfSettingsSectionComponent);
    await fixture.whenStable();
    fixture.detectChanges();
    return {
      section: fixture.componentInstance as Section,
      element: fixture.nativeElement as HTMLElement,
      detect: async (): Promise<void> => {
        await fixture.whenStable();
        fixture.detectChanges();
      },
    };
  }

  beforeEach(() => {
    service = { pdfSettings: vi.fn(() => of(stored)), savePdf: vi.fn() };
  });

  it('shows a skeleton while the values load', async () => {
    service.pdfSettings.mockReturnValue(new Subject<NotebookPdfSettings>());
    const { element } = await render();

    expect(element.querySelector('generic-skeleton')).toBeTruthy();
    expect(element.querySelector('generic-section-card')).toBeNull();
  });

  it('tells a failed load and asks again on retry', async () => {
    service.pdfSettings.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    const { section, element, detect } = await render();

    const alert = element.querySelector('generic-callout[role="alert"]');
    expect(alert?.textContent).toContain(`${PREFIX}.loadError`);
    expect(section.draft()).toBeNull();

    element.querySelector<HTMLButtonElement>('generic-callout generic-button button')!.click();
    await detect();

    expect(service.pdfSettings).toHaveBeenCalledTimes(2);
    expect(section.draft()).toEqual({ pdfEnabled: false, pdfMaxPages: 10 });
  });

  it('starts from the stored values, without edits and with the default cap', async () => {
    const { section, element } = await render();

    expect(section.draft()).toEqual({ pdfEnabled: false, pdfMaxPages: 10 });
    expect(section.dirty()).toBe(false);
    expect(section.technicalMax()).toBe(100);
    expect(section.preview()).toEqual({ enabled: false, maxPages: 10 });
    expect(element.textContent).toContain(`${PREFIX}.title`);
  });

  it('uses the cap the backend sends', async () => {
    service.pdfSettings.mockReturnValue(of({ ...stored, technicalMaxPages: 40 }));
    const { section } = await render();

    section.setMaxPages('41');

    expect(section.technicalMax()).toBe(40);
    expect(section.invalid()).toBe(true);
  });

  it('warns only when the service says the PDFs are off', async () => {
    service.pdfSettings.mockReturnValue(of({ ...stored, serviceEnabled: false }));
    const off = await render();
    expect(off.section.serviceOff()).toBe(true);
    expect(off.element.textContent).toContain(`${PREFIX}.serviceOff`);

    TestBed.resetTestingModule();
    service.pdfSettings.mockReturnValue(of({ ...stored, serviceEnabled: true }));
    const on = await render();
    expect(on.section.serviceOff()).toBe(false);
    expect(on.element.textContent).not.toContain(`${PREFIX}.serviceOff`);

    TestBed.resetTestingModule();
    service.pdfSettings.mockReturnValue(of(stored));
    const older = await render();
    expect(older.section.serviceOff()).toBe(false);
  });

  it('marks the edits, follows them in the preview and discards them', async () => {
    const { section } = await render();

    section.setEnabled(true);
    section.setMaxPages('6');

    expect(section.dirty()).toBe(true);
    expect(section.preview()).toEqual({ enabled: true, maxPages: 6 });

    section.discard();

    expect(section.draft()).toEqual({ pdfEnabled: false, pdfMaxPages: 10 });
    expect(section.dirty()).toBe(false);
  });

  it('checks the pages before saving and never sends an invalid value', async () => {
    const { section } = await render({
      [`${PREFIX}.errors.max`]: 'Hasta {{ max }} hojas.',
    });

    section.setMaxPages('0');
    expect(section.errorOf('pdfMaxPages')).toBe(`${PREFIX}.errors.min`);

    section.setMaxPages('');
    expect(section.errorOf('pdfMaxPages')).toBe(`${PREFIX}.errors.integer`);

    section.setMaxPages('101');
    expect(section.errorOf('pdfMaxPages')).toBe('Hasta 100 hojas.');

    section.save();
    expect(service.savePdf).not.toHaveBeenCalled();
  });

  it('does not save without edits', async () => {
    const { section } = await render();

    section.save();

    expect(service.savePdf).not.toHaveBeenCalled();
  });

  it('saves the values and takes the answer as the stored ones', async () => {
    service.savePdf.mockReturnValue(of({ pdfEnabled: true, pdfMaxPages: 12 }));
    const { section, element, detect } = await render();

    section.setEnabled(true);
    section.setMaxPages('12');
    section.save();
    await detect();

    expect(service.savePdf).toHaveBeenCalledWith({ pdfEnabled: true, pdfMaxPages: 12 });
    expect(section.dirty()).toBe(false);
    expect(section.saved()).toBe(true);
    expect(section.saving()).toBe(false);
    expect(element.querySelector('generic-callout[role="status"]')?.textContent).toContain(
      `${PREFIX}.saved`,
    );

    section.setMaxPages('11');
    expect(section.saved()).toBe(false);
  });

  it('puts a rejected page count on the field, and editing it clears the error', async () => {
    service.savePdf.mockReturnValue(
      throwError(() =>
        validation([
          { field: 'pdf_max_pages', code: 'VALIDATION_OUT_OF_RANGE', params: { min: 1, max: 50 } },
        ]),
      ),
    );
    const { section } = await render({ [`${PREFIX}.errors.max`]: 'Hasta {{ max }} hojas.' });

    section.setMaxPages('60');
    section.save();

    expect(section.errorOf('pdfMaxPages')).toBe('Hasta 50 hojas.');
    expect(section.saveError()).toBe('');
    expect(section.draft()?.pdfMaxPages).toBe(60);

    section.setMaxPages('40');
    expect(section.errorOf('pdfMaxPages')).toBe('');
  });

  it('tells a rejection of another field above the buttons', async () => {
    service.savePdf.mockReturnValue(
      throwError(() =>
        validation([{ field: 'pdf_enabled', code: 'VALIDATION_REQUIRED', params: {} }]),
      ),
    );
    const { section } = await render();

    section.setEnabled(true);
    section.save();

    expect(section.saveError()).not.toBe('');
    expect(section.errorOf('pdfMaxPages')).toBe('');
  });

  it('keeps the generic text for a failure that is not a validation', async () => {
    service.savePdf.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const { section } = await render();

    section.setEnabled(true);
    section.save();

    expect(section.saveError()).toBe(`${PREFIX}.saveError`);
    expect(section.saving()).toBe(false);
    expect(section.dirty()).toBe(true);
  });

  it('says who and when changed it when the backend sends it', async () => {
    service.pdfSettings.mockReturnValue(of({ ...stored, updatedAt: '2026-11-23T13:00:00Z' }));
    const { element } = await render({ [`${PREFIX}.updated`]: 'Último cambio: {{ date }}' });

    expect(element.textContent).toContain('Último cambio: 23/11/2026 10:00');
  });

  it('keeps the service warning and cap after a save whose answer leaves them out', async () => {
    service.pdfSettings.mockReturnValue(
      of({ ...stored, serviceEnabled: false, technicalMaxPages: 40 }),
    );
    service.savePdf.mockReturnValue(of({ pdfEnabled: true, pdfMaxPages: 12 }));
    const { section, element, detect } = await render();

    section.setEnabled(true);
    section.setMaxPages('12');
    section.save();
    await detect();

    expect(section.dirty()).toBe(false);
    expect(section.serviceOff()).toBe(true);
    expect(section.technicalMax()).toBe(40);
    expect(element.textContent).toContain(`${PREFIX}.serviceOff`);
  });

  it('says the pages are missing in the preview while the field is empty', async () => {
    const { section } = await render();

    section.setEnabled(true);
    section.setMaxPages('');

    expect(section.preview()).toEqual({ enabled: true, maxPages: null });
  });
});
