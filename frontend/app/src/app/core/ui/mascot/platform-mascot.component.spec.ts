import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { GenericMascot } from '@2026-p4-fe/ui';

import type { MascotKind } from '../../mascot/mascot.models';
import { PlatformMascotComponent } from './platform-mascot.component';

@Component({
  imports: [PlatformMascotComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-platform-mascot [kind]="kind()" mood="oops" inline />
  `,
})
class HostComponent {
  readonly kind = signal<MascotKind>('ROBOT');
}

describe('PlatformMascotComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('draws the robot for the ROBOT kind', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    await fixture.whenStable();

    const robot = (fixture.nativeElement as HTMLElement).querySelector('generic-mascot');
    expect(robot).not.toBeNull();
    expect(robot?.querySelector('svg')?.getAttribute('data-kind')).toBe('ROBOT');
  });

  it('draws the mascot the organization picked, whichever the UI kit offers', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.kind.set('DOCKER');
    await fixture.whenStable();

    const drawn = (fixture.nativeElement as HTMLElement).querySelector('generic-mascot svg');
    expect(drawn?.getAttribute('data-kind')).toBe('DOCKER');
  });

  it('draws nothing for NONE', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.kind.set('NONE');
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-mascot')).toBeNull();
  });

  it('forwards the mood and the inline flag to the mascot it draws', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    await fixture.whenStable();

    const mascot = fixture.debugElement.query(
      element => element.componentInstance instanceof GenericMascot,
    ).componentInstance as GenericMascot;
    expect(mascot.mood()).toBe('oops');
    expect(mascot.inline()).toBe(true);
  });

  it('forwards lookAtField to the mascot and ignores it when there is none', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    await fixture.whenStable();
    const wrapper = fixture.debugElement.query(
      element => element.componentInstance instanceof PlatformMascotComponent,
    ).componentInstance as PlatformMascotComponent;
    const mascot = fixture.debugElement.query(
      element => element.componentInstance instanceof GenericMascot,
    ).componentInstance as GenericMascot;
    const spy = vi.spyOn(mascot, 'lookAtField').mockImplementation(() => undefined);
    const field = document.createElement('input');

    wrapper.lookAtField(field);
    expect(spy).toHaveBeenCalledWith(field);

    fixture.componentInstance.kind.set('NONE');
    await fixture.whenStable();
    expect(() => wrapper.lookAtField(field)).not.toThrow();
  });
});
