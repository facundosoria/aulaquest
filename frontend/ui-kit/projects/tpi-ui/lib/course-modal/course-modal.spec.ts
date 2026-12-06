import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCourseModal } from './course-modal';

describe('GenericCourseModal', () => {
  it('does not close when already closed or non-dismissable', () => {
    const fixture = TestBed.createComponent(GenericCourseModal);
    fixture.componentRef.setInput('dismissable', false);
    fixture.detectChanges();
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    fixture.componentInstance.close();
    expect(closed).not.toHaveBeenCalled();
  });

  it('closes open dismissable modals and emits once', () => {
    const fixture = TestBed.createComponent(GenericCourseModal);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    fixture.componentInstance.close();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(closed).toHaveBeenCalledOnce();
  });
});
