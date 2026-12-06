import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  ManualNoticeDrawerComponent,
  NOTICE_REASON_MAX_LENGTH,
} from './manual-notice-drawer.component';

describe('ManualNoticeDrawerComponent', () => {
  let fixture: ComponentFixture<ManualNoticeDrawerComponent>;
  let component: ManualNoticeDrawerComponent;
  let confirmedReason: string | null = null;
  let closedCalled = false;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ManualNoticeDrawerComponent],
      providers: [
        provideFakeI18n({
          'admin.teacherPanel.notice.reasonRequired': 'El motivo es obligatorio.',
          'admin.teacherPanel.notice.reasonTooLong':
            'El motivo no puede superar los {{ max }} caracteres.',
          'admin.teacherPanel.notice.title': 'Recordatorio pedagógico',
          'admin.teacherPanel.notice.open': 'Enviar recordatorio',
          'admin.teacherPanel.notice.send': 'Enviar',
          'admin.teacherPanel.notice.sending': 'Enviando…',
          'admin.teacherPanel.notice.close': 'Cerrar el recordatorio',
          'admin.teacherPanel.notice.cancel': 'Cancelar',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ManualNoticeDrawerComponent);
    component = fixture.componentInstance;
    confirmedReason = null;
    closedCalled = false;

    component.confirmed.subscribe(reason => (confirmedReason = reason));
    component.closed.subscribe(() => (closedCalled = true));
    fixture.detectChanges();
  });

  it('init_defaultState_initializesWithExpectedDefaults', () => {
    // GIVEN
    const comp = component;

    // WHEN
    const isOpen = comp.open();
    const isSending = comp.sending();

    // THEN
    expect(comp).toBeTruthy();
    expect(isOpen).toBe(false);
    expect(isSending).toBe(false);
    expect(comp.studentName()).toBe('');
    expect(comp.reason()).toBe('');
    expect(comp.reasonError()).toBe('');
    expect(comp.attempted()).toBe(false);
    expect(comp.maxLength).toBe(NOTICE_REASON_MAX_LENGTH);
  });

  it('open_whenTransitionsToTrue_clearsReasonAndErrors', () => {
    // GIVEN
    component.reason.set('Some leftover text');
    component.attempted.set(true);
    component.reasonError.set('Some error');
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    // THEN
    expect(component.reason()).toBe('');
    expect(component.attempted()).toBe(false);
    expect(component.reasonError()).toBe('');
  });

  it('submit_whenReasonIsBlank_setsReasonRequiredErrorAndDoesNotEmit', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component.reason.set('   ');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    expect(component.attempted()).toBe(true);
    expect(component.reasonError()).toBe('El motivo es obligatorio.');
    expect(confirmedReason).toBeNull();
  });

  it('submit_whenReasonExceedsMaxLength_setsReasonTooLongErrorAndDoesNotEmit', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    const longReason = 'a'.repeat(NOTICE_REASON_MAX_LENGTH + 1);
    component.reason.set(longReason);

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    expect(component.attempted()).toBe(true);
    expect(component.reasonError()).toBe(
      `El motivo no puede superar los ${NOTICE_REASON_MAX_LENGTH} caracteres.`,
    );
    expect(confirmedReason).toBeNull();
  });

  it('submit_whenReasonIsValid_emitsTrimmedReasonAndClearsError', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component.reason.set('  Por favor revisar la entrega del desafío 3  ');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    expect(component.attempted()).toBe(true);
    expect(component.reasonError()).toBe('');
    expect(confirmedReason).toBe('Por favor revisar la entrega del desafío 3');
  });

  it('onReasonChange_whenTypingValidTextAfterAttempt_clearsError', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component.reason.set('');
    component.submit();

    // WHEN
    component.onReasonChange('Nuevo motivo');
    fixture.detectChanges();

    // THEN
    expect(component.reason()).toBe('Nuevo motivo');
    expect(component.reasonError()).toBe('');
  });

  it('onReasonChange_whenTypingWhitespaceAfterAttempt_retainsError', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component.reason.set('');
    component.submit();

    // WHEN
    component.onReasonChange('   ');
    fixture.detectChanges();

    // THEN
    expect(component.reasonError()).toBe('El motivo es obligatorio.');
  });

  it('sending_whenTrue_disablesTextareaAndMarksAriaBusy', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('sending', true);

    // WHEN
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    const textarea = element.querySelector('generic-textarea');
    expect(textarea?.getAttribute('aria-busy')).toBe('true');
  });

  it('onCancel_whenTriggered_emitsClosedOutput', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    // WHEN
    component.onCancel();

    // THEN
    expect(closedCalled).toBe(true);
  });

  it('sendButton_whenClicked_emitsTheTrimmedReason', () => {
    // GIVEN
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component.reason.set('  Revisá la entrega del TP 2  ');

    // WHEN: the teacher presses the send button itself, not the component method
    const view = fixture.nativeElement as HTMLElement;
    const send = Array.from(view.querySelectorAll('generic-button')).find(button =>
      (button.textContent ?? '').includes('Enviar'),
    );
    send?.querySelector('button')?.click();
    fixture.detectChanges();

    // THEN
    expect(confirmedReason).toBe('Revisá la entrega del TP 2');
  });
});
