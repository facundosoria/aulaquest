import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericCodeBlock } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { TEXT_PREVIEW_MAX_BYTES } from '../../data-access/attachment-preview';
import { AttachmentTextPreviewComponent } from './attachment-text-preview.component';

const answer = (body: Uint8Array | string, ok = true): Response =>
  ({
    ok,
    status: ok ? 200 : 403,
    arrayBuffer: () =>
      Promise.resolve((typeof body === 'string' ? new TextEncoder().encode(body) : body).buffer),
  }) as Response;

describe('AttachmentTextPreviewComponent', () => {
  let fixture: ComponentFixture<AttachmentTextPreviewComponent>;
  let fetchMock: ReturnType<typeof vi.fn>;
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn().mockResolvedValue(answer('<b>public class Main {}</b>\n  // end'));
    vi.stubGlobal('fetch', fetchMock);
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    TestBed.configureTestingModule({
      imports: [AttachmentTextPreviewComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(AttachmentTextPreviewComponent);
    fixture.componentRef.setInput('url', 'https://s3.test/Main.java');
    fixture.componentRef.setInput('filename', 'Main.java');
  });

  afterEach(() => vi.unstubAllGlobals());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const codeBlock = (): GenericCodeBlock | null =>
    (fixture.debugElement.query(By.directive(GenericCodeBlock))?.componentInstance as
      GenericCodeBlock | undefined) ?? null;

  it('shows a loading state while the file is on its way', () => {
    fetchMock.mockReturnValue(new Promise(() => undefined));
    fixture.detectChanges();

    expect(host().querySelector('[role="status"]')?.textContent).toContain(
      'community.thread.attachments.text.loading',
    );
    expect(codeBlock()).toBeNull();
  });

  it('fetches the file without credentials and shows it complete as text, never as HTML', async () => {
    await settle();

    expect(fetchMock).toHaveBeenCalledWith(
      'https://s3.test/Main.java',
      expect.objectContaining({ credentials: 'omit' }),
    );
    expect(codeBlock()?.code()).toBe('<b>public class Main {}</b>\n  // end');
    expect(codeBlock()?.language()).toBe('java');
    expect(host().querySelector('pre b')).toBeNull();
    expect(host().querySelector('.text-truncated')).toBeNull();
  });

  it('copies the text and confirms it', async () => {
    await settle();

    host().querySelector<HTMLButtonElement>('.text-copy')!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(writeText).toHaveBeenCalledWith('<b>public class Main {}</b>\n  // end');
    expect(host().querySelector('.text-copy')?.textContent).toContain(
      'community.thread.attachments.text.copied',
    );
  });

  it('says so when the clipboard refuses the copy', async () => {
    writeText.mockRejectedValue(new Error('denied'));
    await settle();

    host().querySelector<HTMLButtonElement>('.text-copy')!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(host().querySelector('[role="alert"]')?.textContent).toContain(
      'community.thread.attachments.text.copyError',
    );
  });

  it('notes a file larger than one megabyte is cut', async () => {
    fetchMock.mockResolvedValue(answer(new Uint8Array(TEXT_PREVIEW_MAX_BYTES + 1).fill(97)));
    await settle();

    expect(host().querySelector('.text-truncated')?.textContent).toContain(
      'community.thread.attachments.text.truncated',
    );
    expect(codeBlock()?.code()).toHaveLength(TEXT_PREVIEW_MAX_BYTES);
  });

  it('shows an error when the file cannot be read', async () => {
    fetchMock.mockResolvedValue(answer('denied', false));
    await settle();

    expect(host().querySelector('[role="alert"]')?.textContent).toContain(
      'community.thread.attachments.text.error',
    );
    expect(codeBlock()).toBeNull();
  });
});
