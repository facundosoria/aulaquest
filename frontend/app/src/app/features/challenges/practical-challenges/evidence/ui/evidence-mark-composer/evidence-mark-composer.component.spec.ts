import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import type { EvidenceMoment } from '../../data-access/evidence-moments.models';
import type { CreateReviewMark } from '../../data-access/review-marks.models';
import { testMoment } from '../evidence-moment-list/evidence-moment-fixtures.testing';
import { EvidenceMarkComposerComponent } from './evidence-mark-composer.component';

const MARKS = 'evidencePanel.explorer.marks';
const DICTIONARY: Record<string, string> = {
  [`${MARKS}.citedOne`]: '{{ count }} momento citado',
  [`${MARKS}.citedMany`]: '{{ count }} momentos citados',
  [`${MARKS}.clear`]: 'Quitar',
  [`${MARKS}.create`]: 'Crear marca',
  'evidencePanel.review.quickMark.title': 'Agregar marca de revisión',
  'evidencePanel.review.quickMark.save': 'Guardar marca',
  'evidencePanel.review.quickMark.failedTitle': 'No se pudo guardar la marca',
  'common.actions.saving': 'Guardando…',
  'common.actions.cancel': 'Cancelar',
};
const LONG_ENOUGH = 'Pegó un bloque grande que no se explica con lo que tipeó antes.';

