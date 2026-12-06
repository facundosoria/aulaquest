import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionFormModalComponent, SectionFormValue } from './section-form-modal.component';

describe('SectionFormModalComponent', () => {
  let fixture: ComponentFixture<SectionFormModalComponent>;
  let component: SectionFormModalComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionFormModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionFormModalComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  function submit(): SectionFormValue | undefined {
    let emitted: SectionFormValue | undefined;
    component.submitted.subscribe(value => (emitted = value));
    component.submit(new Event('submit'));
    return emitted;
  }

  it('defaults to create mode with hidden visibility', () => {
    expect(component.modalTitle()).toBe('Nueva sección');
    expect(component.submitLabel()).toBe('Crear sección');
    expect(component.isVisible()).toBe(false);
  });

  it('adapts the create copy for a subsection', () => {
    fixture.componentRef.setInput('entityKind', 'subsection');
    fixture.detectChanges();

    expect(component.modalTitle()).toBe('Nueva subsección');
    expect(component.modalSubtitle()).toContain('dentro de la sección seleccionada');
    expect(component.submitLabel()).toBe('Crear subsección');
  });

  it('requires a non-empty trimmed title', () => {
    component.title.set('   ');
    const emitted = submit();
    expect(component.titleError()).toBe('El título es obligatorio.');
    expect(emitted).toBeUndefined();
  });

  it('rejects a title longer than 200 characters', () => {
    component.title.set('a'.repeat(201));
    submit();
    expect(component.titleError()).toContain('200');
  });

  it('rejects a description longer than 1000 characters', () => {
    component.title.set('Válido');
    component.description.set('d'.repeat(1001));
    submit();
    expect(component.descriptionError()).toContain('1000');
  });

  it('emits a normalized (trimmed) value on a valid submit', () => {
    component.title.set('  Unidad 1  ');
    component.description.set('  desc  ');
    component.isVisible.set(true);

    const emitted = submit();
    expect(emitted).toEqual({ title: 'Unidad 1', description: 'desc', isVisible: true });
  });

  it('seeds the form from the section input in edit mode (linkedSignal)', () => {
    const existing: SectionResponse = {
      id: 's1',
      courseCohortId: 'c1',
      title: 'Existente',
      description: 'Desc previa',
      orderIndex: 0,
      isVisible: true,
      isActive: true,
      activeActivityCount: 0,
      settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
    };
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('section', existing);
    fixture.detectChanges();

    expect(component.title()).toBe('Existente');
    expect(component.description()).toBe('Desc previa');
    expect(component.isVisible()).toBe(true);
    expect(component.modalTitle()).toBe('Editar sección');
    expect(component.submitLabel()).toBe('Guardar cambios');
  });

  it('shows in-progress labels while submitting', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    expect(component.submitLabel()).toBe('Creando...');

    fixture.componentRef.setInput('mode', 'edit');
    fixture.detectChanges();
    expect(component.submitLabel()).toBe('Guardando...');
  });

  it('validates and emits optional minimum XP in the prerequisites step', () => {
    fixture.componentRef.setInput('showPrerequisites', true);
    fixture.detectChanges();
    component.title.set('Unidad con XP');
    component.goToStep('prerequisites');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.xp-field')).not.toBeNull();

    component.minXpText.set('-10');
    expect(component.invalidMinXp()).toBe(true);
    expect(component.minXpError()).toContain('número entero');
    expect(submit()).toBeUndefined();

    component.minXpText.set('12.5');
    expect(component.invalidMinXp()).toBe(true);
    expect(submit()).toBeUndefined();

    component.minXpText.set('250');
    expect(component.invalidMinXp()).toBe(false);
    expect(component.minXpError()).toBe('');
    expect(submit()).toEqual({
      title: 'Unidad con XP',
      description: '',
      isVisible: false,
      minXp: 250,
    });

    component.minXpText.set('0');
    expect(submit()).toEqual({
      title: 'Unidad con XP',
      description: '',
      isVisible: false,
      minXp: 0,
    });

    component.minXpText.set('   ');
    expect(submit()).toEqual({
      title: 'Unidad con XP',
      description: '',
      isVisible: false,
    });
  });

  it('prefills minimum XP from initialMinXp when editing with prerequisites enabled', () => {
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('showPrerequisites', true);
    fixture.componentRef.setInput('initialMinXp', 400);
    fixture.detectChanges();

    expect(component.minXpText()).toBe('400');
    expect(component.parsedMinXp()).toBe(400);
  });

  it('hides the description field and skips description validation when showDescription is false', () => {
    fixture.componentRef.setInput('showDescription', false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-textarea')).toBeNull();
    component.title.set('Unidad propia');
    component.description.set('d'.repeat(1001));
    expect(submit()).toEqual({ title: 'Unidad propia', description: '', isVisible: false });
  });

  it('keeps the map fields out unless they are asked for', () => {
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Bioma');
    component.title.set('ab');
    const emitted = submit();
    expect(emitted?.title).toBe('ab');
    expect(emitted && 'biome' in emitted).toBe(false);
  });

  describe('with the map fields (section created from the roadmap map)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('showMapFields', true);
      fixture.detectChanges();
    });

    it('asks for the biome, without the hidden Sandstone, and emits it', () => {
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Bioma');
      const biomes = component.biomeOptions().map(option => option.value);
      expect(biomes).toContain('Forest');
      expect(biomes).not.toContain('Sandstone');

      component.title.set('Unidad 1');
      component.biomeValue = 'Desert';
      component.biomeValue = 'Sandstone';
      expect(submit()).toEqual({
        title: 'Unidad 1',
        description: '',
        isVisible: false,
        biome: 'Desert',
      });
    });

    it('asks for a name of 3 to 80 characters', () => {
      for (const name of ['ab', 'a'.repeat(81)]) {
        component.title.set(name);
        expect(submit()).toBeUndefined();
        expect(component.titleError()).toBe('Entre 3 y 80 caracteres.');
        expect(component.canAdvance()).toBe(false);
      }
      for (const name of ['abc', 'a'.repeat(80)]) {
        component.title.set(name);
        expect(submit()?.title).toBe(name);
        expect(component.titleHint()).toBe(`${name.length} / 80`);
      }
    });
  });
});
