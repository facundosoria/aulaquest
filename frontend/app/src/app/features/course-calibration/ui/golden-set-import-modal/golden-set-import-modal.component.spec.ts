import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { GenericModal } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CourseGoldenSetImportsService } from '../../data-access/course-calibration-api';
import { MAX_CASES } from '../../data-access/calibration.models';
import { csvTemplate } from '../../data-access/golden-set-import';
import { GoldenSetImportModalComponent } from './golden-set-import-modal.component';

describe('GoldenSetImportModalComponent', () => {
  let fixture: ComponentFixture<GoldenSetImportModalComponent>;
  let modal: GoldenSetImportModalComponent;
  let imports: {
    create: ReturnType<typeof vi.fn>;
    validate: ReturnType<typeof vi.fn>;
    commit: ReturnType<typeof vi.fn>;
  };

  function render(existingCases = 0): void {
    imports = {
      create: vi.fn(() => of({ id: 'b1', state: 'PENDING', rows: 1 })),
      validate: vi.fn(() => of({ id: 'b1', state: 'READY', rows: 0 })),
      commit: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      imports: [GoldenSetImportModalComponent],
      providers: [provideFakeI18n(), { provide: CourseGoldenSetImportsService, useValue: imports }],
    });
    fixture = TestBed.createComponent(GoldenSetImportModalComponent);
    modal = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('versionId', 'gs1');
    fixture.componentRef.setInput('existingCases', existingCases);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  }

  it('checks the rows before anything is sent', () => {
    render();
    modal.useTemplate();
    expect(modal.canImport()).toBe(false);

    modal.check();

    expect(modal.rows()).toHaveLength(1);
    expect(modal.rows()[0]['result']).toBe('courses.calibration.import.rowOk');
    expect(modal.canImport()).toBe(true);
    expect(imports.create).not.toHaveBeenCalled();
  });

  it('creates, validates and commits the batch, then tells how many cases it added', () => {
    render();
    const imported = vi.fn();
    modal.imported.subscribe(imported);
    modal.useTemplate();
    modal.check();

    modal.importRows();

    expect(imports.create).toHaveBeenCalledWith(
      'c1',
      'gs1',
      'CSV',
      expect.any(Array),
      expect.any(String),
    );
    expect(imports.validate).toHaveBeenCalledWith('c1', 'b1');
    expect(imports.commit).toHaveBeenCalledWith('c1', 'b1');
    expect(imported).toHaveBeenCalledWith(1);
    expect(modal.open()).toBe(false);
  });

  it('does not commit a batch the service rejected', () => {
    render();
    imports.validate.mockReturnValue(of({ id: 'b1', state: 'FAILED', rows: 0 }));
    modal.useTemplate();
    modal.check();

    modal.importRows();

    expect(imports.commit).not.toHaveBeenCalled();
    expect(modal.problem()).toBe('courses.calibration.import.rejected');
    expect(modal.busy()).toBe(false);
  });

  it('keeps the same key when retrying a batch whose answer was lost', () => {
    render();
    imports.create.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    modal.useTemplate();
    modal.check();

    modal.importRows();
    expect(modal.problem()).toBe('courses.calibration.import.failed');
    modal.importRows();

    const [first, second] = imports.create.mock.calls.map(call => call[4] as string);
    expect(second).toBe(first);
  });

  it('goes on with the same batch after a lost commit answer instead of creating another', () => {
    render();
    imports.commit.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 504 })));
    modal.useTemplate();
    modal.check();

    modal.importRows();
    expect(modal.problem()).toBe('courses.calibration.import.failed');
    modal.importRows();

    expect(imports.create).toHaveBeenCalledTimes(1);
    expect(imports.commit).toHaveBeenCalledTimes(2);
    expect(imports.commit).toHaveBeenLastCalledWith('c1', 'b1');
    expect(modal.open()).toBe(false);
  });

  it('takes a resumed batch that was already committed as imported', () => {
    render();
    const imported = vi.fn();
    modal.imported.subscribe(imported);
    imports.commit
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
    modal.useTemplate();
    modal.check();

    modal.importRows();
    imports.validate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    modal.importRows();

    expect(imports.create).toHaveBeenCalledTimes(1);
    expect(imported).toHaveBeenCalledWith(1);
  });

  it('does not report success when the second commit of a resumed batch is refused', () => {
    render();
    const imported = vi.fn();
    modal.imported.subscribe(imported);
    imports.commit
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
      .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    modal.useTemplate();
    modal.check();

    modal.importRows();
    modal.importRows();

    expect(imported).not.toHaveBeenCalled();
    expect(modal.problem()).toBe('courses.calibration.import.failed');
    expect(modal.open()).toBe(true);
  });

  it('creates a new batch after the service rejected the previous one', () => {
    render();
    imports.validate.mockReturnValueOnce(of({ id: 'b1', state: 'FAILED', rows: 0 }));
    modal.useTemplate();
    modal.check();

    modal.importRows();
    modal.importRows();

    expect(imports.create).toHaveBeenCalledTimes(2);
  });

  it('cannot be closed while the batch is being imported', () => {
    render();
    modal.busy.set(true);
    fixture.detectChanges();

    const dialog = fixture.debugElement.query(By.directive(GenericModal))
      .componentInstance as GenericModal;
    expect(dialog.dismissable()).toBe(false);
  });

  it('refuses rows with problems or more cases than the draft can hold', () => {
    // With the draft one case short of full, the template row plus this one do not fit.
    render(MAX_CASES - 1);
    modal.setText(csvTemplate() + 'Ana,Enunciado,"STUDENT: hola",80,70,75,90,60\n');
    modal.check();
    expect(modal.tooMany()).toBe(true);
    expect(modal.canImport()).toBe(false);

    modal.setFormat('JSON');
    modal.setText('[{"author":"","transcript":[]}]');
    modal.check();
    expect(modal.rowsWithIssues()).toBe(1);
    expect(modal.canImport()).toBe(false);
  });

  it('reads a picked JSON file and checks it', async () => {
    render();
    const file = new File(
      [
        JSON.stringify([
          {
            author: 'Ana',
            challengeContext: { statement: 'Enunciado' },
            transcript: [{ role: 'STUDENT', content: 'hola', position: 0 }],
            reference_scores: {
              AUTONOMY: 1,
              CLARITY: 2,
              PROGRESSION: 3,
              COMPLIANCE: 4,
              EFFICIENCY: 5,
            },
          },
        ]),
      ],
      'casos.json',
    );

    modal.readFile([file]);
    await vi.waitFor(() => expect(modal.checked()).not.toBeNull());

    expect(modal.format()).toBe('JSON');
    expect(modal.canImport()).toBe(true);
  });

  it('closes without keeping the text', () => {
    render();
    modal.useTemplate();

    modal.cancel();

    expect(modal.text()).toBe('');
    expect(modal.open()).toBe(false);
  });
});
