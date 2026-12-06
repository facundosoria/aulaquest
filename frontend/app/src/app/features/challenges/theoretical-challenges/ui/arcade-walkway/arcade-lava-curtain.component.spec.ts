import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ArcadeLavaCurtainComponent, LAVA_CURTAIN_CLOCK } from './arcade-lava-curtain.component';

class TestImage {
  static instances: TestImage[] = [];
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  src = '';
  constructor() {
    TestImage.instances.push(this);
  }
}

describe('Lava curtain playback', () => {
  let fixture: ComponentFixture<ArcadeLavaCurtainComponent>;
  let component: ArcadeLavaCurtainComponent;
  let callbacks: FrameRequestCallback[];
  const clock = {
    request: vi.fn((callback: FrameRequestCallback): number => {
      callbacks.push(callback);
      return callbacks.length;
    }),
    cancel: vi.fn(),
  };
  const flushLoads = async (): Promise<void> => {
    await Promise.resolve();
    await Promise.resolve();
  };
  const step = (time: number): void => {
    const callback = callbacks.shift();
    if (!callback) throw new Error('No queued frame');
    callback(time);
    fixture.detectChanges();
  };
  beforeEach(() => {
    TestImage.instances = [];
    callbacks = [];
    vi.stubGlobal('Image', TestImage);
    clock.request.mockClear();
    clock.cancel.mockClear();
    TestBed.configureTestingModule({
      providers: [{ provide: LAVA_CURTAIN_CLOCK, useValue: clock }],
    });
    fixture = TestBed.createComponent(ArcadeLavaCurtainComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();
  });
  afterEach(() => {
    fixture.destroy();
    vi.unstubAllGlobals();
  });

  it('waits for every PNG before starting at frame 000', async () => {
    expect(TestImage.instances).toHaveLength(54);
    TestImage.instances.slice(0, 53).forEach(image => image.onload?.());
    await flushLoads();
    expect(clock.request).not.toHaveBeenCalled();
    expect(component.running()).toBe(false);
    TestImage.instances[53].onload?.();
    await flushLoads();
    expect(clock.request).toHaveBeenCalledOnce();
    expect(component.frame()).toBe(0);
    step(100);
    expect(component.frame()).toBe(0);
    step(162.5);
    expect(component.frame()).toBe(1);
  });

  it('reports full cover once and clears by 1970 ms using wall time', async () => {
    const covered = vi.fn();
    const finished = vi.fn();
    component.covered.subscribe(covered);
    component.finished.subscribe(finished);
    TestImage.instances.forEach(image => image.onload?.());
    await flushLoads();
    step(0);
    step(1140);
    expect(covered).toHaveBeenCalledOnce();
    expect(finished).not.toHaveBeenCalled();
    step(1725);
    expect(component.frame()).toBe(31);
    step(1970);
    expect(covered).toHaveBeenCalledOnce();
    expect(finished).toHaveBeenCalledOnce();
    expect(component.running()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('img')).toBeNull();
    expect(callbacks).toHaveLength(0);
  });

  it('finishes on schedule independently of delivery and grading', async () => {
    const finished = vi.fn();
    component.finished.subscribe(finished);
    TestImage.instances.forEach(image => image.onload?.());
    await flushLoads();
    step(0);
    step(1970);
    expect(finished).toHaveBeenCalledOnce();
    expect(component.running()).toBe(false);
  });

  it('does not start playback if skipped during loading', async () => {
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();
    TestImage.instances.forEach(image => image.onload?.());
    await flushLoads();
    expect(clock.request).not.toHaveBeenCalled();
    expect(component.running()).toBe(false);
  });

  it('cancels its queued frame if skipped while playing', async () => {
    const covered = vi.fn();
    const finished = vi.fn();
    component.covered.subscribe(covered);
    component.finished.subscribe(finished);
    TestImage.instances.forEach(image => image.onload?.());
    await flushLoads();
    step(0);
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();
    expect(clock.cancel).toHaveBeenCalledOnce();
    expect(component.running()).toBe(false);
    const staleFrame = callbacks.shift();
    staleFrame?.(4000);
    expect(covered).not.toHaveBeenCalled();
    expect(finished).not.toHaveBeenCalled();
  });

  it('finishes safely if any frame fails to load', async () => {
    const finished = vi.fn();
    component.finished.subscribe(finished);
    TestImage.instances[0].onerror?.();
    await flushLoads();
    await flushLoads();
    expect(finished).toHaveBeenCalledOnce();
    expect(clock.request).not.toHaveBeenCalled();
  });
});
