import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ReasonDrawerComponent } from './reason-drawer.component';

describe('ReasonDrawerComponent', () => {
  let fixture: ComponentFixture<ReasonDrawerComponent>;
  let drawer: ReasonDrawerComponent;
  let confirmed: string[];

  function render(): void {
    TestBed.configureTestingModule({
      imports: [ReasonDrawerComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(ReasonDrawerComponent);
    drawer = fixture.componentInstance;
    fixture.componentRef.setInput('heading', 'Verificar');
    fixture.componentRef.setInput('confirmLabel', 'Confirmar');
    fixture.componentRef.setInput('open', true);
    confirmed = [];
    drawer.confirmed.subscribe(reason => confirmed.push(reason));
    fixture.detectChanges();
  }

  const type = (text: string): void => drawer.reasonForm.reason().value.set(text);
  const submit = (): void => drawer.submit(new Event('submit'));

  it('asks for a reason and does not confirm a blank one', () => {
    render();
    type('   ');

    submit();

    expect(confirmed).toEqual([]);
    expect(drawer.reasonError()).toBe('courses.calibration.reason.required');
  });

  it('does not confirm a reason longer than 500 characters', () => {
    render();
    type('x'.repeat(501));

    submit();

    expect(confirmed).toEqual([]);
    expect(drawer.reasonError()).toBe('courses.calibration.reason.tooLong');
  });

  it('confirms the trimmed reason', () => {
    render();
    type('  Chequeo semanal  ');

    submit();

    expect(confirmed).toEqual(['Chequeo semanal']);
  });

  it('does not confirm twice while the action runs', () => {
    render();
    fixture.componentRef.setInput('busy', true);
    type('Motivo');

    submit();

    expect(confirmed).toEqual([]);
  });

  it('starts empty every time it opens', () => {
    render();
    type('Motivo viejo');
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(drawer.reasonForm.reason().value()).toBe('');
    expect(drawer.tried()).toBe(false);
  });
});
