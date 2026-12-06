import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SokobanBlockedGate } from '../../data-access/sokoban.models';
import { MonacoEditorComponent } from '../monaco/monaco-editor.component';
import { SokobanGateDialogComponent } from './sokoban-gate-dialog.component';

describe('SokobanGateDialogComponent', () => {
  const gate: SokobanBlockedGate = {
    id: 'g1',
    topic: 'Colecciones (Map)',
    description: 'Map con 2 entradas, recorrido con Map.Entry.',
  };
  const otherGate: SokobanBlockedGate = { id: 'g2', topic: 'Streams', description: 'Sumá pares.' };

  let fixture: ComponentFixture<SokobanGateDialogComponent>;
  let component: SokobanGateDialogComponent;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const set = (input: string, value: unknown): void => {
    fixture.componentRef.setInput(input, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    // The code editor is its own component; here only the dialog around it matters.
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
    fixture = TestBed.createComponent(SokobanGateDialogComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('stays closed without a gate and opens with one', () => {
    expect(component.isOpen()).toBe(false);

    set('gate', gate);

    expect(component.isOpen()).toBe(true);
    expect(host().textContent).toContain('Colecciones (Map)');
    expect(host().textContent).toContain('Map con 2 entradas, recorrido con Map.Entry.');
  });

  it('opens as a side drawer, not a modal, so the board stays in sight', () => {
    set('gate', gate);

    expect(host().querySelector('generic-drawer')).not.toBeNull();
    expect(host().querySelector('generic-modal')).toBeNull();
  });

  it('labels the editor with the topic of the gate', () => {
    set('gate', gate);

    expect(host().querySelector('.editor')!.getAttribute('aria-label')).toBe(
      'Editor de código del bloque Colecciones (Map)',
    );
  });

  describe('sending', () => {
    beforeEach(() => set('gate', gate));

    it('cannot send an empty snippet', () => {
      expect(component.canSubmit()).toBe(false);

      component.code.set('   \n ');

      expect(component.canSubmit()).toBe(false);
    });

    it('sends what was typed', () => {
      const sent: string[] = [];
      component.submitted.subscribe(code => sent.push(code));
      component.code.set('new HashMap<>();');

      component.submit();

      expect(sent).toEqual(['new HashMap<>();']);
    });

    it('does not send twice while the server is checking', () => {
      const sent: string[] = [];
      component.submitted.subscribe(code => sent.push(code));
      component.code.set('code');
      set('submitting', true);

      component.submit();

      expect(sent).toEqual([]);
      expect(host().textContent).toContain('Enviando…');
    });

    it('keeps what was typed after a rejected snippet', () => {
      component.code.set('half of the answer');

      set('feedback', ['Falta Map.Entry']);

      expect(component.code()).toBe('half of the answer');
    });

    it('starts every gate with an empty editor', () => {
      component.code.set('answer of the first gate');

      set('gate', otherGate);

      expect(component.code()).toBe('');
    });

    it('gives back the draft of a gate that was closed without sending', () => {
      component.code.set('half of the answer');

      set('gate', null);
      expect(component.code()).toBe('');

      set('gate', gate);
      expect(component.code()).toBe('half of the answer');

      set('gate', otherGate);
      expect(component.code()).toBe('');
    });
  });

  describe('feedback', () => {
    beforeEach(() => set('gate', gate));

    it('lists what the snippet is still missing', () => {
      set('feedback', ['Falta Map.Entry', 'Falta new HashMap']);
      const items = host().querySelectorAll('.missing li');

      expect(host().textContent).toContain('Todavía te falta:');
      expect([...items].map(item => item.textContent)).toEqual([
        'Falta Map.Entry',
        'Falta new HashMap',
      ]);
    });

    it('shows nothing when nothing is missing', () => {
      expect(host().querySelector('.missing')).toBeNull();
    });

    it('explains a snippet that is too long', () => {
      set('failure', 'invalid-attempt');

      expect(host().textContent).toContain('El código es demasiado largo');
    });

    it('explains an unexpected failure', () => {
      set('failure', 'unknown');

      expect(host().textContent).toContain('No pudimos revisar tu código');
    });
  });

  describe('dismissing', () => {
    beforeEach(() => set('gate', gate));

    it('tells the page when the popup is closed', () => {
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);

      component.onOpenChange(false);

      expect(cancelled).toBe(1);
    });

    it('ignores a close request while the snippet is being checked', () => {
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);
      set('submitting', true);

      component.onOpenChange(false);

      expect(cancelled).toBe(0);
    });

    it('ignores the modal telling it was opened', () => {
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);

      component.onOpenChange(true);

      expect(cancelled).toBe(0);
    });
  });
});
