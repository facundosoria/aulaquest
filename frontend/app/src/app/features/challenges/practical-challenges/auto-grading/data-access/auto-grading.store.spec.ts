import '@angular/compiler';
import { HttpErrorResponse, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { Injector, ResourceStatus, computed, signal, untracked } from '@angular/core';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Observable, Subject, Subscription, of, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../../core/interceptors/case-converter.interceptor';

import { GradingProfilesWire, GradingProfileWire, SANDBOX_API_PATH } from './auto-grading.models';
import { FORM_CANONICAL_V1_YAML } from './compile/form-canonical-v1.golden';
import { AutoGradingStore, gradingProfilesEndpoint, validOptions } from './auto-grading.store';

class FakeHttpGenericService {
  lastEndpoint?: string;
  lastOptions?: RequestOptions;
  lastRequestFn?: () => string | HttpResourceRequest | undefined;
  readonly reloadSpy = vi.fn();
  private response$: Observable<unknown> = of({ profiles: [] });

  setResponse(response$: Observable<unknown>): void {
    this.response$ = response$;
  }

  /** Bodies of the validation POSTs; their answers never arrive unless a test sends them. */
  readonly posts: unknown[] = [];

  post<T>(_endpoint: string, body: unknown): Observable<T> {
    this.posts.push(body);
    return new Subject<T>();
  }

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.lastEndpoint = endpoint;
    this.lastOptions = options;
    return this.response$ as Observable<T>;
  }

  resource<T>(
    requestFn: () => string | HttpResourceRequest | undefined,
  ): Pick<
    HttpResourceRef<T | undefined>,
    'value' | 'status' | 'isLoading' | 'error' | 'reload' | 'hasValue'
  > {
    this.lastRequestFn = requestFn;
    const valueSig = signal<T | undefined>(undefined, { equal: () => false });
    const statusSig = signal<ResourceStatus>('idle');
    const errorSig = signal<Error | undefined>(undefined);
    const hasValueSig = signal(false);
    let activeSub: Subscription | null = null;
    let wasEnabled = false;

    const startFetch = (req: string | HttpResourceRequest): void => {
      activeSub?.unsubscribe();
      statusSig.set('loading');
      errorSig.set(undefined);

      const endpoint = typeof req === 'string' ? req : req.url;
      const options: RequestOptions | undefined =
        typeof req === 'string' ? undefined : { context: req.context };

      activeSub = this.get<T>(endpoint, options).subscribe({
        next: val => {
          valueSig.set(val);
          hasValueSig.set(true);
          statusSig.set('resolved');
        },
        error: (err: unknown) => {
          errorSig.set(err instanceof Error ? err : new Error(String(err)));
          hasValueSig.set(false);
          statusSig.set('error');
        },
      });
    };

    const sync = (): void => {
      const req = requestFn();
      untracked(() => {
        if (!req) {
          if (wasEnabled) {
            wasEnabled = false;
            activeSub?.unsubscribe();
            activeSub = null;
            valueSig.set(undefined);
            hasValueSig.set(false);
            errorSig.set(undefined);
            statusSig.set('idle');
          }
          return;
        }
        if (!wasEnabled) {
          wasEnabled = true;
          startFetch(req);
        }
      });
    };

    const status = computed((): ResourceStatus => {
      sync();
      return statusSig();
    });
    const isLoading = computed((): boolean => {
      const currentStatus = status();
      return currentStatus === 'loading' || currentStatus === 'reloading';
    });
    const error = computed((): Error | undefined => {
      sync();
      return errorSig();
    });
    const value = computed((): T | undefined => {
      sync();
      return valueSig();
    });
    const hasValue = (): boolean => {
      sync();
      return hasValueSig();
    };
    const reload = (): boolean => {
      this.reloadSpy();
      sync();
      const currentStatus = statusSig();
      if (currentStatus === 'idle' || currentStatus === 'loading') {
        return false;
      }
      const req = requestFn();
      if (!req) {
        return false;
      }
      untracked(() => startFetch(req));
      return true;
    };

    return {
      value: value as HttpResourceRef<T | undefined>['value'],
      status,
      isLoading,
      error,
      reload,
      hasValue: hasValue as HttpResourceRef<T | undefined>['hasValue'],
    };
  }
}

const SAMPLE_WIRE_PAYLOAD: GradingProfilesWire = {
  profiles: [
    {
      id: 'java21-junit',
      display_name: 'Java 21 + JUnit 5',
      image: 'registro.example.invalid/aulaquest/ms-sandbox-java21-runner@sha256:ebc3',
      desktop_toolchain_image: null,
      card_types: [
        {
          id: 'methods',
          label: 'Métodos específicos de una clase',
          selectors: [
            {
              field: 'classes',
              label: 'Clase',
              format: 'java-binary-name',
              min: 1,
              max: 1,
            },
          ],
        },
      ],
      limits: {
        default_timeout_sec: 120,
        max_timeout_sec: 120,
        timeout_options_sec: [30, 60, 120],
        default_memory_mb: 1024,
        max_memory_mb: 1024,
        memory_options_mb: [256, 512, 1024],
      },
    },
    {
      id: 'python3-pytest',
      display_name: 'Python 3 + PyTest',
      image: 'registro.example.invalid/aulaquest/ms-sandbox-python3-runner@sha256:abcd',
      desktop_toolchain_image: null,
      card_types: [],
      limits: {
        default_timeout_sec: 30,
        max_timeout_sec: 60,
        timeout_options_sec: [10, 30, 60],
        default_memory_mb: 256,
        max_memory_mb: 512,
        memory_options_mb: [256, 512],
      },
    },
  ],
};

