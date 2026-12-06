import { ComponentFixture } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericItemIcon } from '@2026-p4-fe/ui';

/** Resolves a `ComponentFixture` or `Element` to its native `HTMLElement`. */
export function elementOf(root: ComponentFixture<unknown> | Element): HTMLElement {
  return root instanceof Element ? (root as HTMLElement) : (root.nativeElement as HTMLElement);
}

/** Test helper: normalized text content, with whitespace collapsed to a single space. */
export function textOf(root: ComponentFixture<unknown> | Element): string {
  return elementOf(root).textContent?.replace(/\s+/g, ' ') ?? '';
}

/**
 * Test helper: the `kind` of every kit item sprite (`GenericItemIcon`) drawn in a fixture, in
 * document order. The kit binds it as an input, so the element has no `kind` attribute to query.
 * @param fixture the fixture to look into
 * @param within optional selector; only sprites inside a matching element count
 */
export function itemIconKinds(fixture: ComponentFixture<unknown>, within?: string): string[] {
  return fixture.debugElement
    .queryAll(By.directive(GenericItemIcon))
    .filter(icon => !within || (icon.nativeElement as HTMLElement).closest(within) !== null)
    .map(icon => (icon.componentInstance as GenericItemIcon).kind());
}
