import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../../../core/services/user-capabilities.service';
import { latched } from './latched-permission';

describe('latched', () => {
  const state = signal<CapabilityLoadState>('ready');
  const granted = signal(true);

  beforeEach(() => {
    state.set('ready');
    granted.set(true);
    TestBed.configureTestingModule({
      providers: [{ provide: UserCapabilitiesService, useValue: { state } }],
    });
  });

  function check(): () => boolean {
    return TestBed.runInInjectionContext(() => latched(() => granted()));
  }

  it('follows the permission while the capabilities are ready', () => {
    const can = check();
    expect(can()).toBe(true);

    granted.set(false);
    expect(can()).toBe(false);

    granted.set(true);
    expect(can()).toBe(true);
  });

  it('keeps the last answer while the capabilities are read again', () => {
    const can = check();
    expect(can()).toBe(true);

    state.set('loading');
    granted.set(false);

    expect(can()).toBe(true);

    state.set('ready');
    expect(can()).toBe(false);
  });

  it('closes when the capabilities fail to load, whatever was granted before', () => {
    const can = check();
    expect(can()).toBe(true);

    state.set('error');

    expect(can()).toBe(false);
  });
});