describe('AutoGradingStore (without TestBed)', () => {
  let fakeHttp: FakeHttpGenericService;
  let store: InstanceType<typeof AutoGradingStore>;

  beforeEach(() => {
    fakeHttp = new FakeHttpGenericService();
    const injector = Injector.create({
      providers: [AutoGradingStore, { provide: HttpGenericService, useValue: fakeHttp }],
    });
    store = injector.get(AutoGradingStore);
  });

  it('starts with initial idle state', () => {
    expect(store.profiles()).toEqual([]);
    expect(store.profilesStatus()).toBe('idle');
    expect(store.selectedProfileId()).toBeNull();
    expect(store.timeoutSec()).toBeNull();
    expect(store.memoryMb()).toBeNull();
    expect(store.selectedProfile()).toBeNull();
    expect(store.timeoutOptions()).toEqual([]);
    expect(store.memoryOptions()).toEqual([]);
  });
  it('never selects a Java profile for a JavaScript challenge', () => {
    const node_profile = {
      ...SAMPLE_WIRE_PAYLOAD.profiles[0],
      id: 'node22-vitest',
      display_name: 'Node / Vitest',
    };
    fakeHttp.setResponse(of({ profiles: [...SAMPLE_WIRE_PAYLOAD.profiles, node_profile] }));
    store.setLanguage('JAVASCRIPT');
    store.loadProfiles();
    expect(store.profilesStatus()).toBe('loaded');
    expect(store.profiles().map(profile => profile.id)).toEqual(['node22-vitest']);
    expect(store.selectedProfileId()).toBe('node22-vitest');
  });

  it('keeps only the .NET profile for a C# challenge', () => {
    const dotnet_profile = {
      ...SAMPLE_WIRE_PAYLOAD.profiles[0],
      id: 'dotnet10-mstest',
      display_name: '.NET 10 + MSTest',
    };
    const node_profile = { ...SAMPLE_WIRE_PAYLOAD.profiles[0], id: 'node22-vitest' };
    fakeHttp.setResponse(
      of({ profiles: [...SAMPLE_WIRE_PAYLOAD.profiles, node_profile, dotnet_profile] }),
    );
    store.setLanguage('CSHARP');
    store.loadProfiles();
    expect(store.profilesStatus()).toBe('loaded');
    expect(store.profiles().map(profile => profile.id)).toEqual(['dotnet10-mstest']);
    expect(store.selectedProfileId()).toBe('dotnet10-mstest');
  });

  it('keeps every profile for a Java challenge', () => {
    const dotnet_profile = { ...SAMPLE_WIRE_PAYLOAD.profiles[0], id: 'dotnet10-mstest' };
    fakeHttp.setResponse(of({ profiles: [...SAMPLE_WIRE_PAYLOAD.profiles, dotnet_profile] }));
    store.setLanguage('JAVA');
    store.loadProfiles();
    expect(store.profiles().map(profile => profile.id)).toEqual([
      'java21-junit',
      'python3-pytest',
      'dotnet10-mstest',
    ]);
  });

  it('1. happy load: loads profiles and picks the first profile with its defaults', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));

    store.loadProfiles();

    // The resource is lazy: reading the status is what starts the request, as the page does.
    expect(store.profilesStatus()).toBe('loaded');
    expect(fakeHttp.lastEndpoint).toBe(gradingProfilesEndpoint());
    expect(gradingProfilesEndpoint()).toBe(`${SANDBOX_API_PATH}/grading/profiles`);
    expect(fakeHttp.lastOptions?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    // The page explains a failure in its callout: the interceptor must not toast it too.
    expect(fakeHttp.lastOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    expect(store.profiles().length).toBe(2);
    expect(store.selectedProfileId()).toBe('java21-junit');
    expect(store.timeoutSec()).toBe(120);
    expect(store.memoryMb()).toBe(1024);
    expect(store.selectedProfile()?.id).toBe('java21-junit');
    expect(store.timeoutOptions()).toEqual([30, 60, 120]);
    expect(store.memoryOptions()).toEqual([256, 512, 1024]);
  });

  it('2. empty list: leaves profilesStatus as loaded and selectedProfileId null', () => {
    fakeHttp.setResponse(of({ profiles: [] }));

    store.loadProfiles();

    expect(store.profilesStatus()).toBe('loaded');
    expect(store.profiles()).toEqual([]);
    expect(store.selectedProfileId()).toBeNull();
    expect(store.timeoutSec()).toBeNull();
    expect(store.memoryMb()).toBeNull();
    expect(store.selectedProfile()).toBeNull();
    expect(store.timeoutOptions()).toEqual([]);
    expect(store.memoryOptions()).toEqual([]);
  });

  it('3. HTTP error: sets profilesStatus to error and preserves previously loaded state', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();
    expect(store.profiles().length).toBe(2);

    fakeHttp.setResponse(throwError(() => new Error('Server connection lost')));
    store.loadProfiles();

    expect(store.profilesStatus()).toBe('error');
    expect(store.profiles().length).toBe(2);
    expect(store.selectedProfileId()).toBe('java21-junit');
    expect(store.timeoutSec()).toBe(120);
    expect(store.memoryMb()).toBe(1024);
  });

  it('4. selectProfile with limits invalid for new profile: resets to new profile defaults', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    // Initial is java21-junit with timeout=120, memory=1024.
    // python3-pytest options are timeout [10, 30, 60], memory [256, 512].
    // Neither 120 nor 1024 is an option in python3-pytest.
    store.selectProfile('python3-pytest');

    expect(store.selectedProfileId()).toBe('python3-pytest');
    expect(store.timeoutSec()).toBe(30); // python3-pytest default
    expect(store.memoryMb()).toBe(256); // python3-pytest default
  });

  it('5. selectProfile with limits valid for both profiles: keeps them', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    // java21-junit: timeouts [30, 60, 120], memory [256, 512, 1024]
    // python3-pytest: timeouts [10, 30, 60], memory [256, 512]
    // Common limits: timeout 60 and memory 512 exist in both.
    store.setTimeoutSec(60);
    store.setMemoryMb(512);

    expect(store.timeoutSec()).toBe(60);
    expect(store.memoryMb()).toBe(512);

    store.selectProfile('python3-pytest');

    expect(store.selectedProfileId()).toBe('python3-pytest');
    expect(store.timeoutSec()).toBe(60); // kept!
    expect(store.memoryMb()).toBe(512); // kept!
  });

  it('6. setTimeoutSec and setMemoryMb ignore values that are not integers inside 1..max', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    // Current timeout is 120 (max), current memory is 1024 (max)
    for (const bad of [0, -5, 121, 45.5, Number.NaN]) {
      store.setTimeoutSec(bad);
      expect(store.timeoutSec()).toBe(120);
    }
    for (const bad of [0, -1, 1025, 999.9, Number.NaN]) {
      store.setMemoryMb(bad);
      expect(store.memoryMb()).toBe(1024);
    }
  });

  it('6b. setTimeoutSec and setMemoryMb accept a custom integer up to the profile maximum', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    store.setTimeoutSec(45);
    store.setMemoryMb(999);
    expect(store.timeoutSec()).toBe(45);
    expect(store.memoryMb()).toBe(999);

    store.setTimeoutSec(1);
    store.setMemoryMb(1);
    expect(store.timeoutSec()).toBe(1);
    expect(store.memoryMb()).toBe(1);
  });

  it('6c. a custom value is kept when the new profile still allows it and reset when it does not', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    // python3-pytest: max timeout 60 s, max memory 512 MB
    store.setTimeoutSec(45);
    store.setMemoryMb(300);
    store.selectProfile('python3-pytest');
    expect(store.timeoutSec()).toBe(45);
    expect(store.memoryMb()).toBe(300);

    store.selectProfile('java21-junit');
    store.setTimeoutSec(100);
    store.setMemoryMb(900);
    store.selectProfile('python3-pytest');
    expect(store.timeoutSec()).toBe(30); // profile default
    expect(store.memoryMb()).toBe(256); // profile default
  });

  it('7. timeoutOptions and memoryOptions never exceed maximum limits', () => {
    const wireWithOverflow: GradingProfilesWire = {
      profiles: [
        {
          id: 'capped-profile',
          display_name: 'Capped Profile',
          image: 'capped-image',
          desktop_toolchain_image: null,
          card_types: [],
          limits: {
            default_timeout_sec: 30,
            max_timeout_sec: 60,
            timeout_options_sec: [10, 30, 60, 120, 240],
            default_memory_mb: 256,
            max_memory_mb: 512,
            memory_options_mb: [128, 256, 512, 1024, 2048],
          },
        },
      ],
    };

    fakeHttp.setResponse(of(wireWithOverflow));
    store.loadProfiles();

    expect(store.timeoutOptions()).toEqual([10, 30, 60]);
    expect(store.memoryOptions()).toEqual([128, 256, 512]);
  });

  it('8. a second loadProfiles() does not duplicate state and preserves active selection', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    store.selectProfile('python3-pytest');
    expect(store.selectedProfileId()).toBe('python3-pytest');

    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    expect(store.profiles().length).toBe(2);
    expect(store.selectedProfileId()).toBe('python3-pytest');
  });

  it('9. reset() restores the store to its initial state', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    expect(store.profiles().length).toBe(2);
    expect(store.selectedProfileId()).toBe('java21-junit');

    store.reset();

    expect(store.profiles()).toEqual([]);
    expect(store.profilesStatus()).toBe('idle');
    expect(store.selectedProfileId()).toBeNull();
    expect(store.timeoutSec()).toBeNull();
    expect(store.memoryMb()).toBeNull();
    expect(store.selectedProfile()).toBeNull();
    expect(store.timeoutOptions()).toEqual([]);
    expect(store.memoryOptions()).toEqual([]);
  });

  it('10. selectProfile with unknown id is ignored', () => {
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    store.loadProfiles();

    expect(store.selectedProfileId()).toBe('java21-junit');

    store.selectProfile('non-existent-profile');

    expect(store.selectedProfileId()).toBe('java21-junit');
    expect(store.timeoutSec()).toBe(120);
    expect(store.memoryMb()).toBe(1024);
  });

  describe('challenge A then challenge B (point 1)', () => {
    it('B opens with the first profile and its defaults, not the profile and limits chosen on A', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      // Challenge A: the user picks the second profile and a custom limit.
      store.selectProfile('python3-pytest');
      store.setTimeoutSec(60);
      store.setMemoryMb(512);
      expect(store.selectedProfileId()).toBe('python3-pytest');

      // Challenge B: the page resets the store and loads again.
      store.reset();
      store.loadProfiles();

      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(120);
      expect(store.memoryMb()).toBe(1024);
    });

    it('drops a response from challenge A that arrives after reset()', () => {
      const pending = new Subject<unknown>();
      fakeHttp.setResponse(pending.asObservable());
      store.loadProfiles();
      expect(store.profilesStatus()).toBe('loading');

      store.reset();
      pending.next(SAMPLE_WIRE_PAYLOAD);

      expect(store.profilesStatus()).toBe('idle');
      expect(store.profiles()).toEqual([]);
      expect(store.selectedProfileId()).toBeNull();
    });
  });

  describe('in-flight guard and limits re-validation on reload (point 2)', () => {
    it('ignores loadProfiles() when status is already loading', () => {
      const pending = new Subject<unknown>();
      fakeHttp.setResponse(pending.asObservable());
      const getSpy = vi.spyOn(fakeHttp, 'get');

      store.loadProfiles();
      expect(store.profilesStatus()).toBe('loading');
      expect(getSpy).toHaveBeenCalledTimes(1);

      store.loadProfiles();
      expect(getSpy).toHaveBeenCalledTimes(1);
    });

    it('re-validates limits against reloaded profile options and falls back if they no longer fit', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');
      store.setTimeoutSec(120);
      store.setMemoryMb(1024);
      expect(store.timeoutSec()).toBe(120);
      expect(store.memoryMb()).toBe(1024);

      const updatedPayload: GradingProfilesWire = {
        profiles: [
          {
            ...SAMPLE_WIRE_PAYLOAD.profiles[0],
            limits: {
              default_timeout_sec: 60,
              max_timeout_sec: 60,
              timeout_options_sec: [30, 60],
              default_memory_mb: 512,
              max_memory_mb: 512,
              memory_options_mb: [256, 512],
            },
          },
        ],
      };
      fakeHttp.setResponse(of(updatedPayload));
      store.loadProfiles();

      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(60);
      expect(store.memoryMb()).toBe(512);
    });
  });

  describe('default limits validation against filtered options (point 3)', () => {
    it('falls back to the first valid option when defaultTimeoutSec or defaultMemoryMb is not in the options', () => {
      const payloadWithInvalidDefaults: GradingProfilesWire = {
        profiles: [
          {
            id: 'custom-runner',
            display_name: 'Custom Runner',
            image: 'ghcr.io/example/custom@sha256:1111',
            desktop_toolchain_image: null,
            card_types: [],
            limits: {
              default_timeout_sec: 45,
              max_timeout_sec: 120,
              timeout_options_sec: [30, 60, 120],
              default_memory_mb: 768,
              max_memory_mb: 1024,
              memory_options_mb: [256, 512, 1024],
            },
          },
        ],
      };

      fakeHttp.setResponse(of(payloadWithInvalidDefaults));
      store.loadProfiles();

      expect(store.selectedProfileId()).toBe('custom-runner');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
    });

    it('falls back to first valid option when selecting a profile whose defaults are not in the options', () => {
      const payload: GradingProfilesWire = {
        profiles: [
          SAMPLE_WIRE_PAYLOAD.profiles[0],
          {
            id: 'second-runner',
            display_name: 'Second Runner',
            image: 'ghcr.io/example/second@sha256:2222',
            desktop_toolchain_image: null,
            card_types: [],
            limits: {
              default_timeout_sec: 45,
              max_timeout_sec: 60,
              timeout_options_sec: [30, 60],
              default_memory_mb: 768,
              max_memory_mb: 512,
              memory_options_mb: [256, 512],
            },
          },
        ],
      };

      fakeHttp.setResponse(of(payload));
      store.loadProfiles();

      store.selectProfile('second-runner');
      expect(store.selectedProfileId()).toBe('second-runner');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
    });
  });

  describe('validOptions helper (point 4)', () => {
    it('filters out options that exceed max value', () => {
      expect(validOptions([10, 30, 60, 120], 60)).toEqual([10, 30, 60]);
      expect(validOptions([256, 512, 1024], 512)).toEqual([256, 512]);
      expect(validOptions([], 100)).toEqual([]);
    });
  });

  describe('mapping error handling (point 5)', () => {
    it('sets profilesStatus to error if mapping throws in next callback', () => {
      const corruptWire = {
        get profiles() {
          throw new Error('Mapping corrupted');
        },
      } as unknown as GradingProfilesWire;
      fakeHttp.setResponse(of(corruptWire));
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('error');
    });

    it('sets profilesStatus to error when a payload has missing limits', () => {
      const wireWithoutLimits = {
        profiles: [
          {
            id: 'broken-profile',
            display_name: 'Broken Profile',
            image: 'ghcr.io/example/broken@sha256:0000',
            desktop_toolchain_image: null,
            card_types: [],
            limits: undefined,
          },
        ],
      } as unknown as GradingProfilesWire;
      fakeHttp.setResponse(of(wireWithoutLimits));
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('error');
    });
  });

  describe('resource lifecycle', () => {
    it('starts disabled (request function returns undefined) and reset() disables the request again', () => {
      expect(fakeHttp.lastRequestFn?.()).toBeUndefined();

      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();

      const activeRequest = fakeHttp.lastRequestFn?.() as HttpResourceRequest | undefined;
      expect(activeRequest?.url).toBe(gradingProfilesEndpoint());
      expect(activeRequest?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);

      store.reset();

      expect(fakeHttp.lastRequestFn?.()).toBeUndefined();
      expect(store.profilesStatus()).toBe('idle');
    });

    it('a rapid double loadProfiles() makes only one request', () => {
      const pending = new Subject<unknown>();
      fakeHttp.setResponse(pending.asObservable());
      const getSpy = vi.spyOn(fakeHttp, 'get');

      store.loadProfiles();
      store.loadProfiles();

      expect(getSpy).toHaveBeenCalledTimes(1);
      expect(store.profilesStatus()).toBe('loading');

      pending.next(SAMPLE_WIRE_PAYLOAD);
      expect(store.profilesStatus()).toBe('loaded');
      expect(store.profiles().length).toBe(2);
    });

    it('reloads the resource when retrying after an error', () => {
      fakeHttp.setResponse(throwError(() => new Error('Network error')));
      store.loadProfiles();
      expect(store.profilesStatus()).toBe('error');
      expect(fakeHttp.reloadSpy).not.toHaveBeenCalled();

      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();

      expect(fakeHttp.reloadSpy).toHaveBeenCalledTimes(1);
      expect(store.profilesStatus()).toBe('loaded');
      expect(store.profiles().length).toBe(2);
      expect(store.selectedProfileId()).toBe('java21-junit');
    });
  });

  describe('grading YAML initialization', () => {
    const VALID_PYTHON_YAML = `
schemaVersion: 1
profile: python3-pytest
limits:
  timeoutSec: 30
  memoryMb: 256
`;

    it('initializes selection from gradingYaml when valid profile and limits are present', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(VALID_PYTHON_YAML);
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('loaded');
      expect(store.selectedProfileId()).toBe('python3-pytest');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
      expect(store.selectedProfile()?.id).toBe('python3-pytest');
    });

    it('allows passing gradingYaml directly into loadProfiles(yaml)', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles(VALID_PYTHON_YAML);

      expect(store.profilesStatus()).toBe('loaded');
      expect(store.selectedProfileId()).toBe('python3-pytest');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
    });

    it('falls back to first catalog profile when gradingYaml contains unknown profile', () => {
      const UNKNOWN_PROFILE_YAML = `
schemaVersion: 1
profile: rust-cargo
limits:
  timeoutSec: 30
  memoryMb: 256
`;
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(UNKNOWN_PROFILE_YAML);
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('loaded');
      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(120);
      expect(store.memoryMb()).toBe(1024);
    });

    it('falls back to default behaviour without throwing when gradingYaml has invalid syntax', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(': [invalid yaml @#$');
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('loaded');
      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(120);
      expect(store.memoryMb()).toBe(1024);
    });

    it('falls back to profile limits when limits in gradingYaml are invalid for that profile', () => {
      const INVALID_LIMITS_YAML = `
schemaVersion: 1
profile: python3-pytest
limits:
  timeoutSec: 999
  memoryMb: 999
`;
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(INVALID_LIMITS_YAML);
      store.loadProfiles();

      expect(store.profilesStatus()).toBe('loaded');
      expect(store.selectedProfileId()).toBe('python3-pytest');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
    });

    it('updates selection immediately when applyGradingYaml is called after profiles loaded', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.selectedProfileId()).toBe('java21-junit');

      store.applyGradingYaml(VALID_PYTHON_YAML);

      expect(store.selectedProfileId()).toBe('python3-pytest');
      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(256);
    });

    it('clears stored gradingYaml on reset()', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(VALID_PYTHON_YAML);
      store.loadProfiles();
      expect(store.selectedProfileId()).toBe('python3-pytest');

      store.reset();
      store.loadProfiles();

      expect(store.selectedProfileId()).toBe('java21-junit');
    });

    it('resets selection to profile defaults when gradingYaml changes to baseline text without a profile', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(120);

      store.setTimeoutSec(30);
      expect(store.timeoutSec()).toBe(30);

      const BASELINE_WITHOUT_PROFILE = 'schemaVersion: 1\nsuites: []\n';
      store.applyGradingYaml(BASELINE_WITHOUT_PROFILE);

      expect(store.selectedProfileId()).toBe('java21-junit');
      expect(store.timeoutSec()).toBe(120);
      expect(store.memoryMb()).toBe(1024);
    });

    it('sets yamlInvalid to true when gradingYaml cannot be parsed and clears it when valid', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.yamlInvalid()).toBe(false);

      store.applyGradingYaml(': [invalid yaml syntax');
      expect(store.yamlInvalid()).toBe(true);

      store.applyGradingYaml('schemaVersion: 1\nprofile: java21-junit\n');
      expect(store.yamlInvalid()).toBe(false);
    });

    it('keeps the line of the first YAML error, and clears it once the file is valid', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.yamlErrorLine()).toBeNull();

      store.applyGradingYaml('schemaVersion: 1\nlimits:\n  timeoutSec: 60\n memoryMb: 512\n');
      expect(store.yamlErrorLine()).toBe(4);

      store.applyGradingYaml('- list item 1\n- list item 2\n');
      expect(store.yamlInvalid()).toBe(true);
      expect(store.yamlErrorLine()).toBeNull();

      store.applyGradingYaml('schemaVersion: 1\nprofile: java21-junit\n');
      expect(store.yamlErrorLine()).toBeNull();
    });

    it('sets yamlInvalid to true when gradingYaml root is not a mapping', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.yamlInvalid()).toBe(false);

      store.applyGradingYaml('- list item 1\n- list item 2\n');
      expect(store.yamlInvalid()).toBe(true);
    });

    it('clears yamlInvalid on reset()', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.applyGradingYaml(': [invalid yaml syntax');
      store.loadProfiles();
      expect(store.yamlInvalid()).toBe(true);

      store.reset();
      expect(store.yamlInvalid()).toBe(false);
    });
  });

  it('applyGradingYaml loads the suites as cards', () => {
    store.applyGradingYaml(FORM_CANONICAL_V1_YAML);

    expect(store.cards().map(card => card.id)).toEqual([
      'base-tests',
      'complex-graphs',
      'stress-suite',
    ]);
    expect(store.cards()[1].scoring).toBe('all_or_nothing');
    expect(store.cards()[1].visibility).toBe('score');
    expect(store.suitesUnsupported()).toBe(false);
  });

  it('applyGradingYaml flags suites the cards cannot represent and loads no cards', () => {
    store.applyGradingYaml(FORM_CANONICAL_V1_YAML);

    store.applyGradingYaml(SEVERAL_CLASSES_YAML);

    expect(store.cards()).toEqual([]);
    expect(store.suitesUnsupported()).toBe(true);
  });

  it('reset clears the loaded cards and the unsupported flag', () => {
    store.applyGradingYaml(SEVERAL_CLASSES_YAML);

    store.reset();

    expect(store.cards()).toEqual([]);
    expect(store.suitesUnsupported()).toBe(false);
  });
});

