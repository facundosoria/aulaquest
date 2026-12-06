import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericDisclosure } from './disclosure';

describe('disclosure accent indicator', () => {
  const css = readFileSync('projects/tpi-ui/lib/disclosure/disclosure.css', 'utf8') as string;
  const ruleBody = (selector: string): string => {
    const at = css.indexOf(`${selector} {`);
    expect(at, `${selector} in disclosure.css`).toBeGreaterThanOrEqual(0);
    return css.slice(css.indexOf('{', at) + 1, css.indexOf('}', at));
  };

  it('draws an inset bar in the accent on the direct header only', () => {
    expect(ruleBody('.has-accent > .head')).toMatch(
      /box-shadow:\s*inset 4px 0 0 var\(--disclosure-accent\)/,
    );
  });

  it('takes no layout space, so the header does not shift', () => {
    const body = ruleBody('.has-accent > .head');
    expect(body).not.toMatch(/\b(border|padding|margin)/);
  });

  it('separates the accent from the surface with a contrasting edge', () => {
    expect(ruleBody('.has-accent > .head')).toMatch(
      /box-shadow:[^;]*inset 5px 0 0 var\(--text-primary\)/,
    );
  });

  it('applies has-accent class and sets the --disclosure-accent custom property for a light accent', () => {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Test Section');
    fixture.componentRef.setInput('accent', '#ffffff');
    fixture.detectChanges();

    const root: HTMLElement = fixture.nativeElement.querySelector('.shell');
    expect(root.classList.contains('has-accent')).toBe(true);
    expect(root.style.getPropertyValue('--disclosure-accent')).toBe('#ffffff');
  });
});
