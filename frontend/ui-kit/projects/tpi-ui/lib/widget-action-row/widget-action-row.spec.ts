import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericWidgetActionRow } from './widget-action-row';

describe('GenericWidgetActionRow', () => {
  it('renders title, subtitle, and right action button with accessible label', () => {
    const fixture = TestBed.createComponent(GenericWidgetActionRow);
    fixture.componentRef.setInput('title', 'TP 3 · Normalización');
    fixture.componentRef.setInput('subtitle', 'Base de Datos I · K2051');
    fixture.componentRef.setInput('actionLabel', 'Corregir');
    fixture.detectChanges();

    let clicked = 0;
    fixture.componentInstance.actionClicked.subscribe(() => clicked++);

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.war-title')?.textContent?.trim()).toBe('TP 3 · Normalización');
    expect(el.querySelector('.war-subtitle')?.textContent?.trim()).toBe('Base de Datos I · K2051');

    const btn = el.querySelector('button')!;
    expect(btn.getAttribute('aria-label')).toBe('Corregir TP 3 · Normalización');
    btn.click();
    expect(clicked).toBe(1);
  });
});
