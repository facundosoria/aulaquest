import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { SaveBarComponent } from './save-bar.component';

describe('SaveBarComponent', () => {
  let fixture: ComponentFixture<SaveBarComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [SaveBarComponent] });
    fixture = TestBed.createComponent(SaveBarComponent);
    fixture.componentRef.setInput('label', '2 cambios sin guardar');
    fixture.componentRef.setInput('discardLabel', 'Descartar');
    fixture.componentRef.setInput('saveLabel', 'Guardar');
    fixture.detectChanges();
  });

  function buttons(): HTMLElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    );
  }

  it('shows how many changes are waiting and both actions', () => {
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('[role="region"]')?.getAttribute('aria-label')).toBe(
      '2 cambios sin guardar',
    );
    expect(buttons().map(button => button.textContent?.trim())).toEqual(['Descartar', 'Guardar']);
  });

  it('emits the discard and save actions', () => {
    const events: string[] = [];
    fixture.componentInstance.discarded.subscribe(() => events.push('discarded'));
    fixture.componentInstance.saved.subscribe(() => events.push('saved'));

    buttons()[0].dispatchEvent(new Event('click'));
    buttons()[1].dispatchEvent(new Event('click'));

    expect(events).toEqual(['discarded', 'saved']);
  });
});
