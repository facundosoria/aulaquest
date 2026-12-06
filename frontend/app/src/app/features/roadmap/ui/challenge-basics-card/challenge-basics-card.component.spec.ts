import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericListItem,
  GenericSectionCard,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChallengeRichTextFieldComponent } from '../../../challenges/ui/challenge-rich-text-field/challenge-rich-text-field.component';
import type { IconKey } from '../../data-access/roadmap/roadmap.models';
import {
  ChallengeBasicsCardComponent,
  type ChallengeBasicsType,
} from './challenge-basics-card.component';

@Component({
  imports: [ChallengeBasicsCardComponent],
  template: `
    <app-challenge-basics-card
      [headingLevel]="headingLevel()"
      [(title)]="title"
      [titleError]="titleError()"
      [(type)]="type"
      [typeError]="typeError()"
      [typeLocked]="typeLocked()"
      [(description)]="description"
      [descriptionError]="descriptionError()"
      [iconKey]="iconKey()"
      [iconLabel]="iconLabel()"
      [isDefaultIcon]="isDefaultIcon()"
      [disabled]="disabled()"
      [readOnly]="readOnly()"
      [canCreateNew]="canCreateNew()"
      [loading]="loading()"
      (useExisting)="useExistingCount = useExistingCount + 1"
      (changeExisting)="changeExistingCount = changeExistingCount + 1"
      (createNew)="createNewCount = createNewCount + 1"
      (changeIcon)="changeIconCount = changeIconCount + 1"
    />
  `,
})
class TestHostComponent {
  readonly headingLevel = signal<2 | 3 | 4 | 5 | 6>(3);
  readonly title = signal('');
  readonly titleError = signal('');
  readonly type = signal<ChallengeBasicsType>('');
  readonly typeError = signal('');
  readonly typeLocked = signal(false);
  readonly description = signal('');
  readonly descriptionError = signal('');
  readonly iconKey = signal<IconKey>('generic_sword');
  readonly iconLabel = signal('Espada');
  readonly isDefaultIcon = signal(true);
  readonly disabled = signal(false);
  readonly readOnly = signal(false);
  readonly canCreateNew = signal(false);
  readonly loading = signal(false);

  useExistingCount = 0;
  changeExistingCount = 0;
  createNewCount = 0;
  changeIconCount = 0;
}

