import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatAudioRecorderComponent } from './chat-audio-recorder.component';

class FakeMediaRecorder {
  static instances = 0;
  static isTypeSupported = (): boolean => true;
  state: 'inactive' | 'recording' = 'inactive';
  ondataavailable: ((event: unknown) => void) | null = null;
  onstop: (() => void) | null = null;
  constructor() {
    FakeMediaRecorder.instances++;
  }
  start(): void {
    this.state = 'recording';
  }
  stop(): void {
    this.state = 'inactive';
    this.onstop?.();
  }
}

describe('ChatAudioRecorderComponent', () => {
  let grant: (stream: MediaStream) => void;
  let stopTrack: ReturnType<typeof vi.fn>;
  let stream: MediaStream;

  beforeEach(() => {
    FakeMediaRecorder.instances = 0;
    stopTrack = vi.fn();
    stream = { getTracks: () => [{ stop: stopTrack }] } as unknown as MediaStream;
    vi.stubGlobal('MediaRecorder', FakeMediaRecorder);
    vi.stubGlobal('navigator', {
      mediaDevices: {
        getUserMedia: vi.fn(
          () =>
            new Promise<MediaStream>(resolve => {
              grant = resolve;
            }),
        ),
      },
    });
    TestBed.configureTestingModule({
      imports: [ChatAudioRecorderComponent],
      providers: [provideSpanishI18n()],
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('records once the microphone is granted', async () => {
    const component = TestBed.createComponent(ChatAudioRecorderComponent).componentInstance;
    const started = component.start();
    grant(stream);
    await started;
    expect(component.phase()).toBe('recording');
    expect(FakeMediaRecorder.instances).toBe(1);
  });

  it('lets the microphone go when it is granted after the recorder closed', async () => {
    const fixture = TestBed.createComponent(ChatAudioRecorderComponent);
    const started = fixture.componentInstance.start();
    fixture.destroy();
    grant(stream);
    await started;
    expect(FakeMediaRecorder.instances).toBe(0);
    expect(stopTrack).toHaveBeenCalled();
  });

  it('lets the microphone go when the take was cancelled while asking for it', async () => {
    const component = TestBed.createComponent(ChatAudioRecorderComponent).componentInstance;
    const started = component.start();
    component.cancel();
    grant(stream);
    await started;
    expect(component.phase()).toBe('idle');
    expect(FakeMediaRecorder.instances).toBe(0);
    expect(stopTrack).toHaveBeenCalled();
  });
});
