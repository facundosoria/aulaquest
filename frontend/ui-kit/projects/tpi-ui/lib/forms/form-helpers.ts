/** Value stored under the server error key of a control by {@link applyServerErrors}. */
export interface ServerFieldError {
  /** First message, ready to display. */
  readonly message: string;
  /** Every message received for the field. */
  readonly messages: readonly string[];
}

/**
 * The slice of Angular's `AbstractControl` the error helpers need. Angular form controls satisfy
 * it structurally, so the kit does not depend on `@angular/forms`.
 */
export interface FormControlLike {
  readonly errors: Readonly<Record<string, unknown>> | null;
  readonly controls?: Readonly<Record<string, FormControlLike>> | readonly FormControlLike[];
  get?(path: string): FormControlLike | null;
  setErrors(errors: Record<string, unknown> | null): void;
  markAsTouched(): void;
}

/** Field errors keyed by control path (`'name'`, `'address.street'`). */
export type FieldErrorMap = Readonly<Record<string, string | readonly string[] | null | undefined>>;

/** Outcome of {@link applyServerErrors}. */
export interface ApplyServerErrorsResult {
  /** Paths whose control received an error. */
  readonly applied: string[];
  /** Paths with a message but no matching control (show them in a summary). */
  readonly unmatched: string[];
}

/** Options of {@link focusFirstInvalid}. */
export interface FocusFirstInvalidOptions {
  /**
   * Politely announces a summary when a control is focused. A string is announced as is; a
   * function receives the number of invalid controls. Nothing is announced when omitted.
   */
  readonly summary?: string | ((invalidCount: number) => string);
  /** Scrolls the control into view (centered, no smooth scroll). Defaults to `true`. */
  readonly scroll?: boolean;
}

/** Key under which server errors are stored. */
export const SERVER_ERROR_KEY = 'server';

const INVALID_SELECTOR = [
  '[aria-invalid="true"]',
  'input.ng-invalid',
  'select.ng-invalid',
  'textarea.ng-invalid',
  'input:invalid',
  'select:invalid',
  'textarea:invalid',
].join(',');

const FOCUSABLE_SELECTOR = 'input,select,textarea,button,[tabindex]:not([tabindex="-1"])';

const ANNOUNCER_ATTRIBUTE = 'data-generic-announcer';

const PENDING_ATTRIBUTE = 'data-generic-announcer-pending';

/** Delay between clearing a live region and writing the next message. */
const ANNOUNCE_DELAY_MS = 50;

const pendingAnnouncements = new WeakMap<HTMLElement, ReturnType<typeof setTimeout>>();

/** False when CSS hides the element (`display: none`, `visibility: hidden`). */
function isRendered(element: HTMLElement): boolean {
  const view = element.ownerDocument.defaultView;
  if (!view) return true;
  for (let node: HTMLElement | null = element; node; node = node.parentElement) {
    if (view.getComputedStyle(node).display === 'none') return false;
  }
  return view.getComputedStyle(element).visibility !== 'hidden';
}

function isUsable(element: HTMLElement): boolean {
  if (element.closest('[hidden],[inert]')) return false;
  if (element.closest('fieldset[disabled]') && !element.closest('fieldset[disabled] > legend')) {
    return false;
  }
  if (isRendered(element) === false) return false;
  if (element instanceof HTMLInputElement && element.type === 'hidden') return false;
  const control = element as HTMLElement & { disabled?: boolean };
  return !control.disabled && element.getAttribute('aria-disabled') !== 'true';
}

/** Lists the invalid, enabled and visible controls under `root`, in document order. */
export function findInvalidControls(root: ParentNode | null | undefined): HTMLElement[] {
  if (!root) return [];
  return Array.from(root.querySelectorAll<HTMLElement>(INVALID_SELECTOR)).filter(isUsable);
}

/** Returns the element itself when it can take focus, otherwise its first focusable descendant. */
function focusTarget(element: HTMLElement): HTMLElement | null {
  if (element.matches(FOCUSABLE_SELECTOR)) return element;
  const inner = element.querySelector<HTMLElement>(FOCUSABLE_SELECTOR);
  return inner && isUsable(inner) ? inner : null;
}

/**
 * Announces `message` to assistive technology through a shared visually hidden polite live
 * region (`role="status"`) appended to the document body. Does nothing for an empty message or
 * when there is no document (SSR).
 */
