import { Provider, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ComponentAddStore } from './component-add.store';
import { WebStackOption } from './technology-selection.models';

/**
 * Stand-in for `ComponentAddStore` in specs that are not about the capability read: the spec sets
 * the stacks the platform offers and reads how many times the screen asked for them.
 */
export class FakeComponentAddStore {
  readonly stackOptions = signal<readonly WebStackOption[]>([]);
  /** How many times a screen asked for the stack catalog. */
  stackReads = 0;

  openStacks(): void {
    this.stackReads += 1;
  }
}

/** Replaces `ComponentAddStore` with `FakeComponentAddStore` in a component spec. */
export function provideFakeComponentAddStore(): Provider {
  return { provide: ComponentAddStore, useClass: FakeComponentAddStore };
}

/** The fake registered by `provideFakeComponentAddStore`, typed for the signals a spec drives. */
export function fakeComponentAddStore(): FakeComponentAddStore {
  return TestBed.inject(ComponentAddStore) as unknown as FakeComponentAddStore;
}
