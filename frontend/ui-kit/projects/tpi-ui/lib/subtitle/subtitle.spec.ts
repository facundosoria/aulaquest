import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSubtitle } from './subtitle';

describe('GenericSubtitle', () => {
  it('maps legacy tones to the current tone class', () => {
    const fixture = TestBed.createComponent(GenericSubtitle);
    fixture.componentRef.setInput('tone', 'green');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('p').classList.contains('tone-success')).toBe(true);
  });
});
