import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericNavbar } from './navbar';

describe('GenericNavbar', () => {
  it('should hide the mobile menu button when there are no items', () => {
    const fixture = TestBed.createComponent(GenericNavbar);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.burger')).toBeNull();
  });

  it('should show the mobile menu button when items are given', () => {
    const fixture = TestBed.createComponent(GenericNavbar);
    fixture.componentRef.setInput('items', [{ id: 'home', label: 'Inicio' }]);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.burger')).not.toBeNull();
  });

  it('should render items with an href as links in the mobile menu', () => {
    const fixture = TestBed.createComponent(GenericNavbar);
    fixture.componentRef.setInput('items', [
      { id: 'home', label: 'Inicio', href: '/inicio' },
      { id: 'help', label: 'Ayuda' },
    ]);
    fixture.componentInstance.toggleMobileMenu();
    fixture.detectChanges();

    const items = fixture.nativeElement.querySelectorAll('.mobile .mobile-item');
    expect(items[0].tagName).toBe('A');
    expect(items[0].getAttribute('href')).toBe('/inicio');
    expect(items[1].tagName).toBe('BUTTON');
  });
});
