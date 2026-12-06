import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { BulkApplyDialogComponent } from './bulk-apply-dialog.component';

describe('BulkApplyDialogComponent', () => {
  let fixture: ComponentFixture<BulkApplyDialogComponent>;
  let component: BulkApplyDialogComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BulkApplyDialogComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'grading.visibility.options'))],
    });

    fixture = TestBed.createComponent(BulkApplyDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('count', 5);
    fixture.detectChanges();
  });

  it('renders modal with confirm label including count', () => {
    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;
    expect(modal).not.toBeNull();
    expect(modal.confirmLabel()).toContain('5');
    expect(modal.confirmDisabled()).toBe(false);
  });

  it('disables confirm button when count is 0', () => {
    fixture.componentRef.setInput('count', 0);
    fixture.detectChanges();

    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;
    expect(modal.confirmDisabled()).toBe(true);
  });

  it('emits applied event with mode value on confirm', () => {
    let result: { kind: 'mode' | 'vis'; value: string } | null = null;
    component.applied.subscribe(res => {
      result = res;
    });

    component.selectedMode.set('all_or_nothing');
    fixture.detectChanges();

    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal));
    modal.triggerEventHandler('confirmed', undefined);

    expect(result).toEqual({ kind: 'mode', value: 'all_or_nothing' });
  });

  it('emits applied event with visibility value when kind is vis', () => {
    fixture.componentRef.setInput('kind', 'vis');
    fixture.detectChanges();

    let result: { kind: 'mode' | 'vis'; value: string } | null = null;
    component.applied.subscribe(res => {
      result = res;
    });

    component.selectedVis.set('status');
    fixture.detectChanges();

    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal));
    modal.triggerEventHandler('confirmed', undefined);

    expect(result).toEqual({ kind: 'vis', value: 'status' });
  });

  it('closes modal on cancel', () => {
    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal));
    modal.triggerEventHandler('cancelled', undefined);

    expect(component.open()).toBe(false);
  });
});
