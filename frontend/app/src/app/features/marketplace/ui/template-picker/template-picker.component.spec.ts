import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { TemplateCard, TemplatePickerComponent } from './template-picker.component';

const CARDS: TemplateCard[] = [
  {
    id: 'tpl-shield',
    name: 'Escudo base',
    blurb: 'Absorbe fallos en desafíos',
    typeLabel: 'Escudo',
    tone: 'primary',
    kind: 'shield',
    tier: 2,
  },
  {
    id: 'tpl-life',
    name: 'Poción de vida',
    blurb: 'Devuelve vidas perdidas',
    typeLabel: 'Vida extra',
    tone: 'danger',
    kind: 'heart',
    tier: 1,
  },
];

describe('TemplatePickerComponent', () => {
  let fixture: ComponentFixture<TemplatePickerComponent>;
  const radios = (): HTMLInputElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('input[type="radio"]'));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TemplatePickerComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TemplatePickerComponent);
    fixture.componentRef.setInput('cards', CARDS);
    fixture.detectChanges();
  });

  it('draws name, blurb and type badge of every card in one radio group', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(radios().length).toBe(2);
    expect(new Set(radios().map(radio => radio.name)).size).toBe(1);
    expect(text).toContain('Poción de vida');
    expect(text).toContain('Devuelve vidas perdidas');
    expect(text).toContain('Vida extra');
  });

  it('emits the id of the card that was picked and marks the selected one', () => {
    const picked: string[] = [];
    fixture.componentInstance.templateSelect.subscribe(id => picked.push(id));
    fixture.componentRef.setInput('selectedId', 'tpl-life');
    fixture.detectChanges();

    expect(radios().map(radio => radio.checked)).toEqual([false, true]);

    radios()[0].click();

    expect(picked).toEqual(['tpl-shield']);
  });

  it('locks every card when disabled', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(radios().every(radio => radio.getAttribute('aria-disabled') === 'true')).toBe(true);
  });
});
