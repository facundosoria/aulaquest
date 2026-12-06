import { TestBed } from '@angular/core/testing';

import { SystemSettingsService } from './system-settings.service';
import { createSystemSettingsStub, provideSystemSettingsTesting } from './system-settings.testing';

describe('provideSystemSettingsTesting', () => {
  it('replaces the service with the defaults merged with the overrides', () => {
    TestBed.configureTestingModule({
      providers: [provideSystemSettingsTesting({ dateTimeFormat: 'yyyy-MM-dd' })],
    });

    const settings = TestBed.inject(SystemSettingsService).settings();

    expect(settings.dateTimeFormat).toBe('yyyy-MM-dd');
    expect(settings.numberLocale).toBe('es-AR');
  });

  it('applies an update to the settings signal', () => {
    const stub = createSystemSettingsStub();

    stub.update('SYS-01', 'en').subscribe();

    expect(stub.settings().language).toBe('en');
  });

  it('answers the entries it was given and bumps the version on an update', () => {
    const stub = createSystemSettingsStub({}, [{ key: 'SYS-03', value: 'dd/MM/yyyy', version: 4 }]);
    let version = 0;

    stub.update('SYS-03', 'yyyy-MM-dd').subscribe(setting => (version = setting.version));

    expect(version).toBe(5);
    expect(stub.entries()).toEqual([{ key: 'SYS-03', value: 'yyyy-MM-dd', version: 5 }]);
  });

  it('adds a key that was not in the entries as version 1', () => {
    const stub = createSystemSettingsStub();

    stub.update('SYS-01', 'en').subscribe();

    expect(stub.entries()).toEqual([{ key: 'SYS-01', value: 'en', version: 1 }]);
  });

  it('lets a spec switch isLoaded off to show the defaults path', () => {
    const stub = createSystemSettingsStub();
    expect(stub.isLoaded()).toBe(true);
    stub.isLoaded.set(false);
    expect(stub.isLoaded()).toBe(false);
  });
});
