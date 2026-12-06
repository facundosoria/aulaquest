import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  AttemptAnnulmentModalComponent,
  type AttemptAnnulmentTarget,
} from './attempt-annulment-modal.component';

const target: AttemptAnnulmentTarget = {
  challengeId: 'c1',
  challengeTitle: 'Loops TP',
  attemptId: 'a1',
  attemptTitle: 'Intento 1',
};

describe('AttemptAnnulmentModalComponent', () => {
  let component: AttemptAnnulmentModalComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptAnnulmentModalComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(AttemptAnnulmentModalComponent);
    fixture.componentRef.setInput('target', target);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('requires a reason before confirming', () => {
    const confirmed: string[] = [];
    component.confirmed.subscribe(reason => confirmed.push(reason));

    component.submit(new Event('submit') as SubmitEvent);

    expect(confirmed).toEqual([]);
    expect(component.reasonError()).toBe('Escribí el motivo.');
  });

  it('emits the trimmed reason', () => {
    const confirmed: string[] = [];
    component.confirmed.subscribe(reason => confirmed.push(reason));
    component.reason.set('  Quedó trabado  ');

    component.submit(new Event('submit') as SubmitEvent);

    expect(confirmed).toEqual(['Quedó trabado']);
  });
});
