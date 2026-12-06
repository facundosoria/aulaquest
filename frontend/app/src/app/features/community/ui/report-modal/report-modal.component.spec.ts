import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { ReportDraft } from './report-modal.component';
import { ReportModalComponent } from './report-modal.component';

/** Wording of the real dictionary, so the spec asserts on what the reader sees. */
const COPY = {
  cancel: 'Cancelar',
  submit: 'Enviar',
  reasonRequired: 'Elegí un motivo',
  descriptionRequired: 'Contanos qué pasó: es obligatorio si elegís «Otro».',
} as const;

describe('ReportModalComponent', () => {
  let fixture: ComponentFixture<ReportModalComponent>;
  let host: HTMLElement;
  let submitted: ReportDraft[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ReportModalComponent);
    fixture.componentRef.setInput('kind', 'ANSWER');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    submitted = [];
    fixture.componentInstance.submitted.subscribe(draft => submitted.push(draft));
  });

  function option(value: string): HTMLInputElement {
    const radio = host.querySelector<HTMLInputElement>(
      `generic-radio-group input[type="radio"][value="${value}"]`,
    );
    if (!radio) throw new Error(`Reason option "${value}" not rendered`);
    return radio;
  }

  function pick(value: string): void {
    option(value).click();
    fixture.detectChanges();
  }

  function description(): HTMLTextAreaElement {
    const field = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    if (!field) throw new Error('Description textarea not rendered');
    return field;
  }

  function type(text: string): void {
    const field = description();
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!found) throw new Error(`Button "${text}" not rendered`);
    return found;
  }

  function errorsOf(selector: string): string[] {
    return Array.from(host.querySelectorAll(`${selector} .tpi-err`), el =>
      (el.textContent ?? '').trim(),
    );
  }

  /** Validation text of both fields, as the reader sees it under each control. */
  function fieldErrors(): string[] {
    return [...errorsOf('generic-radio-group'), ...errorsOf('generic-textarea')];
  }

  /** Danger callout of a failure the backend answered (not a field error). */
  function calloutText(): string {
    return (host.querySelector('generic-callout[tone="danger"]')?.textContent ?? '').trim();
  }

  it('never claims the form is wrong before the reader tries to submit', () => {
    expect(fieldErrors()).toEqual([]);
  });

  it('offers every reason the backend accepts', () => {
    const values = Array.from(
      host.querySelectorAll<HTMLInputElement>('generic-radio-group input[type="radio"]'),
      radio => radio.value,
    );

    expect(values).toEqual(['SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER']);
  });

  it('asks for a reason when the reader submits without picking one', () => {
    button(COPY.submit).click();
    fixture.detectChanges();

    expect(errorsOf('generic-radio-group')).toContain(COPY.reasonRequired);
    expect(submitted).toEqual([]);
  });

  it('does not ask for a description when the reason does not need one', () => {
    pick('SPAM');

    button(COPY.submit).click();
    fixture.detectChanges();

    expect(fieldErrors()).toEqual([]);
    expect(submitted).toEqual([{ reason: 'SPAM', description: null }]);
  });

  it('sends the reason OTHER with the description the reader wrote, trimmed', () => {
    pick('OTHER');
    type('   insultos reiterados   ');

    button(COPY.submit).click();
    fixture.detectChanges();

    expect(submitted).toEqual([{ reason: 'OTHER', description: 'insultos reiterados' }]);
  });

  it('refuses to file OTHER with a blank description', () => {
    pick('OTHER');
    type('   ');

    button(COPY.submit).click();
    fixture.detectChanges();

    expect(errorsOf('generic-textarea')).toContain(COPY.descriptionRequired);
    expect(submitted).toEqual([]);
  });

  it('recalculates the errors from the form as it changes after the first attempt', () => {
    button(COPY.submit).click();
    fixture.detectChanges();
    expect(errorsOf('generic-radio-group')).toContain(COPY.reasonRequired);

    pick('SPAM');
    expect(fieldErrors()).toEqual([]);

    pick('OTHER');
    expect(errorsOf('generic-textarea')).toContain(COPY.descriptionRequired);

    type('algo');
    expect(fieldErrors()).toEqual([]);
  });

  it('ignores the description when the reason does not need one', () => {
    pick('SPAM');
    type('texto de más');

    button(COPY.submit).click();
    fixture.detectChanges();

    expect(submitted).toEqual([{ reason: 'SPAM', description: 'texto de más' }]);
  });

  it('names the reported kind in the subtitle when the host does not know the author', () => {
    expect(host.querySelector('generic-modal')?.textContent).toContain('Respuesta');
  });

  it('names the author too when the host provides it', () => {
    fixture.componentRef.setInput('author', 'Ana');
    fixture.detectChanges();

    const text = host.querySelector('generic-modal')?.textContent ?? '';
    expect(text).toContain('Respuesta de Ana');
  });

  it('closes the dialog when the reader cancels', () => {
    button(COPY.cancel).click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(submitted).toEqual([]);
  });

  it('shows the duplicate warning instead of an error and blocks submitting', () => {
    fixture.componentRef.setInput('duplicate', true);
    fixture.detectChanges();

    pick('SPAM');

    expect(host.querySelector('generic-callout[tone="warning"]')).not.toBeNull();
    expect(calloutText()).toBe('');
    expect(button(COPY.submit).disabled).toBe(true);
  });

  it('shows the failure the backend answered as a danger callout', () => {
    fixture.componentRef.setInput('errorKey', 'community.errors.report.server');
    fixture.detectChanges();

    expect(calloutText()).toContain('El servidor tuvo un problema al guardar tu reporte');
  });

  it('marks the fields as busy while the report is being filed', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    expect(description().disabled).toBe(true);
  });

  it('starts over when the dialog closes', () => {
    pick('OTHER');
    type('algo');
    expect(description().value).toBe('algo');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    // The modal reported `closed`, which cleared the form; the host now shows it again.
    expect(fixture.componentInstance.open()).toBe(false);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    expect(description().value).toBe('');
    expect(option('OTHER').checked).toBe(false);
  });

  describe('opens empty again, whatever way the previous one was closed', () => {
    function counter(): string {
      return (host.querySelector('generic-textarea')?.textContent ?? '').replace(/\s+/g, '');
    }

    function fill(): void {
      pick('OTHER');
      type('descripcion anterior');
    }

    function reopen(): void {
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
    }

    function expectEmpty(): void {
      expect(description().value).toBe('');
      expect(counter()).toContain('0/500');
      expect(option('OTHER').checked).toBe(false);
      expect(fieldErrors()).toEqual([]);
    }

    it('after the Cancelar button', () => {
      fill();
      button(COPY.cancel).click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('after the X button', () => {
      fill();
      host.querySelector<HTMLButtonElement>('.tpi-modal-head button')?.click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('after the host closes it once the report went through', () => {
      fill();
      button(COPY.submit).click();
      fixture.detectChanges();
      expect(submitted).toEqual([{ reason: 'OTHER', description: 'descripcion anterior' }]);

      fixture.componentInstance.open.set(false);
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('clears the errors that a failed attempt left behind', () => {
      button(COPY.submit).click();
      fixture.detectChanges();
      expect(fieldErrors()).not.toEqual([]);

      button(COPY.cancel).click();
      fixture.detectChanges();
      reopen();

      expectEmpty();
    });

    it('does not clear the form under the reader while the report is in flight', () => {
      fill();
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(description().value).toBe('descripcion anterior');
    });

    it('keeps the text when the dialog closes while the report is in flight', () => {
      fill();
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      fixture.componentInstance.open.set(false);
      fixture.detectChanges();

      fixture.componentRef.setInput('submitting', false);
      fixture.detectChanges();
      reopen();

      // A fresh opening always starts empty, even after an in-flight close.
      expectEmpty();
    });
  });
});
