import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TechnologyOption } from '../../data-access/technology-selection.models';
import { TechnologySelectorComponent, TechnologyToggle } from './technology-selector.component';

function option(
  id: string,
  kind: TechnologyOption['kind'],
  language: string | null = null,
): TechnologyOption {
  return { id, name: id, language, kind, available: true, reason: null, combinations: [] };
}
const OPTIONS = [
  option('java', 'backend', 'JAVA'),
  option('angular', 'frontend'),
  option('sql-query', 'neutral'),
  option('h2', 'persistence'),
];

describe('TechnologySelectorComponent', () => {
  let fixture: ComponentFixture<TechnologySelectorComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const cards = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll('button.technology-card'));
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TechnologySelectorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TechnologySelectorComponent);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
  });

  it('groups catalog entries and labels each whole card as a pressed button', () => {
    expect(host().querySelectorAll('section.group').length).toBe(2);
    expect(cards().map(card => card.querySelector('.card-name')?.textContent?.trim())).toEqual([
      'java',
      'angular',
      'Consultas SQL',
    ]);
    expect(cards().every(card => card.getAttribute('aria-pressed') === 'false')).toBe(true);
    expect(cards().map(card => card.getAttribute('data-kind'))).toEqual([
      'backend',
      'frontend',
      'neutral',
    ]);
    expect(cards().every(card => card.querySelector('app-technology-icon .icon-frame'))).toBe(true);
    expect(
      cards().every(
        card => card.getAttribute('aria-describedby') === host().querySelector('.feedback')?.id,
      ),
    ).toBe(true);
  });

  it('emits selection and deselection through pointer and keyboard activation', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    cards()[0].click();
    fixture.componentRef.setInput('selection', ['java']);
    fixture.detectChanges();
    expect(cards()[0].getAttribute('aria-pressed')).toBe('true');
    expect(cards()[0].querySelector('app-technology-icon img')?.getAttribute('src')).toBe(
      'assets/icons/tech/java.svg',
    );
    cards()[0].focus();
    cards()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    cards()[0].click();
    expect(toggles).toEqual([
      { id: 'java', checked: true },
      { id: 'java', checked: false },
    ]);
  });

  it('keeps unavailable cards focusable, announces the reason, and does not select them', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    fixture.componentRef.setInput('reasons', { angular: 'Angular no está configurado' });
    fixture.detectChanges();
    cards()[1].focus();
    fixture.detectChanges();
    expect(cards()[1].getAttribute('aria-disabled')).toBe('true');
    expect(cards()[1].querySelector('.card-role')?.textContent?.trim()).toBe('No disponible');
    expect(host().querySelector('.feedback')?.textContent).toContain('Angular no está configurado');
    cards()[1].click();
    expect(toggles).toEqual([]);
  });

  it('describes SQL on its own and as the project database next to Java', () => {
    cards()[2].focus();
    fixture.detectChanges();
    expect(cards()[2].querySelector('.card-role')?.textContent?.trim()).toBe(
      'Ejercicio de solo SQL',
    );
    expect(host().querySelector('.feedback')?.textContent).toContain('Sola, es un ejercicio');
    fixture.componentRef.setInput('selection', ['java']);
    fixture.detectChanges();
    expect(cards()[2].querySelector('.card-role')?.textContent?.trim()).toBe('Persistencia');
    cards()[2].focus();
    cards()[2].dispatchEvent(new Event('focus'));
    fixture.detectChanges();
    expect(host().querySelector('.feedback')?.textContent).toContain('schema.sql y data.sql');
  });

  it('toggles SQL on its own without Java and the H2 persistence with Java', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    cards()[2].click();
    fixture.componentRef.setInput('selection', ['java']);
    fixture.detectChanges();
    cards()[2].click();
    fixture.componentRef.setInput('selection', ['java', 'h2']);
    fixture.detectChanges();
    expect(cards()[2].getAttribute('aria-pressed')).toBe('true');
    cards()[2].click();
    expect(toggles).toEqual([
      { id: 'sql-query', checked: true },
      { id: 'h2', checked: true },
      { id: 'h2', checked: false },
    ]);
  });

  it('switches the other technologies off and ignores them while SQL is chosen alone', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    fixture.componentRef.setInput('selection', ['sql-query']);
    fixture.detectChanges();
    expect(cards()[2].getAttribute('aria-pressed')).toBe('true');
    expect(cards()[0].getAttribute('aria-disabled')).toBe('true');
    expect(cards()[1].getAttribute('aria-disabled')).toBe('true');
    cards()[0].click();
    fixture.detectChanges();
    expect(toggles).toEqual([]);
    expect(host().querySelector('.feedback')?.textContent).toContain('Desmarcá SQL');
    cards()[2].click();
    expect(toggles).toEqual([{ id: 'sql-query', checked: false }]);
  });

  it('lets an already selected technology be removed if the catalog later marks it unavailable', () => {
    fixture.componentRef.setInput('selection', ['angular']);
    fixture.componentRef.setInput('reasons', { angular: 'No disponible ahora' });
    fixture.detectChanges();
    expect(cards()[1].getAttribute('aria-disabled')).toBe('false');
  });

  it('blocks SQL next to a non-Java technology and explains the required transition', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    fixture.componentRef.setInput('selection', ['angular']);
    fixture.detectChanges();
    cards()[2].focus();
    fixture.detectChanges();
    expect(cards()[2].getAttribute('aria-disabled')).toBe('true');
    expect(cards()[2].getAttribute('aria-describedby')).toBe(
      host().querySelector('.feedback')?.id ?? null,
    );
    expect(host().querySelector('.feedback')?.textContent).toContain('marcá Java primero');
    cards()[2].click();
    expect(toggles).toEqual([]);
  });

  it('uses the H2 catalog reason when SQL is the database of a Java app', () => {
    fixture.componentRef.setInput('selection', ['java']);
    fixture.componentRef.setInput('reasons', { h2: 'Falta la plantilla base' });
    fixture.detectChanges();
    cards()[2].focus();
    fixture.detectChanges();
    expect(cards()[2].getAttribute('aria-disabled')).toBe('true');
    expect(host().querySelector('.feedback')?.textContent).toContain('Falta la plantilla base');
  });

  it('keeps a blocked technology visible, disabled and with its reason', () => {
    const toggles: TechnologyToggle[] = [];
    fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
    fixture.componentRef.setInput('blocked', { java: 'STANDS_ALONE' });
    fixture.detectChanges();

    cards()[0].focus();
    fixture.detectChanges();
    expect(cards()[0].getAttribute('aria-disabled')).toBe('true');
    expect(cards()[0].classList).toContain('excluded');
    expect(host().querySelector('.feedback')?.textContent).toContain(
      'No se combina con la tecnología elegida',
    );
    cards()[0].click();
    expect(toggles).toEqual([]);
  });

  it('says the chosen stack brings no database when the persistence row is blocked', () => {
    fixture.componentRef.setInput('selection', ['java']);
    fixture.componentRef.setInput('blocked', { h2: 'STACK_WITHOUT_DATABASE' });
    fixture.detectChanges();

    cards()[2].focus();
    fixture.detectChanges();
    expect(cards()[2].getAttribute('aria-disabled')).toBe('true');
    expect(host().querySelector('.feedback')?.textContent).toContain(
      'El stack elegido no usa base de datos',
    );
  });

  describe('under a type that shows one file', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('options', [
        option('java', 'backend', 'JAVA'),
        option('javascript', 'dual', 'JAVASCRIPT'),
        option('sql-query', 'neutral', 'SQL'),
        option('h2', 'persistence'),
      ]);
      fixture.componentRef.setInput('single', true);
      fixture.detectChanges();
    });

    it('lets another language replace SQL instead of locking it out', () => {
      const toggles: TechnologyToggle[] = [];
      fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
      fixture.componentRef.setInput('selection', ['sql-query']);
      fixture.detectChanges();

      expect(cards()[0].getAttribute('aria-disabled')).toBe('false');
      cards()[0].click();
      expect(toggles).toEqual([{ id: 'java', checked: true }]);
    });

    it('picks SQL as the language of the file after Java, never as its H2 database', () => {
      const toggles: TechnologyToggle[] = [];
      fixture.componentInstance.toggled.subscribe(toggle => toggles.push(toggle));
      fixture.componentRef.setInput('selection', ['java']);
      fixture.detectChanges();

      cards()[2].click();
      expect(toggles).toEqual([{ id: 'sql-query', checked: true }]);
    });

    it('describes SQL as the language of the file, not as a query exercise', () => {
      cards()[2].focus();
      fixture.detectChanges();
      expect(host().querySelector('.feedback')?.textContent).toContain('lenguaje del archivo');
    });

    it('says each language is solved in the browser instead of backend or frontend', () => {
      expect(cards().map(card => card.querySelector('.card-role')?.textContent?.trim())).toEqual([
        'Se resuelve en el navegador',
        'Se resuelve en el navegador',
        'Se resuelve en el navegador',
      ]);
    });
  });
});
