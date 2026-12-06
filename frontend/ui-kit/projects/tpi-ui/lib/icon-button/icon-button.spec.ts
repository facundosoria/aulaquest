import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericIconButton } from './icon-button';

@Component({
  imports: [GenericIconButton],
  template: `
    <button genericIconButton aria-label="Uno">x</button>
    <a genericIconButton size="sm" href="/" aria-label="Dos">x</a>
  `,
})
class Host {}

describe('GenericIconButton', () => {
  it('should add the kit class and only mark the small size as sm', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const [button, link] = Array.from<HTMLElement>(
      fixture.nativeElement.querySelectorAll('[genericIconButton]'),
    );
    expect(button.classList).toContain('tpi-icon-btn');
    expect(button.classList).not.toContain('tpi-sm');
    expect(link.classList).toContain('tpi-icon-btn');
    expect(link.classList).toContain('tpi-sm');
  });
});
