import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSectionCard } from './section-card';

@Component({
  imports: [GenericSectionCard],
  template: `<generic-section-card title="Resources" status="Coming soon" [headingLevel]="2"
    ><p>Projected content</p></generic-section-card
  >`,
})
class SectionHost {}

describe('GenericSectionCard', () => {
  it('preserves the page heading level, availability text and projected content', () => {
    const fixture = TestBed.createComponent(SectionHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('h2')?.textContent).toBe('Resources');
    expect(el.querySelector('h3')).toBeNull();
    expect(el.textContent).toContain('Resources');
    expect(el.textContent).toContain('Coming soon');
    expect(el.textContent).toContain('Projected content');
    expect(el.querySelector('generic-card')).not.toBeNull();
  });

  it('passes fill through to the inner card', () => {
    const fixture = TestBed.createComponent(GenericSectionCard);
    fixture.componentRef.setInput('title', 'Ítems disponibles');
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.classList.contains('is-fill')).toBe(false);
    expect(host.querySelector('generic-card')?.classList.contains('is-fill')).toBe(false);

    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    expect(host.classList.contains('is-fill')).toBe(true);
    expect(host.querySelector('generic-card')?.classList.contains('is-fill')).toBe(true);
  });

  it('passes stack through to the inner card', () => {
    const fixture = TestBed.createComponent(GenericSectionCard);
    fixture.componentRef.setInput('title', 'Últimos movimientos');
    fixture.detectChanges();
    const card = () => fixture.nativeElement.querySelector('.tpi-card') as HTMLElement;
    expect(card().classList).not.toContain('is-stack');
    fixture.componentRef.setInput('stack', true);
    fixture.detectChanges();
    expect(card().classList).toContain('is-stack');
  });

  it('stretches with fill and grows the inner card down its column', () => {
    const fixture = TestBed.createComponent(GenericSectionCard);
    fixture.componentRef.setInput('title', 'Ítems disponibles');
    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    const style = getComputedStyle(host);
    expect(style.alignSelf).toBe('stretch');
    expect(style.flexDirection).toBe('column');
    expect(style.height).not.toBe('100%');
    expect(getComputedStyle(host.querySelector('generic-card') as HTMLElement).flexGrow).toBe('1');
  });

  it('tones the status badge and keeps the status as text', () => {
    const fixture = TestBed.createComponent(GenericSectionCard);
    fixture.componentRef.setInput('title', 'Sección');
    fixture.componentRef.setInput('status', 'Completa');
    fixture.componentRef.setInput('statusTone', 'success');
    fixture.detectChanges();
    const badge = fixture.nativeElement.querySelector('generic-badge') as HTMLElement;
    expect(badge.textContent).toContain('Completa');
    expect(badge.outerHTML).toContain('success');
  });

  it('projects headerEnd content inside the header', () => {
    @Component({
      imports: [GenericSectionCard],
      template: `<generic-section-card title="S"
        ><button headerEnd>Editar</button></generic-section-card
      >`,
    })
    class EndHost {}
    const fixture = TestBed.createComponent(EndHost);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('header button')?.textContent).toBe('Editar');
  });
});
