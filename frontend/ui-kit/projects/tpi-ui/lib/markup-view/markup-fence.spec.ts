import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { GenericMarkupFence } from './markup-fence';
import { GenericMarkupView } from './markup-view';

@Component({
  selector: 'tpi-fence-host',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericMarkupView, GenericMarkupFence],
  template: `
    <generic-markup-view [source]="source()">
      <ng-template genericMarkupFence="mermaid" let-code let-language="language">
        <div class="diagram" [attr.data-language]="language">{{ code }}</div>
      </ng-template>
      <ng-template genericMarkupFence="Mermaid" let-code>
        <div class="duplicate">{{ code }}</div>
      </ng-template>
    </generic-markup-view>
  `,
})
class FenceHost {
  readonly source = input('');
}

function render(source: string): HTMLElement {
  const fixture = TestBed.createComponent(FenceHost);
  fixture.componentRef.setInput('source', source);
  fixture.detectChanges();
  return fixture.nativeElement;
}

describe('GenericMarkupFence', () => {
  it('keeps generic-code-block when there is no template', () => {
    const fixture = TestBed.createComponent(GenericMarkupView);
    fixture.componentRef.setInput('source', '```mermaid\ngraph TD\n```');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('generic-code-block')).not.toBeNull();
  });

  it('renders the template with the code and the language, and only for its language', () => {
    const host = render('```mermaid\ngraph TD\n```\n\n```java\nint a;\n```');
    const diagram = host.querySelector('.diagram');
    expect(diagram?.textContent).toBe('graph TD');
    expect(diagram?.getAttribute('data-language')).toBe('mermaid');
    expect(host.querySelectorAll('generic-code-block')).toHaveLength(1);
    expect(host.querySelector('generic-code-block')?.textContent).toContain('int a;');
  });

  it('matches the language without case and lets the first template win', () => {
    const host = render('```Mermaid\ngraph TD\n```');
    expect(host.querySelector('.diagram')?.getAttribute('data-language')).toBe('Mermaid');
    expect(host.querySelector('.duplicate')).toBeNull();
    expect(host.querySelector('generic-code-block')).toBeNull();
  });

  it('never matches a fence without language', () => {
    const host = render('```\nplain\n```');
    expect(host.querySelector('.diagram')).toBeNull();
    expect(host.querySelector('generic-code-block')).not.toBeNull();
  });

  it('uses the template inside lists and quotes', () => {
    const host = render('- item\n\n  ```mermaid\n  a\n  ```\n\n> ```mermaid\n> b\n> ```');
    expect(host.querySelectorAll('li .diagram')).toHaveLength(1);
    expect(host.querySelectorAll('blockquote .diagram')).toHaveLength(1);
    expect(host.querySelector('generic-code-block')).toBeNull();
  });

  it('hands the code over as text', () => {
    const host = render('```mermaid\n<img src=x onerror=alert(1)>\n```');
    expect(host.querySelector('.diagram img')).toBeNull();
    expect(host.querySelector('.diagram')?.textContent).toBe('<img src=x onerror=alert(1)>');
  });
});
