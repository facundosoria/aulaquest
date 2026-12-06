import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAvatar } from './avatar/avatar';
import { GenericBadge } from './badge/badge';
import { GenericButton } from './button/button';
import { GenericCallout } from './callout/callout';
import { GenericProgress } from './progress/progress';
import { ToastService } from './toast/toast.service';
import { toTone } from './types';

/** The pre-0.5.0 inputs must keep compiling and map to the new look. */
describe('legacy 0.4.x API', () => {
  it('should map legacy tone names', () => {
    expect([toTone('cyan'), toTone('magenta'), toTone('green'), toTone('red')]).toEqual([
      'primary',
      'secondary',
      'success',
      'danger',
    ]);
    expect(toTone('gold')).toBe('gold');
  });

  it('should accept legacy badge tones while solid uses its new distinct appearance', () => {
    const fixture = TestBed.createComponent(GenericBadge);
    fixture.componentRef.setInput('tone', 'green');
    fixture.componentRef.setInput('appearance', 'solid');
    fixture.detectChanges();
    expect(fixture.componentInstance.tone()).toBe('success');
    expect(fixture.componentInstance.appearance()).toBe('solid');
    expect(fixture.nativeElement.querySelector('.tpi-badge-solid.tpi-badge-success')).toBeTruthy();
  });

  it('should accept legacy button variants', () => {
    const fixture = TestBed.createComponent(GenericButton);
    fixture.componentRef.setInput('variant', 'magenta');
    fixture.detectChanges();
    expect(fixture.componentInstance.variant()).toBe('secondary');
  });

  it('should accept legacy callout tones', () => {
    const fixture = TestBed.createComponent(GenericCallout);
    fixture.componentRef.setInput('tone', 'red');
    fixture.detectChanges();
    expect(fixture.componentInstance.tone()).toBe('danger');
    fixture.componentRef.setInput('tone', 'neutral');
    expect(fixture.componentInstance.tone()).toBe('info');
  });

  it('should accept legacy progress and avatar tones', () => {
    const progress = TestBed.createComponent(GenericProgress);
    progress.componentRef.setInput('tone', 'cyan');
    expect(progress.componentInstance.tone()).toBe('primary');

    const avatar = TestBed.createComponent(GenericAvatar);
    avatar.componentRef.setInput('name', 'Ada Lovelace');
    avatar.componentRef.setInput('ring', 'magenta');
    expect(avatar.componentInstance.ring()).toBe('secondary');
  });

  it('should store legacy toast tones as the current kind', () => {
    const service = TestBed.inject(ToastService);
    service.show('Listo', { tone: 'green', duration: 0 });
    service.show('Ojo', { tone: 'gold', duration: 0 });
    expect(service.toasts().map(toast => toast.tone)).toEqual(['success', 'warning']);
    service.clear();
  });
});
