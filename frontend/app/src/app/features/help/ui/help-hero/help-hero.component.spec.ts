import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { HelpHeroComponent } from './help-hero.component';

@Component({
  imports: [HelpHeroComponent],
  template: `
    <app-help-hero [mark]="mark">
      <h1>Title</h1>
      <p>Description</p>
      <span art class="projected-art">art</span>
    </app-help-hero>
  `,
})
class HostComponent {
  mark = false;
}

describe('HelpHeroComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    fixture = TestBed.createComponent(HostComponent);
  });

  it('projects the text and the art', () => {
    fixture.detectChanges();
    expect(host().querySelector('.text h1')?.textContent).toBe('Title');
    expect(host().querySelector('.text p')?.textContent).toBe('Description');
    expect(host().querySelector('.projected-art')).not.toBeNull();
  });

  it('draws the help mark only when asked, hidden from assistive technology', () => {
    fixture.detectChanges();
    expect(host().querySelector('.mark')).toBeNull();
    fixture.componentInstance.mark = true;
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.mark = true;
    fixture.detectChanges();
    expect(host().querySelector('.mark')?.getAttribute('aria-hidden')).toBe('true');
  });
});
