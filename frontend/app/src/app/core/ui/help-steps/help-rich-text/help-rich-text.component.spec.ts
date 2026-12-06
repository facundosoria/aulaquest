import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { HelpRichTextComponent } from './help-rich-text.component';

describe('HelpRichTextComponent', () => {
  it('renders bold text and escapes markup', () => {
    const fixture = TestBed.createComponent(HelpRichTextComponent);
    fixture.componentRef.setInput('text', 'a **b** c <script>');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('strong')?.textContent).toBe('b');
    expect(host.querySelector('script')).toBeNull();
    expect(host.textContent).toContain('<script>');
  });
});
