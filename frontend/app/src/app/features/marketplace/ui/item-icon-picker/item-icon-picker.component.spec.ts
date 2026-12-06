import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  CHEST_ICON_KINDS,
  CHEST_ICON_NAME_KEYS,
  pickableChestVariants,
} from '../../data-access/chest-icon';
import { pickableIconVariants } from '../../data-access/item-icon';
import { ItemIconPickerComponent } from './item-icon-picker.component';

describe('ItemIconPickerComponent', () => {
  let fixture: ComponentFixture<ItemIconPickerComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** The popover's trigger button, which wraps the icon slot. */
  const slot = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('generic-popover button');
  /** The floating panel, rendered by the overlay at the end of the document. */
  const panel = (): HTMLElement | null =>
    document.querySelector<HTMLElement>('.cdk-overlay-container [role="dialog"]');
  const groups = (): HTMLElement[] =>
    Array.from(panel()?.querySelectorAll<HTMLElement>('[role="radiogroup"]') ?? []);
  /** Text of the element a group's `aria-labelledby` points to. */
  const groupName = (group: HTMLElement): string | undefined =>
    document.getElementById(group.getAttribute('aria-labelledby') ?? '')?.textContent?.trim();
  const options = (row: 0 | 1): HTMLButtonElement[] =>
    Array.from(groups()[row]?.querySelectorAll<HTMLButtonElement>('.icon-choice') ?? []);
  const art = (element: Element | null | undefined): string =>
    element?.querySelector('generic-item-icon svg')?.innerHTML ?? '';

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function openPanel(): Promise<void> {
    slot()?.focus();
    slot()?.click();
    await settle();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ItemIconPickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ItemIconPickerComponent);
    fixture.componentRef.setInput('kind', 'heart');
    fixture.componentRef.setInput('maxShape', 3);
    fixture.componentRef.setInput('variants', pickableIconVariants('LIFE'));
    fixture.componentRef.setInput('shape', 2);
    fixture.componentRef.setInput('variant', 'default');
    fixture.detectChanges();
  });

  afterEach(() => {
    document.querySelector('.cdk-overlay-container')?.replaceChildren();
  });

  it('shows the current icon on a closed popover trigger that names its shape and colour', () => {
    expect(slot()?.getAttribute('aria-label')).toBe('Cambiar ícono (actual: forma 2, Clásico)');
    expect(slot()?.getAttribute('aria-haspopup')).toBe('dialog');
    expect(slot()?.getAttribute('aria-expanded')).toBe('false');
    expect(art(slot())).not.toBe('');
    expect(panel()).toBeNull();
  });

  it('opens a Forma row with every shape and a Color row with the given colours', async () => {
    await openPanel();

    expect(panel()?.getAttribute('aria-label')).toBe('Elegí el ícono');
    expect(panel()?.textContent).toContain('Se guarda con la oferta');
    expect(groups().map(groupName)).toEqual(['Forma', 'Color']);
    expect(options(0).map(button => button.textContent?.trim())).toEqual([
      'Forma 1',
      'Forma 2',
      'Forma 3',
    ]);
    expect(options(1).map(button => button.textContent?.trim())).toEqual([
      'Clásico',
      'Azul',
      'Amatista',
      'Ámbar',
      'Esmeralda',
    ]);
    expect(panel()?.contains(document.activeElement)).toBe(true);
  });

  it('draws every shape with the picked colour and every colour at the picked shape', async () => {
    fixture.componentRef.setInput('variant', 'emerald');
    await openPanel();

    // The heart's red becomes the emerald ramp in every shape option.
    expect(options(0).every(button => art(button).includes('#1f9a55'))).toBe(true);
    // The emerald colour option draws the same shape and colour as the slot.
    expect(art(options(1)[4])).toBe(art(slot()));
    expect(art(options(0)[1])).toBe(art(slot()));
    expect(art(options(0)[0])).not.toBe(art(slot()));
  });

  it('makes each row a radio group with one checked option and one tab stop', async () => {
    fixture.componentRef.setInput('variant', 'azure');
    await openPanel();
    const labels = (row: 0 | 1, test: (button: HTMLButtonElement) => boolean): string[] =>
      options(row)
        .filter(test)
        .map(button => button.textContent?.trim() ?? '');

    expect([...options(0), ...options(1)].every(b => b.getAttribute('role') === 'radio')).toBe(
      true,
    );
    expect(labels(0, b => b.getAttribute('aria-checked') === 'true')).toEqual(['Forma 2']);
    expect(labels(1, b => b.getAttribute('aria-checked') === 'true')).toEqual(['Azul']);
    expect(labels(0, b => b.tabIndex === 0)).toEqual(['Forma 2']);
    expect(labels(1, b => b.tabIndex === 0)).toEqual(['Azul']);
  });

  it('puts the keyboard on the picked shape when it opens, so the arrows work at once (#14228)', async () => {
    await openPanel();
    await settle();

    expect(document.activeElement).toBe(options(0)[1]);
  });

  it('draws one kind per shape and lines up six columns when the kit has a kind for each', async () => {
    fixture.componentRef.setInput('kind', 'chest');
    fixture.componentRef.setInput('shapeKinds', CHEST_ICON_KINDS);
    fixture.componentRef.setInput('variants', pickableChestVariants(2));
    await openPanel();

    const shapes = options(0).map(option => art(option));

    expect(shapes.length).toBe(6);
    expect(new Set(shapes).size).toBe(6);
    expect(options(1).length).toBe(6);
    expect(panel()?.querySelector('.icon-panel')?.classList).toContain('has-six-columns');
  });

  it('names a shape only for assistive tech and the tooltip when it has a name', async () => {
    fixture.componentRef.setInput('kind', 'chest');
    fixture.componentRef.setInput('shapeKinds', CHEST_ICON_KINDS);
    fixture.componentRef.setInput('shapeNameKeys', CHEST_ICON_NAME_KEYS);
    await openPanel();

    expect(options(0).map(option => option.getAttribute('aria-label'))).toEqual([
      'Cofre Clásico',
      'Cofre Barato',
      'Cofre de Hierro',
      'Cofre de Esmeralda',
      'Cofre de Monedas',
      'Cofre de Vidas',
    ]);
    expect(options(0).some(option => option.textContent?.includes('Forma'))).toBe(false);
    expect(slot()?.getAttribute('aria-label')).toContain('Cofre Barato');
  });

  it('says the name of a shape only after the pointer rests on it, and waits again next time', async () => {
    const tip = (): string | undefined =>
      document.querySelector('[role="tooltip"]')?.textContent?.trim();
    const enter = (element: Element): void => {
      element.dispatchEvent(new Event('pointerenter'));
      element.dispatchEvent(new MouseEvent('mouseenter'));
    };
    const rest = async (ms: number): Promise<void> => {
      await new Promise(resolve => setTimeout(resolve, ms));
      await settle();
    };
    fixture.componentRef.setInput('kind', 'chest');
    fixture.componentRef.setInput('shapeKinds', CHEST_ICON_KINDS);
    fixture.componentRef.setInput('shapeNameKeys', CHEST_ICON_NAME_KEYS);
    await openPanel();
    const host = panel()?.querySelectorAll('.choice-tip')[3] as HTMLElement;

    enter(host);
    await settle();
    expect(tip()).toBeUndefined();

    await rest(550);
    expect(tip()).toBe('Cofre de Esmeralda');

    host.dispatchEvent(new Event('pointerleave'));
    host.dispatchEvent(new MouseEvent('mouseleave'));
    await rest(200);
    expect(tip()).toBeUndefined();

    enter(host);
    await settle();
    expect(tip()).toBeUndefined();
  });

  it('shows the note it is given', async () => {
    fixture.componentRef.setInput('noteKey', 'marketplace.chests.iconNote');
    await openPanel();

    expect(panel()?.querySelector('.panel-note')?.textContent?.trim()).toBe(
      'Se guarda con el cofre y es el que ven los alumnos en la tienda.',
    );
  });

  it('gives each picker its own row title ids', async () => {
    await openPanel();
    const first = groups().map(group => group.getAttribute('aria-labelledby'));
    document.querySelector('.cdk-overlay-container')?.replaceChildren();
    fixture = TestBed.createComponent(ItemIconPickerComponent);
    fixture.componentRef.setInput('kind', 'shield');
    fixture.detectChanges();
    await openPanel();
    const second = groups().map(group => group.getAttribute('aria-labelledby'));

    expect(second.every(id => !!id && !first.includes(id))).toBe(true);
  });

  it('puts the tab stop on the first colour when the picked one is not offered', async () => {
    fixture.componentRef.setInput('variant', 'crimson');
    await openPanel();

    expect(
      options(1)
        .filter(b => b.tabIndex === 0)
        .map(b => b.textContent?.trim()),
    ).toEqual(['Clásico']);
  });

  it('moves and picks with the arrow keys, wrapping, and with Home and End', async () => {
    const shapes: number[] = [];
    const variants: string[] = [];
    fixture.componentInstance.shapeSelect.subscribe(shape => shapes.push(shape));
    fixture.componentInstance.variantSelect.subscribe(variant => variants.push(variant));
    await openPanel();
    const press = (button: HTMLButtonElement | undefined, key: string): void => {
      button?.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    };

    press(options(0)[1], 'ArrowRight');
    press(options(0)[2], 'ArrowDown');
    press(options(0)[0], 'ArrowLeft');
    press(options(1)[0], 'End');
    press(options(1)[4], 'Home');
    press(options(1)[0], 'a');

    expect(shapes).toEqual([3, 1, 3]);
    expect(variants).toEqual(['emerald', 'default']);
    expect(document.activeElement).toBe(options(1)[0]);
  });

  it('emits the picked shape and colour and keeps the popover open', async () => {
    const shapes: number[] = [];
    const variants: string[] = [];
    fixture.componentInstance.shapeSelect.subscribe(shape => shapes.push(shape));
    fixture.componentInstance.variantSelect.subscribe(variant => variants.push(variant));
    await openPanel();

    options(0)[2]?.click();
    await settle();
    options(1)[3]?.click();
    await settle();

    expect(shapes).toEqual([3]);
    expect(variants).toEqual(['amber']);
    expect(panel()).not.toBeNull();
    expect(slot()?.getAttribute('aria-expanded')).toBe('true');
  });

  it('closes with Escape and returns the focus to the slot', async () => {
    await openPanel();
    options(1)[2]?.focus();

    document.activeElement?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    await settle();

    expect(panel()).toBeNull();
    expect(document.activeElement).toBe(slot());
  });

  it('lines both rows up in five columns', async () => {
    await openPanel();

    const grids = Array.from(panel()?.querySelectorAll<HTMLElement>('.icon-grid') ?? []);
    expect(grids.length).toBe(2);
    expect(grids.map(grid => getComputedStyle(grid).gridTemplateColumns)).toEqual([
      'repeat(5, minmax(0, 1fr))',
      'repeat(5, minmax(0, 1fr))',
    ]);
  });

  it('offers four shapes for a shield', async () => {
    fixture.componentRef.setInput('kind', 'shield');
    fixture.componentRef.setInput('maxShape', 4);
    fixture.componentRef.setInput('variants', pickableIconVariants('SHIELD'));
    fixture.detectChanges();
    await openPanel();

    expect(options(0).length).toBe(4);
    expect(options(1).map(button => button.textContent?.trim())).not.toContain('Azul');
    expect(options(1).map(button => button.textContent?.trim())).toContain('Carmesí');
  });

  it('uses the kit button styling for every option and the kit trigger for the slot', async () => {
    await openPanel();

    expect(slot()?.classList).toContain('tpi-popover-trigger');
    expect(
      [...options(0), ...options(1)].every(button => button.classList.contains('tpi-btn')),
    ).toBe(true);
  });
});
