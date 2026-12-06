import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MonacoEditorComponent } from '../monaco/monaco-editor.component';
import { TemplateFileEditorComponent } from './template-file-editor.component';

describe('TemplateFileEditorComponent', () => {
  const files = [
    { path: 'template/starter/Main.java', content: 'class Main {}' },
    { path: 'template/tests/public/case.json', content: '{"visibility":"PUBLIC"}' },
    { path: 'template/tests/private/secret.json', content: '{"visibility":"PRIVATE"}' },
  ];

  let fixture: ComponentFixture<TemplateFileEditorComponent>;
  let originalMatchMedia: PropertyDescriptor | undefined;

  afterEach(() => {
    // Put the real matchMedia back so later specs in the same worker do not inherit the stub.
    if (originalMatchMedia) {
      Object.defineProperty(window, 'matchMedia', originalMatchMedia);
    } else {
      Reflect.deleteProperty(window, 'matchMedia');
    }
  });

  beforeEach(() => {
    originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: () => ({
        matches: false,
        addEventListener: (): undefined => undefined,
        removeEventListener: (): undefined => undefined,
        addListener: (): undefined => undefined,
        removeListener: (): undefined => undefined,
      }),
    });
    TestBed.configureTestingModule({
      imports: [TemplateFileEditorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TemplateFileEditorComponent);
  });

  it('groups the files by repository directory', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    expect(fixture.componentInstance.folders().map(folder => folder.dir)).toEqual([
      'template/starter',
      'template/tests/private',
      'template/tests/public',
    ]);
  });

  it('opens the first file of the working copy by default', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    expect(fixture.componentInstance.activePath()).toBe('template/starter/Main.java');
    expect(fixture.componentInstance.activeContent()).toBe('class Main {}');
  });

  it('keeps Monaco visible and read-only with a blank value when there are no files', () => {
    fixture.detectChanges();
    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent));
    const editorInstance = editor.componentInstance as MonacoEditorComponent;

    expect(editorInstance).toBeDefined();
    expect(editorInstance.readOnly()).toBe(true);
    expect(editorInstance.value()).toBe('');
    expect(fixture.componentInstance.activePath()).toBeUndefined();
    expect(fixture.componentInstance.activeContent()).toBe('');
    expect(fixture.componentInstance.activeLanguage()).toBe('plaintext');
    expect(fixture.componentInstance.hasNoFiles()).toBe(true);

    const emitted: { path: string; content: string }[] = [];
    fixture.componentInstance.contentChange.subscribe(edit => emitted.push(edit));
    fixture.componentInstance.onEditorChange('unsaved content');
    expect(emitted).toEqual([]);
  });

  it('keeps Monaco editable when a server file is selected', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent));
    const editorInstance = editor.componentInstance as MonacoEditorComponent;

    expect(editorInstance.readOnly()).toBe(false);
    expect(fixture.componentInstance.activePath()).toBe('template/starter/Main.java');
    expect(fixture.componentInstance.activeContent()).toBe('class Main {}');
  });

  it('emits a live edit with the active file path', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();
    const emitted: { path: string; content: string }[] = [];
    fixture.componentInstance.contentChange.subscribe(edit => emitted.push(edit));

    fixture.componentInstance.selectFile('template/tests/public/case.json');
    fixture.componentInstance.onEditorChange('{"visibility":"PUBLIC","x":1}');

    expect(emitted).toEqual([
      { path: 'template/tests/public/case.json', content: '{"visibility":"PUBLIC","x":1}' },
    ]);
  });

  it('flags the files carried by modifiedPaths', () => {
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('modifiedPaths', ['template/starter/Main.java']);
    fixture.detectChanges();

    expect(fixture.componentInstance.isModified('template/starter/Main.java')).toBe(true);
    expect(fixture.componentInstance.isModified('template/tests/public/case.json')).toBe(false);
  });

  it('reveals the file carried by selectedPath', () => {
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('selectedPath', 'template/tests/private/secret.json');
    fixture.detectChanges();

    expect(fixture.componentInstance.activePath()).toBe('template/tests/private/secret.json');
  });

  it('keeps the selected file when the working copy changes', () => {
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('selectedPath', 'template/tests/private/secret.json');
    fixture.detectChanges();

    fixture.componentInstance.selectFile('template/starter/Main.java');
    fixture.componentRef.setInput('files', [...files]);
    fixture.detectChanges();

    expect(fixture.componentInstance.activePath()).toBe('template/starter/Main.java');
  });

  it('emits the retired path when a file is removed', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();
    const removed: string[] = [];
    fixture.componentInstance.removeFile.subscribe(path => removed.push(path));

    fixture.componentInstance.remove('template/tests/public/case.json');

    expect(removed).toEqual(['template/tests/public/case.json']);
  });

  it('resolves the Monaco language from the active file extension', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();

    expect(fixture.componentInstance.activeLanguage()).toBe('java');

    fixture.componentInstance.selectFile('template/tests/public/case.json');
    expect(fixture.componentInstance.activeLanguage()).toBe('json');
  });

  it('falls back to the first file once the active one is gone', () => {
    fixture.componentRef.setInput('files', files);
    fixture.detectChanges();
    fixture.componentInstance.selectFile('template/tests/private/secret.json');

    fixture.componentRef.setInput('files', [files[0], files[1]]);
    fixture.detectChanges();

    expect(fixture.componentInstance.activePath()).toBe('template/starter/Main.java');
  });
  it('highlights JavaScript files with the registry Monaco id', () => {
    fixture.componentRef.setInput('files', [
      { path: 'src/index.js', content: 'export const answer = 42;' },
    ]);
    fixture.detectChanges();
    expect(fixture.componentInstance.activeLanguage()).toBe('javascript');
  });

  it('keeps a frontend TypeScript file editable', () => {
    fixture.componentRef.setInput('files', [
      { path: 'frontend/src/main.ts', content: 'bootstrapApplication(AppComponent);' },
    ]);
    fixture.detectChanges();
    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent));
    const editorInstance = editor.componentInstance as MonacoEditorComponent;
    const emitted: { path: string; content: string }[] = [];
    fixture.componentInstance.contentChange.subscribe(edit => emitted.push(edit));

    fixture.componentInstance.onEditorChange('bootstrapApplication(AppComponent, appConfig);');

    expect(editorInstance.readOnly()).toBe(false);
    expect(fixture.componentInstance.activePath()).toBe('frontend/src/main.ts');
    expect(fixture.componentInstance.activeLanguage()).toBe('typescript');
    expect(emitted).toEqual([
      {
        path: 'frontend/src/main.ts',
        content: 'bootstrapApplication(AppComponent, appConfig);',
      },
    ]);
  });
});