describe('EvidenceMarkComposerComponent', () => {
  let fixture: ComponentFixture<EvidenceMarkComposerComponent>;
  let root: HTMLElement;

  const moments = (count: number): EvidenceMoment[] =>
    Array.from({ length: count }, (_, index) => testMoment(`e${index}`, index));

  function create(cited: readonly EvidenceMoment[], inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(DICTIONARY)] });
    fixture = TestBed.createComponent(EvidenceMarkComposerComponent);
    fixture.componentRef.setInput('cited', cited);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  const buttonWith = (text: string): HTMLButtonElement | undefined =>
    [...root.querySelectorAll('button')].find(button => button.textContent?.includes(text));

  function submitted(): CreateReviewMark[] {
    const sent: CreateReviewMark[] = [];
    fixture.componentInstance.submitted.subscribe(mark => sent.push(mark));
    return sent;
  }

  describe('tray', () => {
    it('is not shown while nothing is cited', () => {
      create([]);
      expect(root.querySelector('.tray')).toBeNull();
    });

    it('counts the cited moments, clears them and opens the form', () => {
      create(moments(2));
      expect(root.querySelector('.tray')?.textContent).toContain('2 momentos citados');
      let cleared = 0;
      fixture.componentInstance.cleared.subscribe(() => cleared++);
      buttonWith('Quitar')?.click();
      expect(cleared).toBe(1);
      expect(fixture.componentInstance.open()).toBe(false);
      buttonWith('Crear marca')?.click();
      expect(fixture.componentInstance.open()).toBe(true);
    });

    it('uses the singular for one moment', () => {
      create(moments(1));
      expect(root.querySelector('.tray')?.textContent).toContain('1 momento citado');
    });
  });

  describe('validation', () => {
    it('starts on the first motive and on an observation, with no error shown', () => {
      create(moments(1));
      expect(fixture.componentInstance.motive()).toBe('EXTERNAL_COPY');
      expect(fixture.componentInstance.severity()).toBe('OBSERVATION');
      expect(fixture.componentInstance.error()).toBe('');
    });

    it('asks for at least 20 characters and sends nothing', () => {
      create(moments(1));
      const sent = submitted();
      fixture.componentInstance.rationale.set('corto');
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
      expect(fixture.componentInstance.error()).toBe('evidencePanel.review.quickMark.tooShort');
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      expect(fixture.componentInstance.error()).toBe('');
    });

    it('counts the characters without the spaces around the text', () => {
      create(moments(1));
      const sent = submitted();
      fixture.componentInstance.rationale.set(`   ${'a'.repeat(19)}   `);
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
    });

    it('refuses more than 2000 characters', () => {
      create(moments(1));
      const sent = submitted();
      fixture.componentInstance.rationale.set('a'.repeat(2001));
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
      expect(fixture.componentInstance.error()).toBe(`${MARKS}.tooLong`);
    });

    it('needs two facts above an observation', () => {
      create(moments(1));
      const sent = submitted();
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      fixture.componentInstance.severity.set('SUSPICION');
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
      expect(fixture.componentInstance.error()).toBe(
        'evidencePanel.review.marks.fieldErrors.citations',
      );
      fixture.componentRef.setInput('cited', moments(2));
      fixture.detectChanges();
      fixture.componentInstance.submit();
      expect(sent.length).toBe(1);
      expect(sent[0].severity).toBe('SUSPICION');
    });

    it('lets an observation cite a single fact', () => {
      create(moments(1));
      const sent = submitted();
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      fixture.componentInstance.submit();
      expect(sent.length).toBe(1);
    });

    it('accepts at most 100 facts', () => {
      create(moments(101));
      const sent = submitted();
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
      expect(fixture.componentInstance.error()).toBe(`${MARKS}.tooMany`);
      fixture.componentRef.setInput('cited', moments(100));
      fixture.detectChanges();
      fixture.componentInstance.submit();
      expect(sent.length).toBe(1);
    });
  });

  describe('payload', () => {
    it('sends the event of each cited moment once, in time order, never a gap, unconfirmed', () => {
      const gap = testMoment('g', 1, { kind: 'gap', primary: null });
      const later = testMoment('late', 9);
      const earlier = testMoment('early', 2);
      create([later, gap, earlier, testMoment('early', 2)]);
      const sent = submitted();
      fixture.componentInstance.motive.set('UNDECLARED_AI_USE');
      fixture.componentInstance.severity.set('SERIOUS');
      fixture.componentInstance.rationale.set(`  ${LONG_ENOUGH}  `);
      fixture.componentInstance.submit();
      expect(sent).toEqual([
        {
          motive: 'UNDECLARED_AI_USE',
          severity: 'SERIOUS',
          rationale: LONG_ENOUGH,
          evidenceEventIds: ['early', 'late'],
          confirm: false,
        },
      ]);
    });

    it('does not send while the mark is being saved', () => {
      create(moments(1), { saving: true });
      const sent = submitted();
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      fixture.componentInstance.submit();
      expect(sent).toEqual([]);
    });
  });

  describe('form state', () => {
    it('keeps what was written when the drawer is closed, and clears it on reset', () => {
      create(moments(2));
      fixture.componentInstance.open.set(true);
      fixture.componentInstance.motive.set('IMPERSONATION');
      fixture.componentInstance.severity.set('SUSPICION');
      fixture.componentInstance.rationale.set(LONG_ENOUGH);
      fixture.componentInstance.cancel();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(fixture.componentInstance.rationale()).toBe(LONG_ENOUGH);
      expect(fixture.componentInstance.motive()).toBe('IMPERSONATION');

      fixture.componentInstance.open.set(true);
      fixture.componentInstance.reset();
      expect(fixture.componentInstance.rationale()).toBe('');
      expect(fixture.componentInstance.motive()).toBe('EXTERNAL_COPY');
      expect(fixture.componentInstance.severity()).toBe('OBSERVATION');
      expect(fixture.componentInstance.error()).toBe('');
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('lists the cited facts in time order inside the drawer', () => {
      create([testMoment('b', 5), testMoment('a', 1)]);
      expect(fixture.componentInstance.citedFacts().map(fact => fact.id)).toEqual(['a', 'b']);
    });

    it('does not close while saving', () => {
      create(moments(1), { saving: true });
      fixture.componentInstance.open.set(true);
      fixture.componentInstance.cancel();
      expect(fixture.componentInstance.open()).toBe(true);
    });

    it('tells a failed save in the drawer and the saving state on the button', () => {
      create(moments(1), { failed: true, saving: true });
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      expect(root.querySelector('generic-callout')?.textContent).toContain(
        'No se pudo guardar la marca',
      );
      expect(buttonWith('Guardando…')?.disabled).toBe(true);
    });
  });
});
