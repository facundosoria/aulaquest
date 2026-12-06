import { HttpErrorResponse } from '@angular/common/http';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError, type ProblemDetails } from '../../../../../../core/models/problem-details.model';
import type {
  NotebookSettings,
  NotebookSettingsValues,
} from '../../data-access/notebook-settings.models';
import { NotebookSettingsService } from '../../data-access/notebook-settings.service';
import { NotebookPdfSettingsSectionComponent } from '../notebook-pdf-settings-section/notebook-pdf-settings-section.component';
import { NotebookSettingsPanelComponent } from './notebook-settings-panel.component';

const values: NotebookSettingsValues = {
  notebookEnabled: true,
  studentKeyEnabled: false,
  questions: { period: 'WEEKLY', limit: 200, resetDay: 1, resetHour: 8, resetMinute: 30 },
  files: { maxFiles: 10, maxFileMb: 20, maxLinksAndNotes: 8 },
  teacherLimits: {
    questions: { daily: 200, weekly: 1000, monthly: 3000 },
    maxFiles: 50,
    maxFileMb: 24,
    maxLinksAndNotes: 30,
  },
};

const stored: NotebookSettings = {
  ...values,
  serviceDefaults: values,
  technical: { maxFileMb: 24, maxFiles: 500, maxQuestions: 100000, maxLinksAndNotes: 500 },
  customizedCourses: ['course-1', 'course-2'],
  updatedAt: null,
  updatedBy: null,
};

/** Reaches the protected members the template uses, as a person would through the controls. */
type Panel = NotebookSettingsPanelComponent & {
  draft: () => NotebookSettingsValues | null;
  errorOf: (field: string) => string;
  invalid: () => boolean;
  resetText: () => string;
  customizedNames: () => string[];
  dayOptions: () => { value: string; label: string }[];
  saveError: () => string;
  saved: () => boolean;
  setSwitch: (field: 'notebookEnabled' | 'studentKeyEnabled', checked: boolean) => void;
  setPeriod: (value: string) => void;
  setDay: (value: string) => void;
  setQuestion: (
    field: 'limit' | 'resetHour' | 'resetMinute' | 'studentKeyDailyLimit',
    value: string,
  ) => void;
  setFiles: (field: 'maxFiles' | 'maxFileMb' | 'maxLinksAndNotes', value: string) => void;
  setTeacherQuestions: (period: 'DAILY' | 'WEEKLY' | 'MONTHLY', value: string) => void;
  setTeacherFiles: (field: 'maxFiles' | 'maxFileMb' | 'maxLinksAndNotes', value: string) => void;
  discard: () => void;
  save: () => void;
};

