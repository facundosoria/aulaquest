import { ComponentFixture, TestBed } from '@angular/core/testing';

import { FormSkeletonComponent, FormSkeletonLayout } from './form-skeleton.component';

describe('FormSkeletonComponent', () => {
  let fixture: ComponentFixture<FormSkeletonComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    fixture = TestBed.createComponent(FormSkeletonComponent);
    fixture.componentRef.setInput('label', 'Cargando…');
    host = fixture.nativeElement as HTMLElement;
  });

  it('announces the loading once and hides the blocks from assistive technology', () => {
    fixture.detectChanges();

    const status = host.querySelector('[role="status"]');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(status?.textContent).toContain('Cargando…');
    host
      .querySelectorAll('generic-skeleton')
      .forEach(block => expect(block.getAttribute('aria-hidden')).toBe('true'));
  });

  const cardsByLayout: [FormSkeletonLayout, number][] = [
    ['split', 2],
    ['form', 1],
    ['editor', 1],
    ['source', 2],
  ];

  for (const [layout, cards] of cardsByLayout) {
    it(`draws the cards of the ${layout} layout`, () => {
      fixture.componentRef.setInput('layout', layout);
      fixture.detectChanges();

      expect(host.querySelectorAll('generic-card').length).toBe(cards);
    });
  }

  it('draws the step strip and the buttons only when asked', () => {
    fixture.detectChanges();
    expect(host.querySelector('app-form-steps-skeleton')).toBeNull();
    expect(host.querySelector('.footer')).toBeNull();

    fixture.componentRef.setInput('showSteps', true);
    fixture.componentRef.setInput('showActions', true);
    fixture.detectChanges();

    expect(host.querySelector('app-form-steps-skeleton')).not.toBeNull();
    expect(host.querySelector('.footer')).not.toBeNull();
  });
});
