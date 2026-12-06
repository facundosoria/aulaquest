import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ScoreConfirmDialogComponent } from './score-confirm-dialog.component';

describe('ScoreConfirmDialogComponent', () => {
  let fixture: ComponentFixture<ScoreConfirmDialogComponent>;
  let dialog: ScoreConfirmDialogComponent;
  let element: HTMLElement;
  const emitted = { confirm: 0, cancel: 0 };

  function render(busy = false): void {
    TestBed.configureTestingModule({
      imports: [ScoreConfirmDialogComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(ScoreConfirmDialogComponent);
    dialog = fixture.componentInstance;
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('busy', busy);
    fixture.componentRef.setInput('differences', [
      { number: 2, dimension: 'claridad', original: 70, proposed: 20, difference: 50 },
    ]);
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
    dialog.confirm.subscribe(() => emitted.confirm++);
    dialog.cancelled.subscribe(() => emitted.cancel++);
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    emitted.confirm = 0;
    emitted.cancel = 0;
  });

  it('lists every difference with the case number the teacher sees', () => {
    render();
    expect(element.textContent).toContain('calibrationFlow.run.cases.difference');
    expect(element.querySelectorAll('li')).toHaveLength(1);
  });

  it('confirms and cancels, and closing it is the same as cancelling', () => {
    render();
    dialog.confirm.emit();
    dialog.onOpenChange(false);
    expect(emitted.confirm).toBe(1);
    expect(emitted.cancel).toBe(1);
  });

  it('cannot be closed while the batch is being sent', () => {
    render(true);
    dialog.onOpenChange(false);
    expect(emitted.cancel).toBe(0);
  });
});
