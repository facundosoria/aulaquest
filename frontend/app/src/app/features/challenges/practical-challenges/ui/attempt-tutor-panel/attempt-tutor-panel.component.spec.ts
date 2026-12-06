import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MascotVisibilityService } from '../../../../../core/mascot/mascot-visibility.service';
import type { MascotKind } from '../../../../../core/mascot/mascot.models';

import { TUTOR_MAX_DOCUMENT_IDS } from '../../data-access/practical-challenges.models';
import { AttemptTutorPanelComponent } from './attempt-tutor-panel.component';

describe('AttemptTutorPanelComponent', () => {
  let fixture: ComponentFixture<AttemptTutorPanelComponent>;
  const appMascot = signal<MascotKind>('ROBOT');

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptTutorPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: MascotVisibilityService, useValue: { appMascot } },
      ],
    });
    appMascot.set('ROBOT');
    fixture = TestBed.createComponent(AttemptTutorPanelComponent);
  });

  it('renders the conversation through the generic chat component', () => {
    fixture.componentRef.setInput('messages', [
      { id: 'welcome', text: '¿En qué parte estás trabado?', from: 'them' },
      { id: 'question', text: 'No entiendo los casos límite.', from: 'me' },
    ]);
    fixture.detectChanges();

    expect(nativeText()).toContain('Tutor IA');
    expect(nativeText()).toContain('¿En qué parte estás trabado?');
    expect(nativeText()).toContain('No entiendo los casos límite.');
  });

  it('emits a trimmed question and clears the composer', () => {
    let submitted: string | undefined;
    fixture.componentInstance.questionSubmitted.subscribe(value => (submitted = value));
    fixture.componentInstance.draft.set('  ¿Qué caso límite debería considerar?  ');

    fixture.componentInstance.submitQuestion();

    expect(submitted).toBe('¿Qué caso límite debería considerar?');
    expect(fixture.componentInstance.draft()).toBe('');
  });

  describe('material selector', () => {
    const materials = [
      { id: 'doc-1', name: 'Unidad 1 - Apunte' },
      { id: 'doc-2', name: 'Unidad 2 - Guía' },
    ];

    it('is hidden when there is no material', () => {
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-disclosure')).toBeNull();
    });

    it('lists the material with one checkbox each', () => {
      fixture.componentRef.setInput('materials', materials);
      fixture.detectChanges();

      const element = fixture.nativeElement as HTMLElement;
      expect(element.querySelectorAll('generic-checkbox').length).toBe(2);
      expect(nativeText()).toContain('Unidad 1 - Apunte');
    });

    it('adds and removes ids from the selection', () => {
      const panel = fixture.componentInstance;

      panel.toggleMaterial('doc-1', true);
      panel.toggleMaterial('doc-2', true);
      panel.toggleMaterial('doc-1', true);
      expect(panel.selectedMaterialIds()).toEqual(['doc-1', 'doc-2']);

      panel.toggleMaterial('doc-1', false);
      expect(panel.selectedMaterialIds()).toEqual(['doc-2']);
    });

    it('locks the unchecked boxes at 100 ids', () => {
      const panel = fixture.componentInstance;
      const ids = Array.from({ length: 100 }, (_, index) => `doc-${index}`);
      panel.selectedMaterialIds.set(ids);

      panel.toggleMaterial('extra', true);

      expect(panel.selectedMaterialIds().length).toBe(100);
      expect(panel.isMaterialLocked('extra')).toBe(true);
      expect(panel.isMaterialLocked('doc-0')).toBe(false);
    });

    it('explains the limit only while the selection is full', () => {
      fixture.componentRef.setInput('materials', materials);
      const panel = fixture.componentInstance;
      const ids = Array.from({ length: TUTOR_MAX_DOCUMENT_IDS }, (_, index) => `doc-${index}`);
      panel.selectedMaterialIds.set(ids);
      fixture.detectChanges();
      expect(nativeText()).toContain(`límite de ${TUTOR_MAX_DOCUMENT_IDS}`);
      expect(nativeText()).toContain('Desmarcá uno para liberar un lugar');

      panel.toggleMaterial(ids[0], false);
      fixture.detectChanges();
      expect(nativeText()).not.toContain(`límite de ${TUTOR_MAX_DOCUMENT_IDS}`);
    });

    it('keeps the selection after a question is submitted', () => {
      const panel = fixture.componentInstance;
      panel.toggleMaterial('doc-1', true);
      panel.draft.set('Hola');

      panel.submitQuestion();

      expect(panel.selectedMaterialIds()).toEqual(['doc-1']);
    });

    it('restores a rejected question into an empty composer', () => {
      fixture.detectChanges();

      fixture.componentRef.setInput('rejectedQuestion', { text: 'Pregunta perdida' });
      fixture.detectChanges();

      expect(fixture.componentInstance.draft()).toBe('Pregunta perdida');
    });

    it('does not overwrite what the student typed meanwhile', () => {
      fixture.detectChanges();
      fixture.componentInstance.draft.set('Otra cosa');

      fixture.componentRef.setInput('rejectedQuestion', { text: 'Pregunta perdida' });
      fixture.detectChanges();

      expect(fixture.componentInstance.draft()).toBe('Otra cosa');
    });
  });

  it('does not emit an empty question', () => {
    let submitted: string | undefined;
    fixture.componentInstance.questionSubmitted.subscribe(value => (submitted = value));
    fixture.componentInstance.draft.set('   ');

    fixture.componentInstance.submitQuestion();

    expect(submitted).toBeUndefined();
  });

  it('keeps the composer disabled after the attempt is submitted', () => {
    let submitted: string | undefined;
    fixture.componentInstance.questionSubmitted.subscribe(value => (submitted = value));
    fixture.componentRef.setInput('disabled', true);
    fixture.componentInstance.draft.set('Quiero hacer otra consulta');
    fixture.detectChanges();

    fixture.componentInstance.submitQuestion();

    expect(fixture.componentInstance.canSubmit()).toBe(false);
    expect(submitted).toBeUndefined();
    expect(nativeText()).toContain('modo lectura');
  });

  it('disables the composer and shows sending status while sending is true', () => {
    let submitted: string | undefined;
    fixture.componentInstance.questionSubmitted.subscribe(value => (submitted = value));
    fixture.componentRef.setInput('sending', true);
    fixture.componentInstance.draft.set('Pregunta');
    fixture.detectChanges();

    fixture.componentInstance.submitQuestion();

    expect(fixture.componentInstance.canSubmit()).toBe(false);
    expect(submitted).toBeUndefined();
    expect(nativeText()).toContain('Enviando…');
    expect(nativeText()).toContain('procesando');
  });

  it('renders the thinking indicator with animated dots when sending is true', () => {
    fixture.componentRef.setInput('sending', true);
    fixture.detectChanges();

    const thinking = (fixture.nativeElement as HTMLElement).querySelector('.tutor-panel-thinking');
    expect(thinking).not.toBeNull();
    expect(thinking?.textContent).toContain('El tutor está pensando');

    const dots = thinking?.querySelectorAll('.tutor-panel-dot');
    expect(dots?.length).toBe(3);
  });

  it('renders a tutor submission error inside the panel', () => {
    fixture.componentRef.setInput(
      'error',
      'La sesión del tutor todavía no está disponible para este intento.',
    );
    fixture.detectChanges();

    const panel = (fixture.nativeElement as HTMLElement).querySelector('.tutor-panel');
    const callout = panel?.querySelector('generic-callout');

    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain('No se pudo enviar la consulta');
    expect(callout?.textContent).toContain('La sesión del tutor');
  });

  it('shows the usage limit as a warning and disables only new questions', () => {
    let submitted: string | undefined;
    fixture.componentInstance.questionSubmitted.subscribe(value => (submitted = value));
    fixture.componentRef.setInput('usageLimitReached', true);
    fixture.componentInstance.draft.set('Quiero hacer otra consulta');
    fixture.detectChanges();

    fixture.componentInstance.submitQuestion();

    const warning = (fixture.nativeElement as HTMLElement).querySelector(
      '.tutor-panel-limit generic-callout',
    );
    expect(warning).not.toBeNull();
    expect(warning?.textContent).toContain('El tutor no puede responder por ahora');
    expect(warning?.textContent).toContain('continuar resolviendo');
    expect(fixture.componentInstance.canSubmit()).toBe(false);
    expect(submitted).toBeUndefined();
    expect(nativeText()).toContain('límite del tutor');
  });

  describe('the mascot', () => {
    const mood = (): string | null | undefined =>
      (fixture.nativeElement as HTMLElement)
        .querySelector('.tutor-panel-mascot [data-mood]')
        ?.getAttribute('data-mood');

    it('rests while the student is writing', () => {
      fixture.detectChanges();

      expect(mood()).toBe('idle');
    });

    it('thinks while a question is in flight', () => {
      fixture.componentRef.setInput('sending', true);
      fixture.detectChanges();

      expect(mood()).toBe('thinking');
    });

    it('is startled by the error of the last question', () => {
      fixture.componentRef.setInput('error', 'No se pudo enviar.');
      fixture.detectChanges();

      expect(mood()).toBe('oops');
    });

    it('is switched off once the usage limit is reached', () => {
      fixture.componentRef.setInput('usageLimitReached', true);
      fixture.detectChanges();

      expect(mood()).toBe('offline');
    });

    it('keeps the limit above everything else', () => {
      fixture.componentRef.setInput('usageLimitReached', true);
      fixture.componentRef.setInput('sending', true);
      fixture.componentRef.setInput('error', 'No se pudo enviar.');
      fixture.detectChanges();

      expect(mood()).toBe('offline');
    });

    it('thinks again when a new question goes out after an error', () => {
      fixture.componentRef.setInput('error', 'No se pudo enviar.');
      fixture.detectChanges();
      expect(mood()).toBe('oops');

      fixture.componentRef.setInput('sending', true);
      fixture.detectChanges();

      expect(mood()).toBe('thinking');
    });

    it('is decorative: it is hidden from assistive technology and keeps the title', () => {
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.tutor-panel-mascot svg')?.getAttribute('aria-hidden')).toBe(
        'true',
      );
      expect(host.querySelector('.tutor-panel-title')?.textContent).toContain('Asistencia de IA');
    });

    it('draws no mascot when the organization has none, and keeps the heading', () => {
      appMascot.set('NONE');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.tutor-panel-mascot')).toBeNull();
      expect(host.querySelector('app-platform-mascot')).toBeNull();
      expect(host.querySelector('.tutor-panel-title')?.textContent).toContain('Asistencia de IA');
    });

    it('does not change what the student can do', () => {
      fixture.componentRef.setInput('usageLimitReached', true);
      fixture.componentInstance.draft.set('Una duda');
      fixture.detectChanges();

      expect(fixture.componentInstance.canSubmit()).toBe(false);
      fixture.componentRef.setInput('usageLimitReached', false);
      fixture.detectChanges();

      expect(fixture.componentInstance.canSubmit()).toBe(true);
    });
  });

  it('asks the container to close the panel', () => {
    let closed = false;
    fixture.componentInstance.closed.subscribe(() => (closed = true));

    fixture.componentInstance.closed.emit();

    expect(closed).toBe(true);
  });
});
