import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CalibrationModelSelectComponent } from './calibration-model-select.component';

const OPTIONS = [
  { id: 'd1', label: 'anthropic · claude-a' },
  { id: 'd2', label: 'openai · gpt-b' },
];

describe('CalibrationModelSelectComponent', () => {
  let fixture: ComponentFixture<CalibrationModelSelectComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const set = (inputs: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CalibrationModelSelectComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(CalibrationModelSelectComponent);
  });

  it('offers "provider · model" on the chosen value and says which one is used by default', () => {
    set({ options: OPTIONS, value: 'd1', defaultId: 'd1' });
    const select = host().querySelector('select')!;
    expect(host().textContent).toContain('Modelo para la calibración');
    expect([...select.options].map(option => option.textContent?.trim())).toEqual(
      expect.arrayContaining(['anthropic · claude-a (recomendado)', 'openai · gpt-b']),
    );
    expect(select.value).toBe('d1');
    expect(host().textContent).toContain('Si no lo cambiás, se usa anthropic · claude-a.');
  });

  it('marks only the default model as recommended', () => {
    set({ options: OPTIONS, value: 'd2', defaultId: 'd1' });
    const labels = [...host().querySelectorAll('select option')].map(option =>
      option.textContent?.trim(),
    );
    expect(labels).toEqual(['anthropic · claude-a (recomendado)', 'openai · gpt-b']);
  });

  it('marks none as recommended when there is no default model', () => {
    set({ options: OPTIONS, value: '', defaultId: '' });
    expect(host().textContent).not.toContain('(recomendado)');
  });

  it('asks to choose when there is no default model', () => {
    set({ options: OPTIONS, value: '', defaultId: '' });
    expect(host().textContent).toContain('Elegí con qué modelo se hace la calibración.');
  });

  it('offers no empty choice: a model is required', () => {
    set({ options: OPTIONS, value: 'd1', defaultId: 'd1' });
    const select = host().querySelector('select')!;
    expect([...select.options].map(option => option.value)).toEqual(['d1', 'd2']);
    expect(host().textContent).not.toContain('Elegí un modelo');
  });

  it('emits the model the teacher picks', () => {
    const changes = vi.fn();
    set({ options: OPTIONS, value: 'd1', defaultId: 'd1' });
    fixture.componentInstance.valueChange.subscribe(changes);
    const select = host().querySelector('select')!;
    select.value = 'd2';
    select.dispatchEvent(new Event('change'));
    expect(changes).toHaveBeenCalledWith('d2');
  });

  it('warns when there is no model to use and offers no select', () => {
    set({ options: [] });
    expect(host().querySelector('select')).toBeNull();
    expect(host().textContent).toContain('No hay un modelo para calibrar');
  });

  it('sends the teacher to "Funciones" when the course has no model, with a link not a button', () => {
    set({ options: [], manageLink: ['/courses', 'c1', 'ai-consumption', 'models'] });
    expect(host().textContent).toContain('Asigná un modelo evaluador en Funciones del curso.');
    const link = host().querySelector<HTMLAnchorElement>('a[genericButton]')!;
    expect(link.textContent?.trim()).toBe('Ir a Funciones');
    expect(link.getAttribute('href')).toBe('/courses/c1/ai-consumption/models');
    expect(link.classList.contains('tpi-btn--link')).toBe(false);
  });

  it('tells the admin where to enable a model, not to wait for one', () => {
    set({ options: [], platform: true, manageLink: ['/admin', 'llm', 'models'] });
    expect(host().textContent).toContain('Cargá y habilitá uno en Funciones.');
    expect(host().textContent).not.toContain('administrador de la plataforma tiene que');
    expect(host().querySelector('a[genericButton]')?.getAttribute('href')).toBe(
      '/admin/llm/models',
    );
  });

  it('does not preselect another model when the course model is not listed, and says so', () => {
    set({
      options: OPTIONS,
      value: '',
      defaultId: '',
      defaultMissing: true,
      manageLink: ['/courses', 'c1', 'ai-consumption', 'models'],
    });
    expect(host().textContent).toContain(
      'El modelo del curso no está disponible para calibrar todavía.',
    );
    expect(host().querySelector('a[genericButton]')?.textContent?.trim()).toBe('Ir a Funciones');
    // The choice is still the person's: the list is there and nothing is selected for them.
    expect(host().querySelector('select')!.value).toBe('');
    expect(host().textContent).toContain('Elegí con qué modelo se hace la calibración.');
  });

  it('says nothing about a missing model when the default is listed', () => {
    set({ options: OPTIONS, value: 'd1', defaultId: 'd1', defaultMissing: false });
    expect(host().textContent).not.toContain('no está disponible para calibrar todavía');
  });

  it('says it is looking while the models load', () => {
    set({ options: [], loading: true });
    expect(host().querySelector('[role="status"]')?.textContent).toContain('Buscando los modelos');
    expect(host().textContent).not.toContain('No hay un modelo para calibrar');
  });

  it('says the read failed and retries on demand', () => {
    const retry = vi.fn();
    set({ options: [], error: true });
    fixture.componentInstance.retry.subscribe(retry);
    expect(host().textContent).toContain('No se pudieron leer los modelos disponibles.');
    host().querySelector('button')!.click();
    expect(retry).toHaveBeenCalledOnce();
  });
});
