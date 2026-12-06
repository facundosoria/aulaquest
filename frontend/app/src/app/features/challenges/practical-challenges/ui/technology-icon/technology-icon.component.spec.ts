import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { TechnologyIconComponent } from './technology-icon.component';

function renderIcon(id: string): HTMLElement {
  const fixture = TestBed.createComponent(TechnologyIconComponent);
  fixture.componentRef.setInput('technologyId', id);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('TechnologyIconComponent', () => {
  it('shows the decorative SVG of a known technology', () => {
    const root = renderIcon('java');
    const img = root.querySelector('img')!;
    expect(img.getAttribute('src')).toBe('assets/icons/tech/java.svg');
    expect(root.querySelector('.icon-frame')?.getAttribute('aria-hidden')).toBe('true');
    expect(img.getAttribute('alt')).toBe('');
  });

  it('uses the same monochrome database symbol for SQL and H2', () => {
    for (const id of ['sql-query', 'h2']) {
      const root = renderIcon(id);
      expect(root.querySelector('.database-icon')).not.toBeNull();
      expect(root.querySelector('img')).toBeNull();
    }
  });

  it('falls back to the generic code icon for an unknown id', () => {
    expect(renderIcon('rust').querySelector('img')?.getAttribute('src')).toBe(
      'assets/icons/tech/generic.svg',
    );
  });
});
