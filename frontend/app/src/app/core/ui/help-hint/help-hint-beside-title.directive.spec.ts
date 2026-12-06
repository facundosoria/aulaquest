import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { HelpHintBesideTitleDirective } from './help-hint-beside-title.directive';

@Component({
  standalone: true,
  imports: [HelpHintBesideTitleDirective],
  template: `
    <div class="wrap">
      <details>
        <summary>
          <h2><span class="title">Versiones</span></h2>
        </summary>
      </details>
      <span class="hint" appHelpHintBesideTitle></span>
    </div>
  `,
})
class HostComponent {}

@Component({
  standalone: true,
  imports: [HelpHintBesideTitleDirective],
  template: `
    <div class="wrap">
      <span class="hint" appHelpHintBesideTitle></span>
    </div>
  `,
})
class NoTitleHostComponent {}

@Component({
  standalone: true,
  imports: [HelpHintBesideTitleDirective],
  template: `
    <div class="wrap">
      <span class="field-label">Código</span>
      <span class="hint" appHelpHintBesideTitle=".field-label"></span>
    </div>
  `,
})
class LabelHostComponent {}

function rect(left: number, top: number, width: number, height: number): DOMRect {
  return {
    left,
    top,
    width,
    height,
    right: left + width,
    bottom: top + height,
    x: left,
    y: top,
    toJSON: () => ({}),
  };
}

describe('HelpHintBesideTitleDirective', () => {
  it('lays the hint over the header, right after the end of the title, once it knows where that is', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    const root = fixture.nativeElement as HTMLElement;
    const wrap = root.querySelector<HTMLElement>('.wrap');
    const title = root.querySelector<HTMLElement>('.title');
    // jsdom does not lay anything out: say where the box and the title are.
    wrap!.getBoundingClientRect = () => rect(10, 20, 400, 200);
    title!.getClientRects = () => [rect(50, 30, 80, 20)] as unknown as DOMRectList;

    fixture.detectChanges();
    await fixture.whenStable();

    const hint = root.querySelector<HTMLElement>('.hint');
    expect(hint?.style.left).toBe('120px');
    // 10px below the box's top, plus half of the title's 20px height (the hint measures 0 here).
    expect(hint?.style.top).toBe('20px');
    expect(hint?.style.visibility).toBe('visible');
  });

  it('can follow another text, such as the label of a field, when given its selector', async () => {
    const fixture = TestBed.createComponent(LabelHostComponent);
    const root = fixture.nativeElement as HTMLElement;
    const wrap = root.querySelector<HTMLElement>('.wrap');
    const label = root.querySelector<HTMLElement>('.field-label');
    wrap!.getBoundingClientRect = () => rect(10, 20, 400, 200);
    label!.getClientRects = () => [rect(10, 20, 60, 20)] as unknown as DOMRectList;

    fixture.detectChanges();
    await fixture.whenStable();

    const hint = root.querySelector<HTMLElement>('.hint');
    // Right at the end of the label's text, not at the far edge of the field.
    expect(hint?.style.left).toBe('60px');
    expect(hint?.style.visibility).toBe('visible');
  });

  it('stays hidden when the sibling has no disclosure title to follow', async () => {
    const fixture = TestBed.createComponent(NoTitleHostComponent);
    fixture.detectChanges();
    await fixture.whenStable();

    const hint = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.hint');
    expect(hint?.style.visibility).toBe('');
  });
});
