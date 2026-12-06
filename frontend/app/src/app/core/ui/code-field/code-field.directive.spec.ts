import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { GenericInput } from '@2026-p4-fe/ui';

import { CodeFieldDirective } from './code-field.directive';

@Component({
  imports: [CodeFieldDirective, GenericInput],
  template: `
    <generic-input
      [appCodeField]="digit"
      [maxlength]="6"
      [value]="value()"
      (valueChange)="value.set($event)"
    />
  `,
})
class HostComponent {
  readonly digit = /\d/;
  readonly value = signal('');
}

describe('CodeFieldDirective', () => {
  let fixture: ComponentFixture<HostComponent>;
  let input: HTMLInputElement;

  /** Sends what a keystroke or a paste sends before the browser applies it. */
  function insert(data: string, inputType = 'insertText'): boolean {
    const event = new InputEvent('beforeinput', {
      data,
      inputType,
      bubbles: true,
      cancelable: true,
    });
    input.dispatchEvent(event);
    if (!event.defaultPrevented) input.value += data;
    return event.defaultPrevented;
  }

  function create(): void {
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    input = (fixture.nativeElement as HTMLElement).querySelector('input')!;
  }

  it('blocks a letter, so it never enters the field', () => {
    create();

    expect(insert('a')).toBe(true);
    expect(input.value).toBe('');
  });

  it('lets a digit through untouched', () => {
    create();

    expect(insert('4')).toBe(false);
    expect(input.value).toBe('4');
  });

  it('cleans a pasted code with a space or a hyphen', () => {
    create();

    insert('123 456', 'insertFromPaste');
    expect(input.value).toBe('123456');
    expect(fixture.componentInstance.value()).toBe('123456');
  });

  it('cleans a pasted code that carries hyphens and letters', () => {
    create();

    insert('12-3a4-56', 'insertFromPaste');
    expect(input.value).toBe('123456');
  });

  it('cuts a pasted code to the length of the field', () => {
    create();

    insert('12 345 678', 'insertFromPaste');
    expect(input.value).toBe('123456');
  });

  it('does not touch an insertion with nothing to clean', () => {
    create();

    expect(insert('123456', 'insertFromPaste')).toBe(false);
  });
});