describe('NotebookSettingsPanelComponent', () => {
  let service: {
    settings: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    pdfSettings: ReturnType<typeof vi.fn>;
    savePdf: ReturnType<typeof vi.fn>;
  };

  async function render(dictionary: Record<string, string> = {}): Promise<{
    panel: Panel;
    element: HTMLElement;
    fixture: ComponentFixture<NotebookSettingsPanelComponent>;
  }> {
    TestBed.configureTestingModule({
      imports: [NotebookSettingsPanelComponent],
      providers: [
        provideFakeI18n(dictionary),
        { provide: NotebookSettingsService, useValue: service },
      ],
    });
    const fixture = TestBed.createComponent(NotebookSettingsPanelComponent);
    fixture.componentRef.setInput('courses', [{ id: 'course-1', label: 'Programación IV' }]);
    await fixture.whenStable();
    fixture.detectChanges();
    return {
      panel: fixture.componentInstance as Panel,
      element: fixture.nativeElement as HTMLElement,
      fixture,
    };
  }

  beforeEach(() => {
    service = {
      settings: vi.fn(() => of(stored)),
      save: vi.fn(),
      pdfSettings: vi.fn(() => of({ pdfEnabled: false, pdfMaxPages: 10 })),
      savePdf: vi.fn(),
    };
  });

  it('shows the stored values and names the courses with their own values', async () => {
    const { panel, element } = await render();

    expect(panel.draft()).toEqual(values);
    expect(panel.dirty()).toBe(false);
    expect(panel.customizedNames()).toEqual([
      'Programación IV',
      'admin.llm.notebookSettings.unknownCourse',
    ]);
    expect(element.textContent).toContain('admin.llm.notebookSettings.general.title');
    expect(element.textContent).toContain('admin.llm.notebookSettings.teacher.title');
  });

  it('offers the week days, or the month days plus the last day', async () => {
    const { panel } = await render();
    expect(panel.dayOptions().map(option => option.value)).toEqual([
      '1',
      '2',
      '3',
      '4',
      '5',
      '6',
      '7',
    ]);

    panel.setPeriod('MONTHLY');

    const days = panel.dayOptions().map(option => option.value);
    // Del 1 al 31 y el último día.
    expect(days.length).toBe(32);
    expect(days.at(-1)).toBe('0');
    expect(days.at(-2)).toBe('31');
    expect(panel.draft()?.questions.resetDay).toBe(1);
    expect(panel.resetText()).toBe('admin.llm.notebookSettings.resetText.monthly');
    panel.setDay('0');
    expect(panel.resetText()).toBe('admin.llm.notebookSettings.resetText.monthlyLast');
  });

  it('switching to a daily reset drops the day and keeps the limit under the new ceiling', async () => {
    const { panel } = await render();

    panel.setPeriod('DAILY');

    expect(panel.draft()?.questions).toEqual({
      period: 'DAILY',
      limit: 200,
      resetDay: null,
      resetHour: 8,
      resetMinute: 30,
    });
    expect(panel.resetText()).toBe('admin.llm.notebookSettings.resetText.daily');
    panel.setPeriod('DAILY');
    expect(panel.draft()?.questions.period).toBe('DAILY');
  });

  it('flags the values above the ceilings and does not save them', async () => {
    const { panel } = await render();

    panel.setQuestion('limit', '1001');
    panel.setFiles('maxFileMb', '25');
    panel.setQuestion('resetHour', '');
    panel.setTeacherQuestions('MONTHLY', '0');
    panel.setTeacherFiles('maxFiles', '501');

    expect(panel.invalid()).toBe(true);
    expect(panel.errorOf('questions.limit')).toBe('admin.llm.notebookSettings.errors.max');
    expect(panel.errorOf('files.maxFileMb')).toBe('admin.llm.notebookSettings.errors.max');
    expect(panel.errorOf('questions.resetHour')).toBe('admin.llm.notebookSettings.errors.min');
    expect(panel.errorOf('teacherLimits.questions')).toBe('admin.llm.notebookSettings.errors.max');
    expect(panel.errorOf('teacherLimits.maxFiles')).toBe('admin.llm.notebookSettings.errors.max');
    expect(panel.errorOf('files.maxFiles')).toBe('');
    panel.save();
    expect(service.save).not.toHaveBeenCalled();
  });

  it('saves the edits, then starts over from what the server stored', async () => {
    const savedSettings = {
      ...stored,
      files: { maxFiles: 12, maxFileMb: 20, maxLinksAndNotes: 8 },
      studentKeyEnabled: true,
    };
    service.save.mockReturnValue(of(savedSettings));
    const { panel } = await render();

    panel.setFiles('maxFiles', '12');
    panel.setSwitch('studentKeyEnabled', true);
    expect(panel.dirty()).toBe(true);
    panel.save();

    expect(service.save).toHaveBeenCalledWith({
      ...values,
      files: { maxFiles: 12, maxFileMb: 20, maxLinksAndNotes: 8 },
      studentKeyEnabled: true,
    });
    expect(panel.saved()).toBe(true);
    expect(panel.dirty()).toBe(false);
    expect(panel.draft()?.files.maxFiles).toBe(12);
  });

  it('tells a failed save and keeps the edits', async () => {
    service.save.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const { panel } = await render();

    panel.setFiles('maxFiles', '12');
    panel.save();

    expect(panel.saveError()).not.toBe('');
    expect(panel.saved()).toBe(false);
    expect(panel.draft()?.files.maxFiles).toBe(12);
  });

  describe('a rejected save', () => {
    for (const status of [400, 422]) {
      it(`${status} shows the server field message, not the generic one`, async () => {
        const problem: ProblemDetails = {
          type: 'https://api.tpi.utn.edu.ar/errors/validation',
          title: 'Validation error',
          status,
          detail: 'Invalid payload',
          instance: '/api/v1/notebook-settings',
          requestId: 'req-1',
          errors: [{ field: 'teacher_limits.questions.weekly', code: 'OUT_OF_RANGE', params: {} }],
        };
        service.save.mockReturnValue(throwError(() => new ApiError(problem, 'validation')));
        const { panel } = await render({
          'errors.validation.byCode.OUT_OF_RANGE': 'El límite semanal está fuera de rango.',
          'errors.validation.retry': 'Corregilo e intentá de nuevo.',
        });

        panel.setFiles('maxFiles', '12');
        panel.save();

        expect(panel.saveError()).toBe(
          'El límite semanal está fuera de rango. Corregilo e intentá de nuevo.',
        );
        expect(panel.saveError()).not.toBe('admin.llm.notebookSettings.saveError');
        expect(panel.draft()?.files.maxFiles).toBe(12);
      });
    }
  });

  it('discards the edits', async () => {
    const { panel } = await render();

    panel.setFiles('maxFiles', '12');
    panel.discard();

    expect(panel.dirty()).toBe(false);
    expect(panel.draft()?.files.maxFiles).toBe(10);
  });

  it('writes the hour and the minutes of the reset in two fields', async () => {
    const { panel } = await render();

    panel.setQuestion('resetHour', '23');
    panel.setQuestion('resetMinute', '5');
    expect(panel.draft()?.questions.resetHour).toBe(23);
    expect(panel.draft()?.questions.resetMinute).toBe(5);

    panel.setQuestion('resetMinute', '');
    expect(panel.invalid()).toBe(true);
  });

  it('caps the links and notes by the teacher ceiling and the technical top', async () => {
    const { panel } = await render();

    panel.setFiles('maxLinksAndNotes', '31');
    expect(panel.errorOf('files.maxLinksAndNotes')).toBe('admin.llm.notebookSettings.errors.max');
    panel.setFiles('maxLinksAndNotes', '12');
    expect(panel.errorOf('files.maxLinksAndNotes')).toBe('');
    expect(panel.draft()?.files.maxLinksAndNotes).toBe(12);

    panel.setTeacherFiles('maxLinksAndNotes', '501');
    expect(panel.errorOf('teacherLimits.maxLinksAndNotes')).toBe(
      'admin.llm.notebookSettings.errors.max',
    );
    expect(panel.invalid()).toBe(true);
  });

  it('hides the daily cap of the own key with a backend that does not send it', async () => {
    const { element } = await render();
    expect(element.textContent).not.toContain('admin.llm.notebookSettings.questions.ownKeyCap');
  });

  it('edits the daily cap of the own key between 1 and the top, 1000 by default', async () => {
    const withCap = { ...values, questions: { ...values.questions, studentKeyDailyLimit: 300 } };
    service.settings.mockReturnValue(of({ ...stored, ...withCap, serviceDefaults: withCap }));
    service.save.mockReturnValue(of({ ...stored, ...withCap }));
    const { panel, element } = await render();
    expect(element.textContent).toContain('admin.llm.notebookSettings.questions.ownKeyCap');

    panel.setQuestion('studentKeyDailyLimit', '1001');
    expect(panel.errorOf('questions.studentKeyDailyLimit')).toBe(
      'admin.llm.notebookSettings.errors.max',
    );
    panel.setQuestion('studentKeyDailyLimit', '0');
    expect(panel.errorOf('questions.studentKeyDailyLimit')).toBe(
      'admin.llm.notebookSettings.errors.min',
    );
    panel.save();
    expect(service.save).not.toHaveBeenCalled();

    panel.setQuestion('studentKeyDailyLimit', '450');
    expect(panel.invalid()).toBe(false);
    panel.save();
    const sent = service.save.mock.calls[0][0] as NotebookSettingsValues;
    expect(sent.questions.studentKeyDailyLimit).toBe(450);
  });

  it('takes the top of the daily cap of the own key from the backend when it sends one', async () => {
    const withCap = { ...values, questions: { ...values.questions, studentKeyDailyLimit: 300 } };
    const technical = { ...stored.technical, maxStudentKeyDailyLimit: 500 };
    service.settings.mockReturnValue(of({ ...stored, ...withCap, technical }));
    const { panel } = await render();
    panel.setQuestion('studentKeyDailyLimit', '501');
    expect(panel.errorOf('questions.studentKeyDailyLimit')).toBe(
      'admin.llm.notebookSettings.errors.max',
    );
    panel.setQuestion('studentKeyDailyLimit', '500');
    expect(panel.errorOf('questions.studentKeyDailyLimit')).toBe('');
  });

  it('does nothing without changes', async () => {
    const { panel } = await render();

    panel.save();

    expect(service.save).not.toHaveBeenCalled();
  });

  it('shows the load error with a retry', async () => {
    service.settings.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    const { panel, element } = await render();

    expect(panel.draft()).toBeNull();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'admin.llm.notebookSettings.loadError',
    );
  });

  describe('PDF summaries', () => {
    type PdfSection = NotebookPdfSettingsSectionComponent & {
      setEnabled: (checked: boolean) => void;
      setMaxPages: (value: string) => void;
    };

    function pdfSectionOf(fixture: ComponentFixture<NotebookSettingsPanelComponent>): PdfSection {
      return fixture.debugElement.query(By.directive(NotebookPdfSettingsSectionComponent))
        .componentInstance as PdfSection;
    }

    it('shows the PDF section below the notebook actions', async () => {
      const { element } = await render();

      expect(element.querySelector('.column app-notebook-pdf-settings-section')).toBeTruthy();
      expect(service.pdfSettings).toHaveBeenCalledTimes(1);
    });

    it('counts an edit of the PDF alone as unsaved, without enabling the notebook save', async () => {
      const { panel, fixture } = await render();

      pdfSectionOf(fixture).setMaxPages('6');
      fixture.detectChanges();

      expect(panel.dirty()).toBe(true);
      panel.save();
      expect(service.save).not.toHaveBeenCalled();
    });

    it('sums the PDF summaries up in the side summary, following the edits', async () => {
      const { element, fixture } = await render({
        'admin.llm.notebookSettings.pdf.preview.pages': 'Hasta {{ pages }} hojas',
      });

      const side = (): string => element.querySelector('.preview')?.textContent ?? '';
      expect(side()).toContain('admin.llm.notebookSettings.pdf.preview.off');

      pdfSectionOf(fixture).setEnabled(true);
      pdfSectionOf(fixture).setMaxPages('8');
      fixture.detectChanges();

      expect(side()).toContain('Hasta 8 hojas');
    });

    it('says the pages are missing instead of an empty count', async () => {
      const { element, fixture } = await render();

      pdfSectionOf(fixture).setEnabled(true);
      pdfSectionOf(fixture).setMaxPages('');
      fixture.detectChanges();

      const side = element.querySelector('.preview')?.textContent ?? '';
      expect(side).toContain('admin.llm.notebookSettings.pdf.preview.noPages');
      expect(side).not.toContain('admin.llm.notebookSettings.pdf.preview.pages');
    });
  });
});