describe('ChallengeBasicsCardComponent', () => {
  async function create(
    overrides: Partial<{
      headingLevel: 2 | 3 | 4 | 5 | 6;
      title: string;
      titleError: string;
      type: ChallengeBasicsType;
      typeError: string;
      typeLocked: boolean;
      description: string;
      descriptionError: string;
      iconKey: IconKey;
      iconLabel: string;
      isDefaultIcon: boolean;
      disabled: boolean;
      readOnly: boolean;
      canCreateNew: boolean;
      loading: boolean;
    }> = {},
  ): Promise<{
    fixture: ComponentFixture<TestHostComponent>;
    host: HTMLElement;
    hostComponent: TestHostComponent;
    card: ChallengeBasicsCardComponent;
  }> {
    await TestBed.configureTestingModule({
      imports: [TestHostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    const fixture = TestBed.createComponent(TestHostComponent);
    const hostComponent = fixture.componentInstance;

    if (overrides.headingLevel !== undefined)
      hostComponent.headingLevel.set(overrides.headingLevel);
    if (overrides.title !== undefined) hostComponent.title.set(overrides.title);
    if (overrides.titleError !== undefined) hostComponent.titleError.set(overrides.titleError);
    if (overrides.type !== undefined) hostComponent.type.set(overrides.type);
    if (overrides.typeError !== undefined) hostComponent.typeError.set(overrides.typeError);
    if (overrides.typeLocked !== undefined) hostComponent.typeLocked.set(overrides.typeLocked);
    if (overrides.description !== undefined) hostComponent.description.set(overrides.description);
    if (overrides.descriptionError !== undefined) {
      hostComponent.descriptionError.set(overrides.descriptionError);
    }
    if (overrides.iconKey !== undefined) hostComponent.iconKey.set(overrides.iconKey);
    if (overrides.iconLabel !== undefined) hostComponent.iconLabel.set(overrides.iconLabel);
    if (overrides.isDefaultIcon !== undefined) {
      hostComponent.isDefaultIcon.set(overrides.isDefaultIcon);
    }
    if (overrides.disabled !== undefined) hostComponent.disabled.set(overrides.disabled);
    if (overrides.readOnly !== undefined) hostComponent.readOnly.set(overrides.readOnly);
    if (overrides.canCreateNew !== undefined)
      hostComponent.canCreateNew.set(overrides.canCreateNew);
    if (overrides.loading !== undefined) hostComponent.loading.set(overrides.loading);

    fixture.detectChanges();

    const card = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent))
      .componentInstance as ChallengeBasicsCardComponent;

    return {
      fixture,
      host: fixture.nativeElement as HTMLElement,
      hostComponent,
      card,
    };
  }

  it('renders the five blocks with their translated texts and heading level', async () => {
    const { fixture, host, hostComponent } = await create({ headingLevel: 2 });

    const sectionCard = fixture.debugElement.query(By.directive(GenericSectionCard))
      .componentInstance as GenericSectionCard;
    expect(sectionCard.headingLevel()).toBe(2);
    expect(host.querySelector('h2')?.textContent?.trim()).toBe('Datos del desafío');
    expect(host.querySelector('.required-legend')?.textContent?.trim()).toBe(
      'Los campos con * son obligatorios.',
    );

    const cardButtons = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .filter(de => !(de.nativeElement as HTMLElement).closest('app-challenge-rich-text-field'));
    const useExistingBtn = cardButtons[0].componentInstance as GenericButton;
    expect(useExistingBtn.variant()).toBe('secondary');
    expect(useExistingBtn.size()).toBe('sm');
    expect(host.textContent).toContain('Usar uno existente');

    // Title block
    const titleLabel = host.querySelector('label[for*="generic-input"]');
    expect(titleLabel?.textContent).toContain('Título');
    expect(titleLabel?.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe('obligatorio');
    const titleInput = host.querySelector<HTMLInputElement>('generic-input input');
    expect(titleInput?.placeholder).toBe('Ej.: Consultas con JOIN');

    // Type block (radiogroup with two GenericListItem radio rows)
    expect(host.textContent).toContain('Tipo');
    const radioGroup = host.querySelector<HTMLElement>('[role="radiogroup"]');
    expect(radioGroup).not.toBeNull();
    const listItems = fixture.debugElement.queryAll(By.directive(GenericListItem));
    expect(listItems.length).toBe(2);
    const radios = Array.from(
      host.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
    );
    expect(radios.length).toBe(2);
    expect(radios[0].getAttribute('aria-checked')).toBe('false');
    expect(radios[1].getAttribute('aria-checked')).toBe('false');
    expect(radios[0].getAttribute('tabindex')).toBe('0');
    expect(radios[1].getAttribute('tabindex')).toBe('-1');
    expect(host.textContent).toContain('Teórico');
    expect(host.textContent).toContain(
      'Preguntas. Las cerradas se corrigen solas; las abiertas las corregís vos o la IA.',
    );
    expect(host.textContent).toContain('Práctico');
    expect(host.textContent).toContain(
      'El alumno escribe código. Lo corrigen las pruebas que definas.',
    );

    // Description block (rich-text editor without duplicate title input)
    expect(host.querySelector('app-challenge-rich-text-field .rt-title')).toBeNull();
    expect(host.querySelector('app-challenge-rich-text-field #tm')).toBeNull();
    const descLabel = host.querySelector('app-challenge-rich-text-field #tdLbl');
    expect(descLabel?.textContent).toContain('Consigna');
    // Step 1 shows no «opcional» marker: only the required fields carry one (the asterisk).
    expect(descLabel?.textContent).not.toContain('opcional');
    expect(host.querySelectorAll('app-challenge-rich-text-field .rt-bar button').length).toBe(6);
    expect(host.querySelector('app-challenge-rich-text-field .rt-count')?.textContent).toContain(
      '0/20000',
    );
    const textarea = host.querySelector<HTMLTextAreaElement>(
      'app-challenge-rich-text-field #rtEditor',
    );
    expect(textarea).not.toBeNull();
    expect(textarea?.placeholder).toBe(
      'Escribí qué tiene que hacer el alumno. Podés usar negrita, listas y enlaces.',
    );

    // Icon block (default vs custom)
    expect(host.textContent).toContain('Ícono');
    expect(host.textContent).toContain('Espada · por defecto');
    expect(host.textContent).toContain('Cambiar ícono');
    const iconCanvas = host.querySelector<HTMLCanvasElement>('app-icon-3d canvas');
    expect(iconCanvas).not.toBeNull();
    expect(iconCanvas?.style.width).toBe('56px');
    expect(iconCanvas?.style.height).toBe('56px');

    hostComponent.isDefaultIcon.set(false);
    hostComponent.iconLabel.set('Estrella');
    fixture.detectChanges();
    expect(host.textContent).toContain('Estrella');
    expect(host.textContent).not.toContain('por defecto');
  });

  it('supports two-way binding for title, type (click and arrow keys), and description', async () => {
    const { fixture, host, hostComponent } = await create();
    document.body.appendChild(host);
    try {
      // Title two-way binding
      const inputEl = host.querySelector<HTMLInputElement>('generic-input input')!;
      inputEl.value = 'Consultas SQL';
      inputEl.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(hostComponent.title()).toBe('Consultas SQL');

      hostComponent.title.set('Subconsultas');
      fixture.detectChanges();
      expect(inputEl.value).toBe('Subconsultas');
      const richText = fixture.debugElement.query(By.directive(ChallengeRichTextFieldComponent))
        .componentInstance as ChallengeRichTextFieldComponent;
      expect(richText.title()).toBe('Subconsultas');

      // Type two-way binding via click and keyboard arrow keys
      const radios = Array.from(
        host.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
      );
      expect(radios.length).toBe(2);

      radios[1].click();
      fixture.detectChanges();
      expect(hostComponent.type()).toBe('PRACTICAL');
      expect(radios[0].getAttribute('aria-checked')).toBe('false');
      expect(radios[1].getAttribute('aria-checked')).toBe('true');
      expect(radios[0].getAttribute('tabindex')).toBe('-1');
      expect(radios[1].getAttribute('tabindex')).toBe('0');

      radios[1].focus();
      radios[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
      fixture.detectChanges();
      expect(hostComponent.type()).toBe('THEORETICAL');
      expect(document.activeElement).toBe(radios[0]);
      expect(radios[0].getAttribute('aria-checked')).toBe('true');

      radios[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      expect(hostComponent.type()).toBe('PRACTICAL');
      expect(document.activeElement).toBe(radios[1]);

      hostComponent.type.set('THEORETICAL');
      fixture.detectChanges();
      expect(radios[0].getAttribute('aria-checked')).toBe('true');
      expect(radios[1].getAttribute('aria-checked')).toBe('false');

      // Description two-way binding and formatting toolbar
      const textareaEl = host.querySelector<HTMLTextAreaElement>(
        'app-challenge-rich-text-field #rtEditor',
      )!;
      textareaEl.value = '<p>Escribí una consulta.</p>';
      textareaEl.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(hostComponent.description()).toBe('<p>Escribí una consulta.</p>');

      textareaEl.value = 'Escribí una consulta.';
      textareaEl.dispatchEvent(new Event('input'));
      textareaEl.focus();
      textareaEl.setSelectionRange(12, 20);
      host
        .querySelector<HTMLButtonElement>('app-challenge-rich-text-field [data-cmd="bold"]')
        ?.click();
      fixture.detectChanges();
      expect(hostComponent.description()).toBe('Escribí una **consulta**.');

      hostComponent.description.set('<p>Nueva consigna</p>');
      fixture.detectChanges();
      expect(textareaEl.value).toBe('<p>Nueva consigna</p>');
    } finally {
      host.remove();
    }
  });

  it('renders error messages with role and aria-describedby wiring', async () => {
    const { fixture, host, hostComponent } = await create();

    hostComponent.titleError.set('Poné un título para el desafío.');
    hostComponent.typeError.set('Elegí si es teórico o práctico.');
    hostComponent.descriptionError.set('La consigna es inválida.');
    fixture.detectChanges();

    // Title error wired to input via aria-describedby and aria-invalid
    const titleInputEl = host.querySelector<HTMLInputElement>('generic-input input')!;
    const titleErrorId = titleInputEl.getAttribute('aria-describedby') ?? '';
    expect(titleErrorId).not.toBe('');
    expect(titleInputEl.getAttribute('aria-invalid')).toBe('true');
    const titleErrorEl = host.querySelector<HTMLElement>(`#${titleErrorId.split(' ')[0]}`);
    expect(titleErrorEl?.textContent?.trim()).toBe('Poné un título para el desafío.');
    expect(titleErrorEl?.closest('[aria-live="polite"]')).not.toBeNull();

    // Type error wired via role="alert" and radiogroup aria-describedby
    const typeErrorEl = host.querySelector<HTMLElement>('.field-error[role="alert"]');
    expect(typeErrorEl?.textContent?.trim()).toBe('Elegí si es teórico o práctico.');
    const typeGroup = host.querySelector<HTMLElement>('[role="radiogroup"]');
    expect(typeGroup?.getAttribute('aria-describedby')).toBe(typeErrorEl?.id);
    const typeLabelId = typeGroup?.getAttribute('aria-labelledby') ?? '';
    expect(typeLabelId).not.toBe('');
    expect(host.querySelector(`#${typeLabelId}`)?.textContent).toContain('Tipo');

    // Description error wired to rich-text editor via aria-describedby, aria-invalid, and alert
    const textareaEl = host.querySelector<HTMLTextAreaElement>(
      'app-challenge-rich-text-field #rtEditor',
    )!;
    const descErrorId = textareaEl.getAttribute('aria-describedby') ?? '';
    expect(descErrorId).not.toBe('');
    expect(textareaEl.getAttribute('aria-invalid')).toBe('true');
    const descErrorEl = host.querySelector<HTMLElement>(`#${descErrorId.split(' ')[0]}`);
    expect(descErrorEl?.textContent?.trim()).toBe('La consigna es inválida.');
    expect(descErrorEl?.closest('[aria-live="polite"]')).not.toBeNull();
    expect(host.querySelector('#challenge-editor-errors[role="alert"]')?.textContent?.trim()).toBe(
      'La consigna es inválida.',
    );
  });

  it('emits useExisting and changeIcon events', async () => {
    const { fixture, hostComponent } = await create();

    const buttons = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .filter(de => !(de.nativeElement as HTMLElement).closest('app-challenge-rich-text-field'));
    expect(buttons.length).toBe(2);

    (buttons[0].nativeElement as HTMLElement).querySelector('button')?.click();
    expect(hostComponent.useExistingCount).toBe(1);

    (buttons[1].nativeElement as HTMLElement).querySelector('button')?.click();
    expect(hostComponent.changeIconCount).toBe(1);
  });

  it('disables type options when typeLocked is true and disables all controls when disabled is true', async () => {
    const { fixture, host, hostComponent } = await create({
      type: 'THEORETICAL',
      typeLocked: true,
    });

    const radioGroup = host.querySelector<HTMLElement>('[role="radiogroup"]')!;
    expect(radioGroup.hasAttribute('inert')).toBe(true);
    expect(radioGroup.getAttribute('aria-disabled')).toBe('true');

    const radios = Array.from(
      host.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
    );
    expect(radios.length).toBe(2);

    // Clicking or pressing arrow keys on a locked radiogroup does not change type
    radios[1].click();
    fixture.detectChanges();
    expect(hostComponent.type()).toBe('THEORETICAL');

    radios[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(hostComponent.type()).toBe('THEORETICAL');

    // Other controls stay enabled when only typeLocked is true
    const inputInstance = fixture.debugElement.query(By.directive(GenericInput))
      .componentInstance as GenericInput;
    const richTextInstance = fixture.debugElement.query(
      By.directive(ChallengeRichTextFieldComponent),
    ).componentInstance as ChallengeRichTextFieldComponent;
    const editorEl = host.querySelector<HTMLTextAreaElement>(
      'app-challenge-rich-text-field #rtEditor',
    )!;
    expect(inputInstance.disabled()).toBe(false);
    expect(richTextInstance.disabled()).toBe(false);
    expect(editorEl.disabled).toBe(false);

    // When disabled is true, every control is disabled
    hostComponent.typeLocked.set(false);
    hostComponent.disabled.set(true);
    fixture.detectChanges();

    const buttons = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .filter(de => !(de.nativeElement as HTMLElement).closest('app-challenge-rich-text-field'));
    expect((buttons[0].componentInstance as GenericButton).disabled()).toBe(true);
    expect((buttons[1].componentInstance as GenericButton).disabled()).toBe(true);
    expect(inputInstance.disabled()).toBe(true);
    expect(radioGroup.hasAttribute('inert')).toBe(true);
    expect(radioGroup.getAttribute('aria-disabled')).toBe('true');
    expect(richTextInstance.disabled()).toBe(true);
    expect(editorEl.disabled).toBe(true);
    expect(
      host.querySelector<HTMLButtonElement>(
        'app-challenge-rich-text-field [data-cmd="bold"] button, app-challenge-rich-text-field button[data-cmd="bold"]',
      )?.disabled,
    ).toBe(true);

    radios[1].click();
    fixture.detectChanges();
    expect(hostComponent.type()).toBe('THEORETICAL');
  });

  it('focusFirstInvalid focuses title input, else selected type radio (or first when unselected)', async () => {
    const { fixture, host, hostComponent, card } = await create();
    document.body.appendChild(host);
    try {
      const titleInputEl = host.querySelector<HTMLInputElement>('generic-input input')!;
      const radios = Array.from(
        host.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
      );

      // Both errors present -> title takes priority
      hostComponent.titleError.set('Poné un título para el desafío.');
      hostComponent.typeError.set('Elegí si es teórico o práctico.');
      fixture.detectChanges();

      card.focusFirstInvalid();
      expect(document.activeElement).toBe(titleInputEl);

      // Only type error with nothing selected -> focuses first type radio
      hostComponent.titleError.set('');
      fixture.detectChanges();

      card.focusFirstInvalid();
      expect(document.activeElement).toBe(radios[0]);

      // Only type error with PRACTICAL selected -> focuses the selected radio
      hostComponent.type.set('PRACTICAL');
      fixture.detectChanges();

      card.focusFirstInvalid();
      expect(document.activeElement).toBe(radios[1]);

      // No errors -> does not move focus away
      const spyTitle = vi.spyOn(titleInputEl, 'focus');
      const spyFirstRadio = vi.spyOn(radios[0], 'focus');
      const spySecondRadio = vi.spyOn(radios[1], 'focus');
      hostComponent.typeError.set('');
      fixture.detectChanges();

      card.focusFirstInvalid();
      expect(spyTitle).not.toHaveBeenCalled();
      expect(spyFirstRadio).not.toHaveBeenCalled();
      expect(spySecondRadio).not.toHaveBeenCalled();
    } finally {
      host.remove();
    }
  });

  it('marks the selected type list item host with is-selected', async () => {
    const { fixture, host, hostComponent } = await create({ type: 'THEORETICAL' });
    const items = Array.from(host.querySelectorAll<HTMLElement>('.type-grid generic-list-item'));
    expect(items.length).toBe(2);
    expect(items[0].classList.contains('is-selected')).toBe(true);
    expect(items[1].classList.contains('is-selected')).toBe(false);

    hostComponent.type.set('PRACTICAL');
    fixture.detectChanges();
    expect(items[0].classList.contains('is-selected')).toBe(false);
    expect(items[1].classList.contains('is-selected')).toBe(true);
  });

  it('renders read-only mode with text title, inert type, read-only rich text, callout, header actions, and editable icon', async () => {
    const { fixture, host, hostComponent } = await create({
      title: 'Listas enlazadas',
      type: 'PRACTICAL',
      description: 'Implementá una lista.',
      readOnly: true,
      canCreateNew: true,
    });

    // No required legend or asterisks
    expect(host.querySelector('.required-legend')).toBeNull();
    expect(host.querySelectorAll('.field-required').length).toBe(0);
    expect(host.querySelectorAll('.field-label .tpi-sr-only').length).toBe(0);

    // Compact non-live info callout with chosenRules
    const calloutDe = fixture.debugElement.query(By.directive(GenericCallout));
    expect(calloutDe).not.toBeNull();
    const callout = calloutDe.componentInstance as GenericCallout;
    expect(callout.tone()).toBe('info');
    expect(callout.density()).toBe('compact');
    expect(callout.live()).toBe(false);
    expect((calloutDe.nativeElement as HTMLElement).textContent).toContain(
      'El curso usa sus reglas tal como están.',
    );

    // Title is plain text with its label, not generic-input
    expect(host.querySelector('.top-row generic-input')).toBeNull();
    expect(host.querySelector('.title-read')?.textContent?.trim()).toBe('Listas enlazadas');
    expect(host.textContent).toContain('Título');

    // Type radio list shows the chosen type and is inert + aria-disabled
    const radioGroup = host.querySelector<HTMLElement>('[role="radiogroup"]')!;
    expect(radioGroup.hasAttribute('inert')).toBe(true);
    expect(radioGroup.getAttribute('aria-disabled')).toBe('true');
    const radios = Array.from(
      host.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
    );
    expect(radios[0].getAttribute('aria-checked')).toBe('false');
    expect(radios[1].getAttribute('aria-checked')).toBe('true');
    radios[0].click();
    fixture.detectChanges();
    expect(hostComponent.type()).toBe('PRACTICAL');

    // Rich text receives readOnly and hides toolbar & counter
    const richText = fixture.debugElement.query(By.directive(ChallengeRichTextFieldComponent))
      .componentInstance as ChallengeRichTextFieldComponent;
    expect(richText.readOnly()).toBe(true);
    expect(host.querySelector<HTMLElement>('app-challenge-rich-text-field .rt-bar')?.hidden).toBe(
      true,
    );
    expect(host.querySelector<HTMLElement>('app-challenge-rich-text-field .rt-count')?.hidden).toBe(
      true,
    );

    // Header actions: «Cambiar» and «Crear uno nuevo» (both secondary), no «Usar uno existente»
    const cardButtons = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .filter(de => !(de.nativeElement as HTMLElement).closest('app-challenge-rich-text-field'));
    expect(host.textContent).not.toContain('Usar uno existente');
    const changeBtn = cardButtons[0].componentInstance as GenericButton;
    const createNewBtn = cardButtons[1].componentInstance as GenericButton;
    const changeIconBtn = cardButtons[2].componentInstance as GenericButton;
    expect(changeBtn.variant()).toBe('secondary');
    expect(createNewBtn.variant()).toBe('secondary');
    expect(changeIconBtn.disabled()).toBe(false);

    (cardButtons[0].nativeElement as HTMLElement).querySelector('button')?.click();
    (cardButtons[1].nativeElement as HTMLElement).querySelector('button')?.click();
    (cardButtons[2].nativeElement as HTMLElement).querySelector('button')?.click();
    expect(hostComponent.changeExistingCount).toBe(1);
    expect(hostComponent.createNewCount).toBe(1);
    expect(hostComponent.changeIconCount).toBe(1);

    // Hiding «Crear uno nuevo» when canCreateNew is false
    hostComponent.canCreateNew.set(false);
    fixture.detectChanges();
    expect(host.textContent).toContain('Cambiar');
    expect(host.textContent).not.toContain('Crear uno nuevo');
  });

  it('shows a spinner in place of fields while loading and keeps the header', async () => {
    const { fixture, host } = await create({
      readOnly: true,
      canCreateNew: true,
      loading: true,
    });

    expect(host.querySelector('h3')?.textContent?.trim()).toBe('Datos del desafío');
    expect(host.textContent).toContain('Cambiar');
    expect(host.textContent).toContain('Crear uno nuevo');
    expect(host.querySelector('.required-legend')).toBeNull();
    expect(host.querySelector('.fields')).toBeNull();

    const spinnerDe = fixture.debugElement.query(By.directive(GenericSpinner));
    expect(spinnerDe).not.toBeNull();
    expect((spinnerDe.componentInstance as GenericSpinner).label()).toBe('Cargando la sección…');
    expect(
      (spinnerDe.nativeElement as HTMLElement)
        .querySelector('[role="status"]')
        ?.getAttribute('aria-label'),
    ).toBe('Cargando la sección…');
  });
});
