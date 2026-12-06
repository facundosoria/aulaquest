import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ParameterValueComponent } from './parameter-value.component';
import { disclosureToggle, isDisclosureOpen } from '../../../../../../testing/disclosure.testing';

describe('ParameterValueComponent', () => {
  let fixture: ComponentFixture<ParameterValueComponent>;

  async function render(value: unknown, parameterKey: string | null = null): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ParameterValueComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ParameterValueComponent);
    fixture.componentRef.setInput('value', value);
    fixture.componentRef.setInput('parameterKey', parameterKey);
    fixture.detectChanges();
  }

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function texts(selector: string): string[] {
    return Array.from(element().querySelectorAll(selector), node => node.textContent?.trim() ?? '');
  }

  it('should show a dash when the parameter has no value', async () => {
    await render(null, 'PAR-03');

    expect(element().textContent?.trim()).toBe('—');
    expect(element().querySelector('dl')).toBeNull();
  });

  it('should show a single value with its unit', async () => {
    await render(15, 'PAR-04');

    expect(element().querySelector('.value-scalar')?.textContent?.trim()).toBe('±15 %');
  });

  it('should show an object as a list of labelled values in Spanish', async () => {
    await render({ easy: 100, hard: 500, medium: 250 }, 'PAR-01');

    expect(texts('dt')).toEqual(['Fácil', 'Medio', 'Difícil']);
    expect(texts('dd')).toEqual(['100 XP', '250 XP', '500 XP']);
  });

  it('should put the unit next to every number', async () => {
    await render({ easy: 100, hard: 500, medium: 250 }, 'PAR-01');

    expect(texts('dd .unit')).toEqual(['XP', 'XP', 'XP']);
  });

  it('should give each label a tooltip with its full text', async () => {
    await render({ avatarBorder: 150 }, 'PAR-07');

    expect(element().querySelector('dt')?.getAttribute('title')).toBe('Borde de avatar');
  });

  it('should never print the raw JSON of a flat object', async () => {
    await render({ easy: 100, medium: 250, hard: 500 }, 'PAR-01');

    expect(element().textContent).not.toContain('{');
    expect(element().textContent).not.toContain('"easy"');
    expect(element().querySelector('pre')).toBeNull();
  });

  it('should fold the JSON of a shape that is not a flat object', async () => {
    await render({ limits: { daily: 3 } }, 'PAR-99');

    const disclosure = element().querySelector('generic-disclosure');
    expect(disclosure).not.toBeNull();
    expect(isDisclosureOpen(disclosure)).toBe(false);
    expect(disclosureToggle(disclosure)?.textContent).toContain('Ver JSON');
    expect(disclosure?.querySelector('pre')?.textContent).toContain('"daily": 3');
  });

  it('should use a description list so screen readers pair each label with its value', async () => {
    await render({ initialLives: 3, maxLives: 3 }, 'PAR-12');

    expect(element().querySelectorAll('dl > div > dt').length).toBe(2);
    expect(element().querySelectorAll('dl > div > dd').length).toBe(2);
  });

  it('should render again when the value changes', async () => {
    await render(15, 'PAR-04');

    fixture.componentRef.setInput('value', 20);
    fixture.detectChanges();

    expect(element().querySelector('.value-scalar')?.textContent?.trim()).toBe('±20 %');
  });

  it('should render again when the parameter key changes', async () => {
    await render(5, 'PAR-16');

    fixture.componentRef.setInput('parameterKey', 'PAR-17');
    fixture.detectChanges();

    expect(element().querySelector('.value-scalar')?.textContent?.trim()).toBe('5 días');
  });
});
