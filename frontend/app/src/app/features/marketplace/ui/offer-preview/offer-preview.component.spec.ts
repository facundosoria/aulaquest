import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { By } from '@angular/platform-browser';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CatalogOfferView } from '../catalog-offer/catalog-offer-view';
import { OfferPreviewComponent } from './offer-preview.component';

const VIEW: CatalogOfferView = {
  id: 1,
  name: 'Escudo Rúnico',
  typeLabel: 'Escudo',
  effect: 'Absorbe hasta 2 fallos',
  price: 350,
  tone: 'primary',
  kind: 'shield',
  tier: 2,
  variant: 'default',
  state: 'ACTIVE',
  statusLabel: 'Activa',
  paused: false,
  stock: { text: '8 de 10 disponibles', urgent: false },
  sold: '2 vendidas',
  publicationExpiry: null,
};

describe('OfferPreviewComponent', () => {
  let fixture: ComponentFixture<OfferPreviewComponent>;
  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferPreviewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(OfferPreviewComponent);
  });

  it('asks for a type while there is no offer to draw', () => {
    fixture.detectChanges();

    expect(text()).toContain('Vista previa local del ítem');
    expect(text()).toContain('Elegí un tipo de ítem para ver la tarjeta.');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-market-item-card')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-icon')).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-item-icon')).toBeNull();
  });

  it('draws the student card with stock, never professor facts, and clamps long names (P5)', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.detectChanges();

    expect(text()).toContain('Escudo Rúnico');
    expect(text()).toContain('8 de 10 disponibles');
    expect(text()).not.toContain('2 vendidas');
    expect(text()).not.toContain('Activa');
    expect((fixture.nativeElement as HTMLElement).querySelector('.clamp-name')).not.toBeNull();
  });

  it('passes the picked shape and colour to the animated item preview', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.detectChanges();
    const art = fixture.debugElement.query(By.directive(ItemIcon3dComponent))
      .componentInstance as ItemIcon3dComponent;
    expect(art.kind()).toBe('shield');
    expect(art.tier()).toBe(2);
    expect(art.size()).toBe(52);
    fixture.componentRef.setInput('offer', { ...VIEW, tier: 4, variant: 'emerald' });
    fixture.detectChanges();
    expect(art.tier()).toBe(4);
    expect(art.variant()).toBe('emerald');
  });

  it('puts a muted placeholder where the name is still pending', () => {
    fixture.componentRef.setInput('offer', { ...VIEW, name: '' });
    fixture.componentRef.setInput('namePending', true);
    fixture.detectChanges();

    const heading = (fixture.nativeElement as HTMLElement).querySelector('.item-name');
    expect(heading?.textContent?.trim()).toBe('Nombre pendiente');
    expect(heading?.querySelector('.name-pending')).not.toBeNull();
  });

  it('holds the stock fact back until it is asked for', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.componentRef.setInput('showStock', false);
    fixture.detectChanges();
    expect(text()).not.toContain('8 de 10 disponibles');

    fixture.componentRef.setInput('showStock', true);
    fixture.detectChanges();
    expect(text()).toContain('8 de 10 disponibles');
  });

  it('shows a Comprar action that cannot be pressed', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.detectChanges();

    const buy = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button');
    expect(buy?.textContent).toContain('Comprar');
    expect(buy?.disabled).toBe(true);
  });

  it('prints the description under the card only when there is one', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.desc')).toBeNull();

    fixture.componentRef.setInput('description', 'Te cubre un fallo.');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.desc')?.textContent).toContain(
      'Te cubre un fallo.',
    );
  });

  it('clamps long descriptions by default and toggles their accessible expansion', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.componentRef.setInput('description', 'Long description '.repeat(30));
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const description = element.querySelector<HTMLElement>('.desc');
    const toggle = element.querySelector<HTMLButtonElement>('button[aria-controls]');
    expect(description?.classList.contains('desc-collapsed')).toBe(true);
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    expect(toggle?.getAttribute('aria-controls')).toBe(description?.id);
    expect(toggle?.textContent?.trim()).toBe('Mostrar más');
    expect(toggle?.type).toBe('button');
    toggle?.click();
    fixture.detectChanges();
    expect(toggle?.getAttribute('aria-expanded')).toBe('true');
    expect(toggle?.textContent?.trim()).toBe('Mostrar menos');
    expect(description?.classList.contains('desc-collapsed')).toBe(false);
    toggle?.click();
    fixture.detectChanges();
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
  });

  it('does not clamp short descriptions or show an unnecessary toggle', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.componentRef.setInput('description', 'Short description.');
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.desc')?.classList.contains('desc-collapsed')).toBe(false);
    expect(element.querySelector('button[aria-controls]')).toBeNull();
  });

  it('draws the card paused when the offer is not going live', () => {
    fixture.componentRef.setInput('offer', VIEW);
    fixture.detectChanges();
    const card = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.item');
    expect(card()?.classList).not.toContain('is-paused');

    fixture.componentRef.setInput('paused', true);
    fixture.detectChanges();

    expect(card()?.classList).toContain('is-paused');
    expect(card()?.textContent).not.toContain('Pausada');
  });

  it('renders a full 50-character name without spaces, wrapped instead of clipped', () => {
    const name = 'W'.repeat(50);
    fixture.componentRef.setInput('offer', { ...VIEW, name });
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const heading = element.querySelector('.item-name');
    const card = element.querySelector('app-market-item-card');
    if (!heading || !card) throw new Error('No offer card name');

    expect(heading.textContent?.trim()).toBe(name);
    // The card lets a long unbroken name break anywhere.
    expect(getComputedStyle(card).overflowWrap).toBe('anywhere');
    expect(getComputedStyle(heading).whiteSpace).not.toBe('nowrap');
    expect(getComputedStyle(heading).textOverflow).not.toBe('ellipsis');
    expect(heading.className).not.toMatch(/ellipsis|truncate|clamp/);
  });
});
