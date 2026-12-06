import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceQuickMarkModalComponent } from './evidence-quick-mark-modal.component';

/** "Agregar marca" from the trail: one observation, checked against the mark contract. */
describe('EvidenceQuickMarkModalComponent', () => {
  let fixture: ComponentFixture<EvidenceQuickMarkModalComponent>;
  let component: EvidenceQuickMarkModalComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceQuickMarkModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceQuickMarkModalComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('context', 'ProductoService.java · 20:21:08');
    fixture.detectChanges();
  });

  const text = (): string => document.body.textContent ?? '';

  it('names the dialog and the fact it marks', () => {
    expect(text()).toContain('Agregar marca de revisión');
    expect(text()).toContain('ProductoService.java · 20:21:08');
    expect(text()).toContain('Observación docente');
    expect(text()).toContain('solo la ven los docentes');
  });

  it('asks for a readable observation before saving, then sends it trimmed', () => {
    const saved: string[] = [];
    component.saved.subscribe(value => saved.push(value));

    component.rationale.set('muy corto');
    component.submit();
    fixture.detectChanges();
    expect(saved).toEqual([]);
    expect(component.error()).toContain('al menos 20 caracteres');

    component.rationale.set('  Pegó la respuesta del tutor sin adaptarla.  ');
    fixture.detectChanges();
    expect(component.error()).toBe('');
    component.submit();
    expect(saved).toEqual(['Pegó la respuesta del tutor sin adaptarla.']);
  });

  it('keeps the dialog while the mark is being stored', () => {
    const closed: unknown[] = [];
    const saved: string[] = [];
    component.closed.subscribe(() => closed.push(undefined));
    component.saved.subscribe(value => saved.push(value));
    component.rationale.set('Pegó la respuesta del tutor sin adaptarla.');
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    component.cancel();
    component.submit();

    expect(closed).toEqual([]);
    expect(saved).toEqual([]);
    expect(text()).toContain('Guardando…');
  });

  it('shows a failure next to the text, which stays for another try', () => {
    component.rationale.set('Pegó la respuesta del tutor sin adaptarla.');
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();

    expect(text()).toContain('No se pudo guardar la marca');
    expect(component.rationale()).toBe('Pegó la respuesta del tutor sin adaptarla.');
  });

  it('starts from the draft written before for that fact, and hands it back when closed', () => {
    const closed: string[] = [];
    component.closed.subscribe(value => closed.push(value));
    fixture.componentRef.setInput('context', 'mvn test · 20:24:32');
    fixture.componentRef.setInput('draft', 'Lo que había escrito antes.');
    fixture.detectChanges();
    expect(component.rationale()).toBe('Lo que había escrito antes.');

    component.rationale.set('Lo que había escrito antes, y algo más.');
    component.cancel();

    expect(closed).toEqual(['Lo que había escrito antes, y algo más.']);
  });

  it('starts blank for another fact', () => {
    component.rationale.set('Pegó la respuesta del tutor sin adaptarla.');
    fixture.componentRef.setInput('context', 'mvn test · 20:24:32');
    fixture.detectChanges();
    expect(component.rationale()).toBe('');
  });
});
