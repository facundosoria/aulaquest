import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericMoreLink } from './more-link';

describe('GenericMoreLink', () => {
  it('renders "+ N más" and emits clicked on button press', () => {
    const fixture = TestBed.createComponent(GenericMoreLink);
    fixture.componentRef.setInput('count', 3);
    fixture.detectChanges();

    let calls = 0;
    fixture.componentInstance.clicked.subscribe(() => calls++);

    const btn = (fixture.nativeElement as HTMLElement).querySelector('button')!;
    expect(btn.textContent?.trim()).toBe('+ 3 más');
    btn.click();
    expect(calls).toBe(1);
  });

  it('hides when count is 0 and no label is provided', () => {
    const fixture = TestBed.createComponent(GenericMoreLink);
    fixture.componentRef.setInput('count', 0);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.ml-link')).toBeNull();
  });
});
