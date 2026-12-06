import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GeneratorSectionComponent } from './generator-section.component';

@Component({
  imports: [GeneratorSectionComponent],
  template: `
    <app-generator-section
      [number]="1"
      heading="Material"
      badge="1 material"
      hint="Elegí el material."
      [collapsible]="collapsible()"
      [forceOpen]="forceOpen()"
    >
      <p class="probe">Lo que se configura</p>
    </app-generator-section>
  `,
})
class HostComponent {
  readonly collapsible = signal(false);
  readonly forceOpen = signal(false);
}

describe('GeneratorSectionComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HostComponent;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function toggle(): HTMLButtonElement | null {
    return root().querySelector<HTMLButtonElement>('generic-disclosure button.toggle');
  }

  function render(collapsible: boolean): void {
    host.collapsible.set(collapsible);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.componentInstance;
  });

  it('is a plain section by default: no disclosure, with its content and hint', () => {
    render(false);

    expect(root().querySelector('generic-disclosure')).toBeNull();
    expect(root().querySelector('h2')?.textContent).toContain('Material');
    expect(root().textContent).toContain('1 material');
    expect(root().textContent).toContain('Elegí el material.');
    expect(root().querySelector('.probe')).not.toBeNull();
  });

  it('shows its content and hint inside the disclosure when it can fold', () => {
    render(true);

    expect(toggle()?.getAttribute('aria-expanded')).toBe('true');
    expect(root().textContent).toContain('1 material');
    expect(root().textContent).toContain('Elegí el material.');
    expect(root().querySelector('generic-disclosure .probe')).not.toBeNull();
  });

  it('folds and unfolds from its header, keeping the content in the page', () => {
    render(true);

    toggle()!.click();
    fixture.detectChanges();

    expect(toggle()?.getAttribute('aria-expanded')).toBe('false');
    // Folded, not removed: what was typed in it stays.
    expect(root().querySelector('.probe')).not.toBeNull();

    toggle()!.click();
    fixture.detectChanges();

    expect(toggle()?.getAttribute('aria-expanded')).toBe('true');
  });

  it('stays open while it has an error to show, whatever the header says', () => {
    render(true);
    toggle()!.click();
    fixture.detectChanges();
    expect(toggle()?.getAttribute('aria-expanded')).toBe('false');

    host.forceOpen.set(true);
    fixture.detectChanges();

    expect(toggle()?.getAttribute('aria-expanded')).toBe('true');
  });
});
