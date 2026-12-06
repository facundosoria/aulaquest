import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { GenericMarketHero } from './market-hero';

@Component({
  imports: [GenericMarketHero],
  template: `
    <generic-market-hero tag="Destacado" title="Espada" tone="gold" [count]="3" [(index)]="index">
      <span heroArt class="art-slot">art</span>
      <span heroValue class="value-slot">120</span>
      <button heroAction class="action-slot">Comprar</button>
      <div heroAside class="aside-slot">panel</div>
    </generic-market-hero>
  `,
})
class Host {
  readonly index = signal(0);
}

describe('GenericMarketHero', () => {
  function render() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture;
  }

  it('renders tag, title and projected slots', () => {
    const el: HTMLElement = render().nativeElement;
    expect(el.querySelector('.tag')?.textContent).toContain('Destacado');
    expect(el.querySelector('.title')?.textContent).toBe('Espada');
    for (const c of ['.art-slot', '.value-slot', '.action-slot', '.aside-slot']) {
      expect(el.querySelector(c)).not.toBeNull();
    }
  });

  it('uses a section labelled by the title without a redundant region role', () => {
    const el: HTMLElement = render().nativeElement;
    const region = el.querySelector('section.hero') as HTMLElement;
    const title = el.querySelector('.title') as HTMLElement;
    expect(title.id).not.toBe('');
    expect(region.getAttribute('aria-labelledby')).toBe(title.id);
    expect(region.hasAttribute('role')).toBe(false);
  });

  it('generates distinct title ids across instances via uniqueId', () => {
    const first = TestBed.createComponent(GenericMarketHero);
    first.componentRef.setInput('title', 'Uno');
    first.detectChanges();
    const second = TestBed.createComponent(GenericMarketHero);
    second.componentRef.setInput('title', 'Dos');
    second.detectChanges();
    expect(first.nativeElement.querySelector('.title').id).not.toBe(
      second.nativeElement.querySelector('.title').id,
    );
  });

  it('hides the decorative circles', () => {
    const el: HTMLElement = render().nativeElement;
    const circles = el.querySelectorAll('.circle');
    expect(circles.length).toBe(2);
    circles.forEach(c => expect(c.getAttribute('aria-hidden')).toBe('true'));
  });

  it('renders accessible dots with aria-current and customizable dotLabel', () => {
    const fixture = TestBed.createComponent(GenericMarketHero);
    fixture.componentRef.setInput('title', 'Featured');
    fixture.componentRef.setInput('count', 3);
    fixture.detectChanges();
    const dots = () =>
      fixture.nativeElement.querySelectorAll('.dot') as NodeListOf<HTMLButtonElement>;
    expect(dots().length).toBe(3);
    expect(dots()[0].tagName).toBe('BUTTON');
    expect(dots()[1].getAttribute('aria-label')).toBe('Destacado 2 de 3');
    expect(dots()[0].getAttribute('aria-current')).toBe('true');
    expect(dots()[1].hasAttribute('aria-current')).toBe(false);

    fixture.componentRef.setInput('dotLabel', 'Featured {index} of {total}');
    fixture.detectChanges();
    expect(dots()[1].getAttribute('aria-label')).toBe('Featured 2 of 3');

    fixture.componentRef.setInput(
      'dotLabel',
      (i: number, total: number) => `Slide ${i + 1}/${total}`,
    );
    fixture.detectChanges();
    expect(dots()[2].getAttribute('aria-label')).toBe('Slide 3/3');
  });

  it('click on a dot updates the index', () => {
    const fixture = render();
    const dots = fixture.nativeElement.querySelectorAll('.dot') as NodeListOf<HTMLButtonElement>;
    dots[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.index()).toBe(2);
    expect(dots[2].getAttribute('aria-current')).toBe('true');
  });

  it('renders no dots without a carousel', () => {
    const fixture = TestBed.createComponent(GenericMarketHero);
    fixture.componentRef.setInput('title', 'Solo');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.dots')).toBeNull();
  });

  it('only reserves the art and aside grid columns when those regions have content', () => {
    const css = readFileSync('projects/tpi-ui/lib/market-hero/market-hero.css', 'utf8') as string;
    expect(css).toContain('.hero:has(> .art:not(:empty))');
    expect(css).toContain('.hero:has(> .aside > *)');
    expect(css).toContain('--text-muted: var(--hero-fg);');
  });
});
