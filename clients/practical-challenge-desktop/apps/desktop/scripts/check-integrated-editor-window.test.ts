import { describe, expect, it } from 'vitest';
import { acceptanceReport, record } from './fixtures/integrated-preview/harness';
import {
  assessNoExtraContents,
  assessPreviewContents,
  assessToolsPerPreview,
  previewTabSelectors,
} from './fixtures/integrated-preview/multi-backend';
import { readFileSync } from 'node:fs';
import ts from 'typescript';

describe('native probe reporting', () => {
  it('asserts custom DevTools view evidence rather than the built-in open indicator', () => {
    const text = readFileSync(
      new URL('./check-integrated-editor-window.ts', import.meta.url),
      'utf8',
    );
    expect(text).not.toMatch(/assert(?:\.equal)?\([^;]*isDevToolsOpened\(/s);
    expect(text).toContain('toolsView.getVisible()');
    expect(text).toContain("startsWith('devtools://')");
    expect(text).toContain('toolsBounds.x + toolsBounds.width');
    expect(text).toContain('!toolsView.getVisible()');
    expect(text).toContain('toolsView.getVisible() ||');
    expect(text).not.toContain("else page.once('devtools-closed'");
    expect(text).toContain('assert.equal(tools.isDestroyed(), false)');
    expect(text).toContain('assert.equal(page.devToolsWebContents?.id, toolsId)');
  });
  it('supports an explicit manual hold with IDE and preview kept alive', () => {
    const text = readFileSync(
      new URL('./check-integrated-editor-window.ts', import.meta.url),
      'utf8',
    );
    expect(text).toContain("process.env['TPI_NATIVE_PROBE_HOLD_OPEN'] === '1'");
    expect(text).toContain("stage: 'manual-inspection-ready'");
    expect(text).toContain("window.once('closed'");
    expect(text).toContain("app.on('window-all-closed'");
    expect(text.indexOf("stage: 'manual-inspection-ready'")).toBeLessThan(
      text.indexOf("window.once('closed'"),
    );
  });
  it('establishes native focus and observers before sending paired F12 input', () => {
    const text = readFileSync(
      new URL('./check-integrated-editor-window.ts', import.meta.url),
      'utf8',
    );
    const source = ts.createSourceFile('probe.ts', text, ts.ScriptTarget.Latest, true);
    const helper = source.statements.find(
      (node) => ts.isFunctionDeclaration(node) && node.name?.text === 'exerciseF12',
    );
    expect(helper).toBeDefined();
    const body = helper?.getText(source) ?? '';
    expect(body.indexOf('window.focus()')).toBeLessThan(body.indexOf('target.focus()'));
    expect(body.indexOf("'before-input-event'")).toBeLessThan(
      body.indexOf('target.sendInputEvent'),
    );
    expect(body.indexOf("page.once('devtools-opened'")).toBeLessThan(
      body.indexOf('target.sendInputEvent'),
    );
    expect(body).toContain("type: 'keyDown'");
    expect(body).toContain("type: 'keyUp'");
    expect(body).toContain('window.isFocused()');
    expect(body).not.toMatch(/\.(openDevTools|closeDevTools)\(/);
  });
  it('does not block Electron module evaluation on readiness with top-level await', () => {
    const source = ts.createSourceFile(
      'probe.ts',
      readFileSync(new URL('./check-integrated-editor-window.ts', import.meta.url), 'utf8'),
      ts.ScriptTarget.Latest,
      true,
    );
    const topLevelAwaits: ts.Node[] = [];
    const visit = (node: ts.Node): void => {
      if (ts.isFunctionLike(node)) return;
      if (ts.isAwaitExpression(node)) topLevelAwaits.push(node);
      ts.forEachChild(node, visit);
    };
    visit(source);
    expect(topLevelAwaits).toHaveLength(0);
  });
  it('keeps partial measurements separate from acceptance', () => {
    const report = acceptanceReport('native');
    record(report, 'A08', 'not_run', 'Page value observed; terminal/breakpoints unverified.');
    expect(report.acceptance.A08?.status).toBe('not_run');
    expect(() => {
      record(report, 'A99', 'passed', 'invalid');
    }).toThrow('Unknown acceptance');
    expect(() => {
      record(report, 'A08', 'passed', '');
    }).toThrow('Evidence required');
  });
});

describe('multi-backend window scenario', () => {
  const source = () =>
    readFileSync(new URL('./check-integrated-editor-window.ts', import.meta.url), 'utf8');
  it('addresses the nth preview tab and its close control through the shell DOM', () => {
    expect(previewTabSelectors(0)).toEqual({
      tab: '#preview-tabs > span:nth-child(1) > [role="tab"]',
      close: '#preview-tabs > span:nth-child(1) > .tab-close',
    });
    expect(previewTabSelectors(2).tab).toContain('nth-child(3)');
    expect(() => previewTabSelectors(-1)).toThrow('position');
  });
  it('needs three distinct contents and three distinct sessions', () => {
    expect(assessPreviewContents({ contentIds: [4, 5, 6], sessionCount: 3 }).status).toBe('passed');
    expect(assessPreviewContents({ contentIds: [4, 5, 5], sessionCount: 3 }).status).toBe('failed');
    expect(assessPreviewContents({ contentIds: [4, 5, 6], sessionCount: 2 }).status).toBe('failed');
    expect(assessPreviewContents({ contentIds: [4, 5], sessionCount: 2 }).status).toBe('failed');
  });
  it('keeps one distinct, live tools contents per preview', () => {
    expect(assessToolsPerPreview({ pageIds: [4, 5, 6], toolsIds: [7, 8, 9] }).status).toBe(
      'passed',
    );
    expect(assessToolsPerPreview({ pageIds: [4, 5, 6], toolsIds: [7, 7, 9] }).status).toBe(
      'failed',
    );
    expect(assessToolsPerPreview({ pageIds: [4, 5, 6], toolsIds: [7, undefined, 9] }).status).toBe(
      'failed',
    );
    expect(assessToolsPerPreview({ pageIds: [4, 5, 6], toolsIds: [4, 8, 9] }).status).toBe(
      'failed',
    );
  });
  it('fails when a content survives removeAllPreviews', () => {
    expect(assessNoExtraContents([]).status).toBe('passed');
    const left = assessNoExtraContents([12]);
    expect(left.status).toBe('failed');
    expect(left.evidence).toContain('12');
  });
  it('drives selection, close and reload through the shell and removes every preview', () => {
    const text = source();
    expect(text).toContain('previewTabSelectors(');
    expect(text).toContain("'#reload'");
    expect(text).toContain('onClosePreview: (id) => editor?.removePreview(id)');
    expect(text).toContain('.removeAllPreviews()');
    expect(text).toContain("componentPreviewId('java-backend')");
    expect(text).toContain("componentPreviewId('api')");
    expect(text).not.toContain("assert.equal(editor?.state().selected, 'preview')");
  });
  it('records the multi-backend results as acceptance entries of the same report', () => {
    const text = source();
    expect(text).toContain('MULTI_BACKEND_IDS');
    for (const id of ['M01', 'M02', 'M03', 'M04']) expect(text).toContain(`'${id}'`);
  });
});