describe('AutoGradingStore profile minimums', () => {
  const profileWire = (
    id: string,
    min: { timeout?: number; memory?: number },
  ): GradingProfileWire => ({
    ...SAMPLE_WIRE_PAYLOAD.profiles[0],
    id,
    display_name: id,
    limits: {
      default_timeout_sec: 60,
      max_timeout_sec: 120,
      ...(min.timeout === undefined ? {} : { min_timeout_sec: min.timeout }),
      timeout_options_sec: [5, 10, 30, 60, 120],
      default_memory_mb: 512,
      max_memory_mb: 1024,
      ...(min.memory === undefined ? {} : { min_memory_mb: min.memory }),
      memory_options_mb: [128, 256, 320, 512, 1024],
    },
  });
  let fakeHttp: FakeHttpGenericService;
  let store: InstanceType<typeof AutoGradingStore>;

  beforeEach(() => {
    fakeHttp = new FakeHttpGenericService();
    const injector = Injector.create({
      providers: [AutoGradingStore, { provide: HttpGenericService, useValue: fakeHttp }],
    });
    store = injector.get(AutoGradingStore);
  });

  it('does not offer options below the profile minimum', () => {
    fakeHttp.setResponse(
      of({ profiles: [profileWire('java21-spring', { timeout: 30, memory: 320 })] }),
    );
    store.loadProfiles();

    expect(store.timeoutOptions()).toEqual([30, 60, 120]);
    expect(store.memoryOptions()).toEqual([320, 512, 1024]);
  });

  it('offers every option up to the maximum when the profile has no minimum', () => {
    fakeHttp.setResponse(of({ profiles: [profileWire('legacy', {})] }));
    store.loadProfiles();

    expect(store.timeoutOptions()).toEqual([5, 10, 30, 60, 120]);
    expect(store.memoryOptions()).toEqual([128, 256, 320, 512, 1024]);
  });

  it('ignores a custom value below the profile minimum and accepts one equal to it', () => {
    fakeHttp.setResponse(
      of({ profiles: [profileWire('java21-spring', { timeout: 30, memory: 320 })] }),
    );
    store.loadProfiles();

    store.setTimeoutSec(10);
    store.setMemoryMb(256);

    expect(store.timeoutSec()).toBe(60);
    expect(store.memoryMb()).toBe(512);

    store.setTimeoutSec(30);
    store.setMemoryMb(320);

    expect(store.timeoutSec()).toBe(30);
    expect(store.memoryMb()).toBe(320);
  });

  it('re-checks the current values against the new profile minimum on profile change', () => {
    fakeHttp.setResponse(
      of({
        profiles: [
          profileWire('java21-junit', { timeout: 5, memory: 256 }),
          profileWire('java21-spring', { timeout: 30, memory: 320 }),
        ],
      }),
    );
    store.loadProfiles();
    store.setTimeoutSec(10);
    store.setMemoryMb(256);

    store.selectProfile('java21-spring');

    expect(store.timeoutSec()).toBe(60);
    expect(store.memoryMb()).toBe(512);
  });

  it('keeps the current values on profile change when they meet the new minimum', () => {
    fakeHttp.setResponse(
      of({
        profiles: [
          profileWire('java21-junit', { timeout: 5, memory: 256 }),
          profileWire('java21-spring', { timeout: 30, memory: 320 }),
        ],
      }),
    );
    store.loadProfiles();
    store.setTimeoutSec(45);
    store.setMemoryMb(400);

    store.selectProfile('java21-spring');

    expect(store.timeoutSec()).toBe(45);
    expect(store.memoryMb()).toBe(400);
  });

  describe('saved limits below the profile minimum', () => {
    const savedYaml = (timeoutSec: number, memoryMb: number): string =>
      `schemaVersion: 1
profile: java21-spring
limits:
  timeoutSec: ${timeoutSec}
  memoryMb: ${memoryMb}
`;

    beforeEach(() => {
      fakeHttp.setResponse(
        of({ profiles: [profileWire('java21-spring', { timeout: 30, memory: 320 })] }),
      );
    });

    it('raises the saved values to the defaults and flags the notice', () => {
      store.loadProfiles(savedYaml(10, 256));

      expect(store.timeoutSec()).toBe(60);
      expect(store.memoryMb()).toBe(512);
      expect(store.limitsRaised()).toBe(true);
    });

    it('flags the notice when only one saved value is below the minimum', () => {
      store.loadProfiles(savedYaml(10, 512));

      expect(store.timeoutSec()).toBe(60);
      expect(store.memoryMb()).toBe(512);
      expect(store.limitsRaised()).toBe(true);
    });

    it('keeps saved values at or above the minimum without a notice', () => {
      store.loadProfiles(savedYaml(30, 320));

      expect(store.timeoutSec()).toBe(30);
      expect(store.memoryMb()).toBe(320);
      expect(store.limitsRaised()).toBe(false);
    });

    it('clears the notice once the teacher picks a value', () => {
      store.loadProfiles(savedYaml(10, 256));

      store.setTimeoutSec(45);

      expect(store.limitsRaised()).toBe(false);
    });
  });
});

