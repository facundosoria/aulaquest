import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeActorComponent } from './arcade-actor.component';

describe('ArcadeActorComponent', () => {
  let fixture: ComponentFixture<ArcadeActorComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeActorComponent);
    fixture.componentRef.setInput('mode', 'npc');
    fixture.componentRef.setInput('spriteStyle', { 'background-image': 'url(sprite.png)' });
  });

  it('exposes a graded bubble as a named image while keeping the sprite sheet', () => {
    fixture.componentRef.setInput('outcome', 'partial');
    fixture.componentRef.setInput('outcomeLabel', 'Pregunta 1: parcial');
    fixture.componentRef.setInput('bubbleMark', '½');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const bubble = host.querySelector('.bubble');
    expect(bubble?.getAttribute('role')).toBe('img');
    expect(bubble?.getAttribute('aria-label')).toBe('Pregunta 1: parcial');
    expect(bubble?.classList.contains('partial')).toBe(true);
    expect(host.querySelector('.sprite')?.getAttribute('style')).toContain('sprite.png');
  });

  it('pauses an offscreen sprite without removing its state or restarting its DOM node', () => {
    fixture.componentRef.setInput('outcome', 'correct');
    fixture.componentRef.setInput('outcomeLabel', 'Pregunta 1: correcta');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const sprite = host.querySelector<HTMLElement>('.sprite');
    fixture.componentRef.setInput('animated', false);
    fixture.detectChanges();
    expect(sprite?.style.animationPlayState).toBe('paused');
    expect(host.querySelector('.bubble')?.getAttribute('aria-label')).toBe('Pregunta 1: correcta');
    fixture.componentRef.setInput('animated', true);
    fixture.detectChanges();
    expect(host.querySelector('.sprite')).toBe(sprite);
    expect(sprite?.style.animationPlayState).toBe('running');
  });
});
