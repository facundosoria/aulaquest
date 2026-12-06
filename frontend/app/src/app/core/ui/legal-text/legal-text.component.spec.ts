import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../i18n/i18n-testing';
import { LegalTextComponent } from './legal-text.component';

describe('LegalTextComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
  });

  function render(source: string, topHeadingLevel?: 2 | 3 | 4 | 5 | 6): HTMLElement {
    const fixture = TestBed.createComponent(LegalTextComponent);
    fixture.componentRef.setInput('source', source);
    if (topHeadingLevel) fixture.componentRef.setInput('topHeadingLevel', topHeadingLevel);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders a Markdown link as a real link that says it opens another tab', () => {
    const link = render('Mirá la [política](https://example.org/privacy).').querySelector('a');

    expect(link?.getAttribute('href')).toBe('https://example.org/privacy');
    expect(link?.getAttribute('target')).toBe('_blank');
    expect(link?.textContent).toContain('política');
    expect(link?.textContent).toContain('legalText.newTab');
  });

  it('never gives a javascript: link an href', () => {
    const host = render('[clic](javascript:alert(1))');

    expect(host.querySelector('a')).toBeNull();
    expect(host.textContent).toContain('clic');
  });

  it('shows raw HTML as text instead of inserting it', () => {
    const host = render('<img src="x" onerror="alert(1)">');

    expect(host.querySelector('img')).toBeNull();
  });

  it('places a first-level heading below the drawer title by default', () => {
    const host = render('# Términos');

    expect(host.querySelector('h1')).toBeNull();
    expect(host.querySelector('h3')?.textContent).toContain('Términos');
  });

  it('follows the requested heading level', () => {
    expect(render('# Términos', 4).querySelector('h4')).not.toBeNull();
  });

  it('keeps a clause title and its text on separate lines', () => {
    const host = render('Objeto\nEsta plataforma es educativa.');

    expect(host.querySelector('br')).not.toBeNull();
  });
});
