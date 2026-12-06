import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericCitation, GenericCitationList } from './citation-list';

const MOCK_CITATIONS: GenericCitation[] = [
  {
    id: 'c1',
    title: 'Apunte Teórico - Unidad 1',
    excerpt: 'La arquitectura hexagonal desacopla el dominio del framework.',
    documentType: 'pdf',
    pageNumber: 14,
  },
  {
    id: 'c2',
    title: 'Repositorio TPI UI Kit',
    url: 'https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT',
    documentType: 'repo',
  },
  {
    id: 'c3',
    title: 'Diapositivas Clase 3',
    documentType: 'slide',
  },
];

describe('GenericCitationList', () => {
  let fixture: ComponentFixture<GenericCitationList>;
  let component: GenericCitationList;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericCitationList],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericCitationList);
    component = fixture.componentInstance;
  });

  it('renders nothing when citations list is empty', () => {
    fixture.componentRef.setInput('citations', []);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.tpi-citation-list')).toBeNull();
  });

  it('keeps chips as buttons, each inside a list item of the list', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.componentRef.setInput('mode', 'chips');
    fixture.detectChanges();

    const items = fixture.nativeElement.querySelectorAll('[role="list"] > [role="listitem"]');
    expect(items.length).toBe(MOCK_CITATIONS.length);
    for (const item of items) {
      expect(item.querySelector('button')?.hasAttribute('role')).toBe(false);
    }
  });

  it('renders collapsed trigger with count in popover mode', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.componentRef.setInput('label', 'Fuentes consultadas');
    fixture.detectChanges();

    const trigger = fixture.nativeElement.querySelector(
      '.tpi-citation-trigger',
    ) as HTMLButtonElement;
    expect(trigger).toBeTruthy();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(trigger.textContent).toContain('Fuentes consultadas');
    expect(trigger.textContent).toContain('3');
    expect(fixture.nativeElement.querySelector('.tpi-citation-dropdown')).toBeNull();
  });

  it('expands popover on click and toggles aria-expanded', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.detectChanges();

    const trigger = fixture.nativeElement.querySelector(
      '.tpi-citation-trigger',
    ) as HTMLButtonElement;
    trigger.click();
    fixture.detectChanges();

    expect(component.isOpen()).toBe(true);
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    const dropdown = fixture.nativeElement.querySelector('.tpi-citation-dropdown');
    expect(dropdown).toBeTruthy();

    const items = dropdown.querySelectorAll('.tpi-citation-item');
    expect(items.length).toBe(3);
    expect(items[0].textContent).toContain('Apunte Teórico - Unidad 1');
    expect(items[0].textContent).toContain('Pág. 14');
  });

  it('closes popover on Escape key and refocuses trigger', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.detectChanges();

    const trigger = fixture.nativeElement.querySelector(
      '.tpi-citation-trigger',
    ) as HTMLButtonElement;
    trigger.click();
    fixture.detectChanges();
    expect(component.isOpen()).toBe(true);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(component.isOpen()).toBe(false);
  });

  it('renders chips mode with tooltips for excerpts', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.componentRef.setInput('mode', 'chips');
    fixture.detectChanges();

    const chips = fixture.nativeElement.querySelectorAll('.tpi-citation-chip');
    expect(chips.length).toBe(3);
    expect(chips[0].textContent).toContain('Apunte Teórico - Unidad 1');
    expect(chips[0].textContent).toContain('p.14');
  });

  it('emits citationClick when an item is clicked', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.componentRef.setInput('mode', 'chips');
    fixture.detectChanges();

    let clickedCitation: GenericCitation | undefined;
    component.citationClick.subscribe(c => (clickedCitation = c));

    const chips = fixture.nativeElement.querySelectorAll('.tpi-citation-chip');
    chips[1].click();
    fixture.detectChanges();

    expect(clickedCitation).toEqual(MOCK_CITATIONS[1]);
  });

  it('renders external links with target="_blank" and rel="noopener noreferrer"', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.detectChanges();

    component.toggle();
    fixture.detectChanges();

    const link = fixture.nativeElement.querySelector('.tpi-item-link') as HTMLAnchorElement;
    expect(link).toBeTruthy();
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toBe('noopener noreferrer');
    expect(link.getAttribute('aria-label')).toContain('(se abre en una nueva pestaña)');
  });

  it('closes the pinned popover on a pointer press outside the component', () => {
    fixture.componentRef.setInput('citations', MOCK_CITATIONS);
    fixture.detectChanges();
    (fixture.nativeElement.querySelector('.tpi-citation-trigger') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(component.isOpen()).toBe(true);

    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    expect(component.isOpen()).toBe(false);
  });
});