describe('AutoGradingStore validation wiring (HU-8.3-T9)', () => {
  let fakeHttp: FakeHttpGenericService;
  let store: InstanceType<typeof AutoGradingStore>;

  beforeEach(() => {
    vi.useFakeTimers();
    fakeHttp = new FakeHttpGenericService();
    fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    const injector = Injector.create({
      providers: [AutoGradingStore, { provide: HttpGenericService, useValue: fakeHttp }],
    });
    store = injector.get(AutoGradingStore);
    store.loadProfiles();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('validates the text applyGradingYaml loaded, without validating on load', () => {
    store.applyGradingYaml(ONE_SUITE_YAML);
    vi.advanceTimersByTime(5000);

    expect(fakeHttp.posts).toEqual([]);

    store.validateGradingYaml();

    expect(fakeHttp.posts).toEqual([{ grading_config: ONE_SUITE_YAML }]);
  });

  it('auto-validates a change when the cards and the file have no local errors', () => {
    store.applyGradingYaml(ONE_SUITE_YAML);
    const changed = ONE_SUITE_YAML.replace('Base', 'Base 2');

    store.gradingYamlChanged(changed);
    vi.advanceTimersByTime(1000);

    expect(fakeHttp.posts).toEqual([{ grading_config: changed }]);
  });

  it('does not auto-validate while a card has a local error', () => {
    store.applyGradingYaml(ONE_SUITE_YAML);
    store.updateCard(store.cards()[0].uid, { points: null });

    store.gradingYamlChanged('changed');
    vi.advanceTimersByTime(5000);

    expect(fakeHttp.posts).toEqual([]);
  });

  it('does not auto-validate an invalid file', () => {
    store.applyGradingYaml(': [invalid yaml');
    expect(store.yamlInvalid()).toBe(true);

    store.gradingYamlChanged(': [invalid yaml 2');
    vi.advanceTimersByTime(5000);

    expect(fakeHttp.posts).toEqual([]);
  });

  it('reset and a new file clear the validation', () => {
    store.applyGradingYaml(ONE_SUITE_YAML);
    store.validateGradingYaml();
    expect(store.validation.status()).toBe('validating');

    store.applyGradingYaml(FORM_CANONICAL_V1_YAML);
    expect(store.validation.status()).toBe('idle');

    store.validateGradingYaml();
    store.reset();
    expect(store.validation.status()).toBe('idle');
    store.validateGradingYaml();
    expect(fakeHttp.posts.length).toBe(2);
  });

  it('blocks saving while the Sandbox rejects the config, until a new file clears it', () => {
    const pointsSum = {
      errors: [
        {
          field: 'suites',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'POINTS_SUM', expected: 100, actual: 90 },
        },
      ],
    };
    const http = Object.assign(new FakeHttpGenericService(), {
      post: vi.fn(() => throwError(() => new HttpErrorResponse({ status: 422, error: pointsSum }))),
    });
    http.setResponse(of(SAMPLE_WIRE_PAYLOAD));
    const rejected = Injector.create({
      providers: [AutoGradingStore, { provide: HttpGenericService, useValue: http }],
    }).get(AutoGradingStore);
    rejected.loadProfiles();
    rejected.applyGradingYaml(ONE_SUITE_YAML);
    expect(rejected.canSaveGradingConfig()).toBe(true);

    rejected.validateGradingYaml();

    expect(rejected.validation().status).toBe('invalid');
    expect(rejected.canSaveGradingConfig()).toBe(false);
    expect(rejected.saveDisabledReason()).toBe(
      'La configuración contiene errores según la validación del Sandbox.',
    );

    rejected.applyGradingYaml(ONE_SUITE_YAML);

    expect(rejected.validation().status).toBe('idle');
    expect(rejected.canSaveGradingConfig()).toBe(true);
  });

  describe('canSaveGradingConfig and saveDisabledReason', () => {
    it('is false with reason when the profiles are loaded and none is selected', () => {
      fakeHttp.setResponse(of({ profiles: [] }));
      store.loadProfiles();
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toContain('perfil');
    });

    it('does not ask for a profile while the profiles are loading', () => {
      store.reset();
      store.addCard('methods', 'Prueba 1');
      store.updateCard(store.cards()[0].uid, {
        points: 100,
        className: 'ar.edu.utn.FooTest',
        methods: ['testA'],
      });
      fakeHttp.setResponse(new Subject<unknown>().asObservable());
      store.loadProfiles();
      expect(store.profilesStatus()).toBe('loading');
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('allows saving when cards have decimal points summing to 100', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');
      store.addCard('methods', 'Prueba 1');
      store.addCard('methods', 'Prueba 2');
      store.addCard('methods', 'Prueba 3');
      const [c1, c2, c3] = store.cards();
      store.updateCard(c1.uid, {
        points: 33.33,
        className: 'ar.edu.utn.FooTest',
        methods: ['testA'],
      });
      store.updateCard(c2.uid, {
        points: 33.33,
        className: 'ar.edu.utn.FooTest',
        methods: ['testB'],
      });
      store.updateCard(c3.uid, {
        points: 33.34,
        className: 'ar.edu.utn.FooTest',
        methods: ['testC'],
      });
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('does not ask for a profile when the profiles cannot be loaded', () => {
      store.reset();
      store.addCard('methods', 'Prueba 1');
      store.updateCard(store.cards()[0].uid, {
        points: 100,
        className: 'ar.edu.utn.FooTest',
        methods: ['testA'],
      });
      fakeHttp.setResponse(throwError(() => new Error('Sandbox down')));
      store.loadProfiles();
      expect(store.profilesStatus()).toBe('error');
      expect(store.selectedProfileId()).toBeNull();
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('does not block valid weights when the profiles cannot be loaded', () => {
      store.reset();
      store.addCard('methods', 'Prueba 1');
      store.updateCard(store.cards()[0].uid, {
        points: 100,
        className: 'ar.edu.utn.FooTest',
        methods: ['testA'],
      });
      fakeHttp.setResponse(throwError(() => new Error('Sandbox down')));
      store.loadProfiles();
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('judges a card type the profile does not offer only once the profiles are loaded', () => {
      store.reset();
      store.addCard('unknown-type', 'Prueba 1');
      store.updateCard(store.cards()[0].uid, { points: 100, className: 'ar.edu.utn.FooTest' });
      expect(store.cardErrors()[store.cards()[0].uid].typeId).toBe('unavailable');

      fakeHttp.setResponse(throwError(() => new Error('Sandbox down')));
      store.loadProfiles();
      expect(store.canSaveGradingConfig()).toBe(true);

      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      expect(store.profilesStatus()).toBe('loaded');
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toBe('Hay errores en las pruebas configuradas.');
    });

    it('does not ask for a profile before the profiles are requested', () => {
      store.reset();
      store.addCard('methods', 'Prueba 1');
      store.updateCard(store.cards()[0].uid, {
        points: 100,
        className: 'ar.edu.utn.FooTest',
        methods: ['testA'],
      });
      expect(store.profilesStatus()).toBe('idle');
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('still blocks an invalid yaml when the profiles cannot be loaded', () => {
      store.applyGradingYaml('schemaVersion: [unclosed sequence');
      fakeHttp.setResponse(throwError(() => new Error('Sandbox down')));
      store.loadProfiles();
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toContain('YAML');
    });

    it('is false with reason when yaml is invalid', () => {
      store.applyGradingYaml('schemaVersion: [unclosed sequence');
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toContain('YAML');
    });

    it('blocks the save while the weights do not add up to 100 (51 + 50), and allows 99.99', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');

      store.addCard('methods', 'Prueba 1');
      store.addCard('methods', 'Prueba 2');
      const [uid1, uid2] = store.cards().map(card => card.uid);
      store.updateCard(uid1, { points: 51, className: 'ar.edu.utn.FooTest', methods: ['testA'] });
      store.updateCard(uid2, { points: 50, className: 'ar.edu.utn.BarTest', methods: ['testB'] });
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).not.toBeNull();

      store.updateCard(uid2, { points: 49 });
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();

      store.updateCard(uid1, { points: 50.01 });
      store.updateCard(uid2, { points: 49.98 });
      expect(store.canSaveGradingConfig()).toBe(true);
      store.updateCard(uid2, { points: 49.97 });
      expect(store.canSaveGradingConfig()).toBe(false);
    });

    it('shows a loaded grading.yml whose weights do not add up to 100 as is, and blocks the save', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');
      const suite = (id: string, points: number): string =>
        `  - id: ${id}
    name: ${id}
    points: ${points}
    scoring: proportional
    select:
      classes:
        - a.BTest
      methods:
        - ${id}
`;
      store.applyGradingYaml(
        'schemaVersion: 1\nprofile: java21-junit\nsuites:\n' + suite('one', 30) + suite('two', 30),
      );

      expect(store.cards().map(card => card.points)).toEqual([30, 30]);
      expect(store.canSaveGradingConfig()).toBe(false);
    });

    it('blocks a single weight above 100', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');

      store.addCard('methods', 'Prueba 1');
      const uid1 = store.cards()[0].uid;
      store.updateCard(uid1, { points: 101, className: 'ar.edu.utn.FooTest', methods: ['testA'] });
      expect(store.canSaveGradingConfig()).toBe(false);
    });

    it('blocks the save with a reason when the file has more than 100 suites', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');
      const suite = (index: number): string =>
        `  - id: s${index}
    name: S${index}
    points: 1
    scoring: proportional
    select:
      classes:
        - a.BTest
      methods:
        - testOne
`;
      const yamlWith = (count: number): string =>
        'schemaVersion: 1\nprofile: java21-junit\nsuites:\n' +
        Array.from({ length: count }, (_, index) => suite(index)).join('');

      store.applyGradingYaml(yamlWith(100));
      expect(store.cards().length).toBe(100);
      expect(store.canSaveGradingConfig()).toBe(true);

      store.applyGradingYaml(yamlWith(101));
      expect(store.cards().length).toBe(101);
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toBe('Hay errores en las pruebas configuradas.');
    });

    it('is false when cards have local errors (missing class or methods)', () => {
      fakeHttp.setResponse(of(SAMPLE_WIRE_PAYLOAD));
      store.loadProfiles();
      store.selectProfile('java21-junit');
      store.addCard('methods', 'Prueba 1');
      const uid1 = store.cards()[0].uid;
      store.updateCard(uid1, { points: 100, className: '', methods: [] });
      expect(store.canSaveGradingConfig()).toBe(false);
      expect(store.saveDisabledReason()).toBe('Hay errores en las pruebas configuradas.');
    });

    it('decides by sandbox validation when suites are unsupported', () => {
      store.applyGradingYaml(SEVERAL_CLASSES_YAML);
      expect(store.suitesUnsupported()).toBe(true);
      expect(store.canSaveGradingConfig()).toBe(true);
      expect(store.saveDisabledReason()).toBeNull();
    });

    it('tracks allTouched state', () => {
      expect(store.allTouched()).toBe(false);
      store.markAllTouched();
      expect(store.allTouched()).toBe(true);
      store.reset();
      expect(store.allTouched()).toBe(false);
    });

    it('integrates retiredIds in applyGradingYaml and compiledYaml', () => {
      const yamlWithRetired = `schemaVersion: 1
profile: java21-junit
suites:
  - id: base
    name: Base
    points: 100
    scoring: proportional
    select:
      classes:
        - a.BTest
      methods:
        - testOne
retiredIds:
  - old-suite
`;
      store.applyGradingYaml(yamlWithRetired);
      expect(store.retiredIds()).toEqual(['old-suite']);
      expect(store.compiledYaml()).toContain('retiredIds:\n  - old-suite\n');

      const uid = store.cards()[0].uid;
      store.removeCard(uid);
      expect(store.retiredIds()).toEqual(['old-suite', 'base']);
      expect(store.compiledYaml()).toContain('retiredIds:\n  - old-suite\n  - base\n');
    });
  });
});

const ONE_SUITE_YAML = `schemaVersion: 1
profile: java21-junit
suites:
  - id: base
    name: Base
    points: 100
    scoring: proportional
    select:
      classes:
        - a.BTest
      methods:
        - testOne
`;

const SEVERAL_CLASSES_YAML = `schemaVersion: 1
profile: java21-junit
suites:
  - scoring: proportional
    select:
      classes:
        - a.B
        - a.C
`;
