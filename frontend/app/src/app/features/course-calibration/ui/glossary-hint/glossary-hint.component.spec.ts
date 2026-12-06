import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericPopover, GenericTooltip } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CalibrationGlossaryService, GlossaryTerm } from '../../data-access/calibration-glossary';
import { GlossaryHintComponent } from './glossary-hint.component';

const WEIGHT: GlossaryTerm = {
  id: 'peso',
  name: 'Peso',
  brief: 'Cuánto cuenta un criterio en el resultado final.',
  extended:
    'Qué es: la importancia relativa de un criterio.\n' +
    'Por qué importa: mueve más la nota final.\n' +
    'Ejemplo: Autonomía 50 y Claridad 50.\n' +
    'Si no lo decidís: todos pesan lo mismo.',
};

/** The glossary the hint reads, filled by the spec. */
const terms = signal<readonly GlossaryTerm[]>([]);

@Component({
  imports: [GlossaryHintComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-glossary-hint [term]="term()" [showName]="showName()" />
  `,
})
class HostComponent {
  readonly term = signal('peso');
  readonly showName = signal(false);
}

describe('GlossaryHintComponent', () => {
  let fixture: ComponentFixture<HostComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const trigger = (): HTMLButtonElement | null => root().querySelector('button');

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(() => {
    terms.set([WEIGHT]);
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n({ 'calibrationFlow.glossary.helpLabel': 'Ayuda: {{ name }}' }),
        {
          provide: CalibrationGlossaryService,
          useValue: {
            term: (id: string) => (): GlossaryTerm | undefined =>
              terms().find(item => item.id === id),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  it('draws a button named after the concept', () => {
    expect(trigger()?.getAttribute('aria-label')).toBe('Ayuda: Peso');
  });

  it('draws nothing while the glossary is not there or does not have the term', async () => {
    fixture.componentInstance.term.set('nope');
    await settle();
    expect(trigger()).toBeNull();

    terms.set([]);
    fixture.componentInstance.term.set('peso');
    await settle();
    expect(trigger()).toBeNull();
  });

  it('shows the one-line explanation and "Ver más" in a tooltip, with the keyboard focus', async () => {
    trigger()!.focus();
    await settle();

    const tip = document.querySelector<HTMLElement>('[role="tooltip"]');
    expect(tip?.textContent).toContain('Cuánto cuenta un criterio en el resultado final.');
    expect(tip?.textContent).toContain('calibrationFlow.glossary.seeMore');
    expect(trigger()!.getAttribute('aria-describedby')).toContain(tip!.id);
  });

  it('shows the same tooltip with the mouse', async () => {
    const host = fixture.debugElement.query(By.directive(GenericTooltip))
      .nativeElement as HTMLElement;

    host.dispatchEvent(new MouseEvent('mouseenter'));
    await settle();

    expect(document.querySelector('[role="tooltip"]')?.textContent).toContain('Cuánto cuenta');
  });

  it('opens the extended explanation in a named dialog when the button is activated', async () => {
    trigger()!.click();
    await settle();

    const dialog = document.querySelector<HTMLElement>('[role="dialog"]');
    expect(dialog?.getAttribute('aria-label')).toBe('Peso');
    expect(dialog?.textContent).toContain('la importancia relativa de un criterio');
    expect(dialog?.textContent).toContain('Si no lo decidís:');
    expect(dialog?.textContent).toContain('todos pesan lo mismo');
    expect(dialog?.querySelectorAll('.lead').length).toBe(4);
  });

  it('hides the tooltip while the explanation is open, and closes it with Escape', async () => {
    trigger()!.click();
    await settle();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();

    document
      .querySelector('[role="dialog"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await settle();

    expect(document.querySelector('[role="dialog"]')).toBeNull();
    const popover = fixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.open()).toBe(false);
  });

  it('writes the name before the button when asked', async () => {
    expect(root().querySelector('.name')).toBeNull();

    fixture.componentInstance.showName.set(true);
    await settle();

    expect(root().querySelector('.name')?.textContent?.trim()).toBe('Peso');
  });

  it('follows the language: a new glossary is a new text', async () => {
    terms.set([{ ...WEIGHT, name: 'Weight', brief: 'How much a criterion counts.' }]);
    await settle();

    expect(trigger()?.getAttribute('aria-label')).toBe('Ayuda: Weight');
    trigger()!.focus();
    await settle();
    expect(document.querySelector('[role="tooltip"]')?.textContent).toContain(
      'How much a criterion counts.',
    );
  });
});
