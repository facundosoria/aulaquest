import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionCardComponent } from './section-card.component';

const es = spanishI18n();

function makeSection(overrides: Partial<SectionResponse> = {}): SectionResponse {
  return {
    id: 's1',
    courseCohortId: 'c1',
    title: 'Unidad 1',
    description: 'Introducción',
    orderIndex: 0,
    isVisible: true,
    isActive: true,
    activeActivityCount: 2,
    settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('SectionCardComponent', () => {
  let fixture: ComponentFixture<SectionCardComponent>;
  let component: SectionCardComponent;
  let compiled: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionCardComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionCardComponent);
    component = fixture.componentInstance;
    compiled = fixture.nativeElement as HTMLElement;
  });

  function setSection(
    overrides: Partial<SectionResponse> = {},
    canWrite = false,
    busy = false,
  ): void {
    fixture.componentRef.setInput('section', makeSection(overrides));
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.componentRef.setInput('busy', busy);
    fixture.detectChanges();
  }

  function buttonLabels(): string[] {
    return Array.from(compiled.querySelectorAll('generic-button')).map(
      b => b.textContent?.trim() ?? '',
    );
  }

  it('shows the visibility badge label for a visible section', () => {
    setSection({ isVisible: true });
    expect(es.t(component.visibility().label)).toBe('Visible');
    expect(compiled.querySelector('.badge-text')?.textContent).toContain('Visible');
  });

  it('renders a rich description as HTML instead of showing its tags as text', () => {
    setSection({ description: '<h3>Contenido</h3><button type="button">Acción</button>' });

    expect(compiled.querySelector('.section-description h3')?.textContent).toBe('Contenido');
    expect(compiled.querySelector('.section-description button')?.textContent).toBe('Acción');
    expect(compiled.querySelector('.section-description')?.textContent).not.toContain('<h3>');
  });

  it('describes the show/hide action based on current visibility', () => {
    setSection({ isVisible: true });
    expect(es.t(component.visibilityAction().label)).toBe('Ocultar');

    setSection({ isVisible: false });
    expect(es.t(component.visibilityAction().label)).toBe('Mostrar');
  });

  it('hides all write actions for read-only users', () => {
    setSection({}, false);
    const labels = buttonLabels();
    expect(labels.some(l => l.includes('Ver detalle'))).toBe(true);
    expect(labels.some(l => l.includes('Editar'))).toBe(false);
    expect(labels.some(l => l.includes('Ocultar') || l.includes('Mostrar'))).toBe(false);
    expect(labels.some(l => l.includes('Dar de baja'))).toBe(false);
  });

  it('shows edit, show/hide and baja actions when the user can write', () => {
    setSection({}, true);
    const labels = buttonLabels();
    expect(labels.some(l => l.includes('Editar'))).toBe(true);
    expect(labels.some(l => l.includes('Ocultar'))).toBe(true);
    expect(labels.some(l => l.includes('Dar de baja'))).toBe(true);
  });

  it('emits the section on each action', () => {
    setSection({}, true);
    const emitted: Record<string, SectionResponse | undefined> = {};
    component.viewSection.subscribe(s => (emitted['view'] = s));
    component.editSection.subscribe(s => (emitted['edit'] = s));
    component.toggleVisibility.subscribe(s => (emitted['toggle'] = s));
    component.deleteSection.subscribe(s => (emitted['delete'] = s));

    component.onViewSection();
    component.onEditSection();
    component.onToggleVisibility();
    component.onDeleteSection();

    expect(emitted['view']?.id).toBe('s1');
    expect(emitted['edit']?.id).toBe('s1');
    expect(emitted['toggle']?.id).toBe('s1');
    expect(emitted['delete']?.id).toBe('s1');
  });

  it('reflects the busy input passed down to the write actions', () => {
    setSection({}, true, true);
    expect(component.busy()).toBe(true);
  });

  it('navigates on Enter only when the article itself is focused', () => {
    setSection({}, true);
    let views = 0;
    component.viewSection.subscribe(() => (views += 1));

    const article = compiled.querySelector('.section-card')!;
    const innerButton = compiled.querySelector('generic-button')!;

    // Enter bubbling from an inner button must NOT navigate to the detail.
    innerButton.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(views).toBe(0);

    // Enter on the article itself navigates.
    article.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(views).toBe(1);
  });
});