export function announcePolitely(message: string, doc?: Document | null): void {
  const target = doc ?? (typeof document === 'undefined' ? null : document);
  if (!target?.body || !message) return;
  let region = target.body.querySelector<HTMLElement>(`[${ANNOUNCER_ATTRIBUTE}]`);
  if (!region) {
    region = target.createElement('div');
    region.setAttribute(ANNOUNCER_ATTRIBUTE, '');
    region.setAttribute('role', 'status');
    region.setAttribute('aria-live', 'polite');
    region.setAttribute('aria-atomic', 'true');
    region.style.cssText =
      'position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap;border:0';
    target.body.appendChild(region);
  }
  // Clear now and set on a later task: setting both in one tick is coalesced by screen readers,
  // so a repeated identical message would not be announced again.
  const live = region;
  live.textContent = '';
  live.setAttribute(PENDING_ATTRIBUTE, '');
  const pending = pendingAnnouncements.get(live);
  if (pending !== undefined) clearTimeout(pending);
  pendingAnnouncements.set(
    live,
    setTimeout(() => {
      pendingAnnouncements.delete(live);
      // `GenericLiveAnnouncer.clear()` removes the marker to cancel a queued message.
      if (!live.hasAttribute(PENDING_ATTRIBUTE)) return;
      live.removeAttribute(PENDING_ATTRIBUTE);
      live.textContent = message;
    }, ANNOUNCE_DELAY_MS),
  );
}

/**
 * Moves focus to the first invalid control under `root` and, when `options.summary` is given,
 * announces it politely. Controls count as invalid when they have `aria-invalid="true"`, the
 * Angular `ng-invalid` class (native controls) or fail native validation; disabled, hidden and
 * inert controls are skipped. A wrapper with `aria-invalid` focuses its first focusable
 * descendant.
 *
 * @returns The focused element, or `null` when nothing is invalid (nothing is announced).
 */
export function focusFirstInvalid(
  root: ParentNode | null | undefined,
  options: FocusFirstInvalidOptions = {},
): HTMLElement | null {
  const invalid = findInvalidControls(root);
  let target: HTMLElement | null = null;
  for (const candidate of invalid) {
    target = focusTarget(candidate);
    if (target) break;
  }
  if (!target) return null;
  if (options.scroll !== false && typeof target.scrollIntoView === 'function') {
    target.scrollIntoView({ block: 'center', behavior: 'auto' });
  }
  target.focus({ preventScroll: true });
  const { summary } = options;
  if (summary) {
    const text = typeof summary === 'function' ? summary(invalid.length) : summary;
    announcePolitely(text, target.ownerDocument);
  }
  return target;
}

function toMessages(value: string | readonly string[] | null | undefined): string[] {
  const list = typeof value === 'string' ? [value] : [...(value ?? [])];
  return list.map(message => message.trim()).filter(Boolean);
}

/**
 * Binds server-side field errors to form controls, without any HTTP involvement.
 *
 * Each entry of `errors` is looked up by path with `form.get(path)`. A matching control receives
 * `{ server: { message, messages } }` merged with its current errors and is marked as touched so
 * the error shows. Empty messages are ignored. The next `updateValueAndValidity()` of a control
 * (for example when the user edits it) drops the server error; use {@link clearServerErrors} to
 * remove it explicitly.
 */
export function applyServerErrors(
  form: FormControlLike | null | undefined,
  errors: FieldErrorMap | null | undefined,
  options: { readonly key?: string } = {},
): ApplyServerErrorsResult {
  const key = options.key ?? SERVER_ERROR_KEY;
  const result: ApplyServerErrorsResult = { applied: [], unmatched: [] };
  for (const [path, raw] of Object.entries(errors ?? {})) {
    const messages = toMessages(raw);
    if (messages.length === 0) continue;
    const control = form?.get?.(path) ?? null;
    if (!control) {
      result.unmatched.push(path);
      continue;
    }
    const value: ServerFieldError = { message: messages[0], messages };
    control.setErrors({ ...control.errors, [key]: value });
    control.markAsTouched();
    result.applied.push(path);
  }
  return result;
}

function visit(control: FormControlLike, callback: (control: FormControlLike) => void): void {
  callback(control);
  const children = control.controls;
  if (!children) return;
  for (const child of Array.isArray(children) ? children : Object.values(children)) {
    visit(child as FormControlLike, callback);
  }
}

/**
 * Removes the server error added by {@link applyServerErrors} from `form` and every nested
 * control, leaving other validation errors untouched.
 */
export function clearServerErrors(
  form: FormControlLike | null | undefined,
  options: { readonly key?: string } = {},
): void {
  if (!form) return;
  const key = options.key ?? SERVER_ERROR_KEY;
  visit(form, control => {
    if (!control.errors || !(key in control.errors)) return;
    const rest = { ...control.errors };
    delete rest[key];
    control.setErrors(Object.keys(rest).length > 0 ? rest : null);
  });
}

/** Returns the message of a control's server error, or `''` when it has none. */
export function serverErrorMessage(
  control: Pick<FormControlLike, 'errors'> | null | undefined,
  key: string = SERVER_ERROR_KEY,
): string {
  const value = control?.errors?.[key] as Partial<ServerFieldError> | undefined;
  return typeof value?.message === 'string' ? value.message : '';
}
