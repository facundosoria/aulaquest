import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Mock, afterEach, beforeEach, vi } from 'vitest';

import {
  AttendanceQrReaderComponent,
  QrReaderFailure,
  qrReaderSupported,
} from './attendance-qr-reader.component';

describe('qrReaderSupported', () => {
  function view(overrides: Record<string, unknown>): Window & typeof globalThis {
    return {
      isSecureContext: true,
      BarcodeDetector: class {},
      navigator: { mediaDevices: { getUserMedia: () => Promise.resolve() } },
      ...overrides,
    } as unknown as Window & typeof globalThis;
  }

  it('needs the built-in detector, the camera and a secure page', () => {
    expect(qrReaderSupported(view({}))).toBe(true);
    expect(qrReaderSupported(view({ isSecureContext: false }))).toBe(false);
    expect(qrReaderSupported(view({ navigator: {} }))).toBe(false);
    const withoutDetector = view({});
    delete (withoutDetector as unknown as Record<string, unknown>)['BarcodeDetector'];
    expect(qrReaderSupported(withoutDetector)).toBe(false);
    expect(qrReaderSupported(null)).toBe(false);
  });
});

describe('AttendanceQrReaderComponent', () => {
  let fixture: ComponentFixture<AttendanceQrReaderComponent>;

  it('reports that the browser cannot read codes instead of failing', async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceQrReaderComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceQrReaderComponent);
    const failed = vi.fn<(failure: QrReaderFailure) => void>();
    fixture.componentInstance.failed.subscribe(failed);

    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();
    await fixture.whenStable();

    // jsdom has no BarcodeDetector and no camera.
    expect(failed).toHaveBeenCalledWith('unsupported');
  });
});

describe('AttendanceQrReaderComponent with a camera', () => {
  interface FakeStream {
    getTracks: () => { stop: ReturnType<typeof vi.fn> }[];
    track: { stop: ReturnType<typeof vi.fn> };
  }

  let fixture: ComponentFixture<AttendanceQrReaderComponent>;
  let detected: string[];
  let getUserMedia: Mock<() => Promise<FakeStream>>;
  const secureContext = Object.getOwnPropertyDescriptor(window, 'isSecureContext');

  function stream(): FakeStream {
    const track = { stop: vi.fn() };
    return { getTracks: () => [track], track };
  }

  function shownStream(): unknown {
    return (fixture.nativeElement as HTMLElement).querySelector('video')?.srcObject;
  }

  function turn(active: boolean): void {
    fixture.componentRef.setInput('active', active);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    vi.useFakeTimers();
    detected = [];
    getUserMedia = vi.fn<() => Promise<FakeStream>>();
    Object.defineProperty(window, 'isSecureContext', { configurable: true, value: true });
    Object.defineProperty(navigator, 'mediaDevices', {
      configurable: true,
      value: { getUserMedia },
    });
    vi.stubGlobal(
      'BarcodeDetector',
      class {
        detect(): Promise<{ rawValue: string }[]> {
          return Promise.resolve(detected.map(rawValue => ({ rawValue })));
        }
      },
    );
    vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined);
    vi.spyOn(HTMLMediaElement.prototype, 'readyState', 'get').mockReturnValue(4);
    await TestBed.configureTestingModule({
      imports: [AttendanceQrReaderComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceQrReaderComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    if (secureContext) Object.defineProperty(window, 'isSecureContext', secureContext);
    else delete (window as unknown as Record<string, unknown>)['isSecureContext'];
    delete (navigator as unknown as Record<string, unknown>)['mediaDevices'];
  });

  it('keeps reading after a code and reports a code that stays in sight only once', async () => {
    const camera = stream();
    getUserMedia.mockResolvedValue(camera);
    const scanned = vi.fn<(text: string) => void>();
    fixture.componentInstance.scanned.subscribe(scanned);
    turn(true);
    await vi.advanceTimersByTimeAsync(0);

    detected = ['https://example.test/not-a-pass'];
    await vi.advanceTimersByTimeAsync(250 * 4);
    expect(scanned).toHaveBeenCalledTimes(1);
    expect(camera.track.stop).not.toHaveBeenCalled();

    detected = ['https://example.test/attendance/scanner#c=class-1&p=pass-1'];
    await vi.advanceTimersByTimeAsync(250);
    expect(scanned.mock.calls.at(-1)).toEqual([
      'https://example.test/attendance/scanner#c=class-1&p=pass-1',
    ]);
    expect(scanned).toHaveBeenCalledTimes(2);
  });

  it('drops a camera that arrives after it was turned off and on again', async () => {
    const resolvers: ((value: FakeStream) => void)[] = [];
    getUserMedia.mockImplementation(
      () => new Promise<FakeStream>(resolve => resolvers.push(resolve)),
    );
    turn(true);
    turn(false);
    turn(true);
    expect(getUserMedia).toHaveBeenCalledTimes(2);

    const late = stream();
    const current = stream();
    resolvers[0](late);
    resolvers[1](current);
    await vi.advanceTimersByTimeAsync(0);

    expect(late.track.stop).toHaveBeenCalled();
    expect(current.track.stop).not.toHaveBeenCalled();
    expect(shownStream()).toBe(current);
  });
});
