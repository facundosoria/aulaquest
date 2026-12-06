import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { IntegrityTelemetryService } from '../data-access/integrity-telemetry.service';
import { IntegrityCaptureDirective } from './integrity-capture.directive';

@Component({
  standalone: true,
  imports: [IntegrityCaptureDirective],
  template: `
    <section
      appIntegrityCapture
      [integrityItemVersionId]="12"
      [integritySnapshot]="answer()"
      [integrityEnabled]="enabled()"
    >
      <p data-integrity-statement><span>Texto del enunciado</span></p>
      <textarea (input)="answer.set({ answer: $any($event.target).value })"></textarea>
    </section>
  `,
})
class CaptureHostComponent {
  readonly answer = signal({ answer: '' });
  readonly enabled = signal(true);
}

describe('IntegrityCaptureDirective', () => {
  const record = vi.fn();
  const wasCopied = vi.fn();
  let fixture: ComponentFixture<CaptureHostComponent>;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [CaptureHostComponent],
      providers: [{ provide: IntegrityTelemetryService, useValue: { record, wasCopied } }],
    });
    await TestBed.compileComponents();
    fixture = TestBed.createComponent(CaptureHostComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
    window.getSelection()?.removeAllRanges();
    record.mockReset();
    wasCopied.mockReset();
  });

  it('records paste length and internal status without sending clipboard text', () => {
    wasCopied.mockImplementation((text: string) => text === 'texto privado pegado');
    const host = fixture.nativeElement as HTMLElement;
    const field = host.querySelector('textarea')!;
    const event = new Event('paste', { bubbles: true });
    Object.defineProperty(event, 'clipboardData', {
      value: { getData: () => 'texto privado pegado' },
    });
    field.dispatchEvent(event);
    expect(record).toHaveBeenCalledWith('PASTE', { length: 20, internal: true }, 12);
    expect(JSON.stringify(record.mock.calls)).not.toContain('texto privado pegado');
  });

  it('records a statement COPY for an open response', () => {
    const host = fixture.nativeElement as HTMLElement;
    const statement = host.querySelector('span')!;
    const range = document.createRange();
    range.selectNodeContents(statement);
    window.getSelection()?.addRange(range);
    statement.dispatchEvent(new Event('copy', { bubbles: true }));
    expect(record).toHaveBeenCalledWith('COPY', { length: 19, fromStatement: true }, 12);
  });

  it('marks a paste from outside the exam as external', () => {
    wasCopied.mockReturnValue(false);
    const field = (fixture.nativeElement as HTMLElement).querySelector('textarea')!;
    const event = new Event('paste', { bubbles: true });
    Object.defineProperty(event, 'clipboardData', {
      value: { getData: () => 'texto externo' },
    });
    field.dispatchEvent(event);
    expect(record).toHaveBeenCalledWith('PASTE', { length: 13, internal: false }, 12);
    expect(JSON.stringify(record.mock.calls)).not.toContain('texto externo');
  });

  it('aggregates input deltas within two seconds and snapshots large changes', () => {
    vi.useFakeTimers();
    const host = fixture.nativeElement as HTMLElement;
    const field = host.querySelector('textarea')!;
    field.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true, key: 'a' }));
    field.value = 'a'.repeat(40);
    // As in the browser: the input event comes first and the render that hands the answer to the
    // directive after it, so the snapshot may not be read inside the event.
    field.dispatchEvent(new Event('input', { bubbles: true }));
    expect(record).not.toHaveBeenCalledWith('ANSWER_SNAPSHOT', expect.anything(), 12);
    fixture.detectChanges();
    expect(record).toHaveBeenCalledWith(
      'ANSWER_SNAPSHOT',
      { text: JSON.stringify({ answer: field.value }) },
      12,
    );
    vi.advanceTimersByTime(2000);
    expect(record).toHaveBeenCalledWith(
      'INPUT_DELTA',
      expect.objectContaining({ inserted: 40 }),
      12,
    );
  });

  it('never reports an input window above the 2 s the back accepts, even if the timer fires late', () => {
    vi.useFakeTimers();
    const field = (fixture.nativeElement as HTMLElement).querySelector('textarea')!;
    field.value = 'abc';
    field.dispatchEvent(new Event('input', { bubbles: true }));
    vi.setSystemTime(Date.now() + 2_500);
    vi.advanceTimersByTime(2000);
    const delta = record.mock.calls.find(([type]) => type === 'INPUT_DELTA');
    expect(delta?.[1]).toEqual(expect.objectContaining({ windowMs: 2000 }));
  });

  it('records nothing while disabled: no copy, paste, keystrokes, deltas or snapshots', () => {
    vi.useFakeTimers();
    fixture.componentInstance.enabled.set(false);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const statement = host.querySelector('span')!;
    const range = document.createRange();
    range.selectNodeContents(statement);
    window.getSelection()?.addRange(range);
    statement.dispatchEvent(new Event('copy', { bubbles: true }));
    const field = host.querySelector('textarea')!;
    const paste = new Event('paste', { bubbles: true });
    Object.defineProperty(paste, 'clipboardData', { value: { getData: () => 'pegado' } });
    field.dispatchEvent(paste);
    field.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true, key: 'a' }));
    field.value = 'a'.repeat(40);
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    vi.advanceTimersByTime(5000);
    fixture.destroy();
    expect(record).not.toHaveBeenCalled();
  });
});
