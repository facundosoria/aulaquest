import { I18nPort } from '../../../core/i18n';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import { ChestStatus } from './chest.models';
import {
  CHEST_ERROR_CODES,
  CHEST_ERROR_MAP,
  CHEST_ERROR_SLUGS,
  extractMarketCode,
  extractMarketSlug,
} from './market-api-error';

/** An action on a managed chest; each name is its key under `marketplace.chests.manage.list.actions`. */
export type ChestAction =
  'viewDetail' | 'publish' | 'edit' | 'discardDraft' | 'deactivate' | 'reactivate';

/** The actions that call the backend, as opposed to the two links. */
export type ChestCommand = Exclude<ChestAction, 'viewDetail' | 'edit'>;

/** Key of the text a command button shows while its request runs. */
export const CHEST_COMMAND_BUSY_KEY: Readonly<Record<ChestCommand, string>> = {
  publish: 'marketplace.chests.manage.list.actions.publishing',
  discardDraft: 'marketplace.chests.manage.list.actions.discarding',
  deactivate: 'marketplace.chests.manage.list.actions.deactivating',
  reactivate: 'marketplace.chests.manage.list.actions.reactivating',
};

const MUTATIONS: Readonly<Record<ChestStatus, readonly ChestAction[]>> = {
  DRAFT: ['publish', 'edit', 'discardDraft'],
  PUBLISHED: ['edit', 'deactivate'],
  DEACTIVATED: ['reactivate', 'edit'],
};

/**
 * Actions the professor can take on a chest, in display order (the order of `goalActionsFor`).
 * A read-only professor, or a closed course, can only open the detail.
 * @param status the chest status
 * @param readOnly the professor cannot change the course market
 * @returns the actions to offer
 */
export function chestActionsFor(status: ChestStatus, readOnly: boolean): readonly ChestAction[] {
  return readOnly ? ['viewDetail'] : ['viewDetail', ...(MUTATIONS[status] ?? [])];
}

/** One button of a chest card or row, with the text it shows and the name it reads. */
export interface ChestActionItem {
  readonly action: ChestAction;
  /** The command it sends, or `null` for the links. */
  readonly command: ChestCommand | null;
  readonly text: string;
  /** The text plus the chest name: every card and row repeats the same buttons. */
  readonly ariaLabel: string;
}

/**
 * The buttons of a chest card or row, in display order.
 * @param i18n translation port, read in the active language
 * @param chest the status and name of the chest
 * @param readOnly the professor cannot change the course market
 * @param running the command in flight on this chest, whose button shows its busy text
 * @returns the buttons to draw
 */
export function chestActionItems(
  i18n: I18nPort,
  chest: { readonly status: ChestStatus; readonly name: string },
  readOnly: boolean,
  running: ChestCommand | null,
): readonly ChestActionItem[] {
  return chestActionsFor(chest.status, readOnly).map(action => {
    const command = action === 'viewDetail' || action === 'edit' ? null : action;
    const text = i18n.t(
      command !== null && command === running
        ? CHEST_COMMAND_BUSY_KEY[command]
        : `marketplace.chests.manage.list.actions.${action}`,
    );
    return {
      action,
      command,
      text,
      ariaLabel: i18n.t('marketplace.chests.manage.list.actions.rowLabel', {
        action: text,
        name: chest.name,
      }),
    };
  });
}

/** Problem type tpi-market answers when a chest cannot be drawn (no prizes, no rarity with weight). */
const NOT_DRAWABLE_SLUG = 'chest-invalid-parameters';

/** Errors that mean the listed chest is no longer what the page shows. */
const STALE_KEYS: ReadonlySet<string> = new Set([
  CHEST_ERROR_MAP[CHEST_ERROR_SLUGS.STATE_CONFLICT],
  CHEST_ERROR_MAP[CHEST_ERROR_SLUGS.NOT_FOUND],
]);

/** What the list says when a command fails, and whether its data is out of date. */
export interface ChestCommandFailure {
  readonly message: string;
  /** Someone else changed or discarded the chest: the list must be read again. */
  readonly stale: boolean;
}

/**
 * The toast text of a failed command in the professor's own words. Known chest errors keep the
 * texts of the detail page; anything else gets the failure of that command, so no backend text
 * reaches the screen. `chest-invalid-parameters` is only read on publish and reactivate, where it
 * means the chest cannot be drawn; the editor gets it for other reasons.
 * @param i18n translation port, read in the active language
 * @param command the command that failed
 * @param error the caught error
 * @returns the message to toast and whether the list is stale
 */
export function chestCommandFailure(
  i18n: I18nPort,
  command: ChestCommand,
  error: unknown,
): ChestCommandFailure {
  const slug = extractMarketSlug(error);
  if (slug === NOT_DRAWABLE_SLUG && (command === 'publish' || command === 'reactivate')) {
    return { message: i18n.t('marketplace.chests.manage.list.toasts.notDrawable'), stale: false };
  }
  const key = knownChestErrorKey(error);
  const status = httpStatusOf(error);
  const stale = (key !== null && STALE_KEYS.has(key)) || status === 404 || status === 409;
  return {
    message: i18n.t(key ?? `marketplace.chests.manage.list.toasts.failed.${command}`),
    stale,
  };
}

/** Dictionary key of a known chest error, by its code first and then by its slug. */
function knownChestErrorKey(error: unknown): string | null {
  const code = extractMarketCode(error);
  const slug = extractMarketSlug(error);
  return (
    (code ? CHEST_ERROR_MAP[code] : undefined) ?? (slug ? CHEST_ERROR_MAP[slug] : undefined) ?? null
  );
}

/** What the step editor sends: the two saves plus the commands of the list (Taiga #14156). */
export type ChestEditorAction =
  'saveDraft' | 'saveChanges' | 'publish' | 'deactivate' | 'reactivate';

/** How the professor gets out of a failed editor action. */
export type ChestEditorRecovery = 'retry' | 'reload';

/** What the editor callout says when an action fails. */
export interface ChestEditorFailure {
  readonly message: string;
  /** "Reintentar" without connection or with a server failure, "Recargar cofre" on a 409. */
  readonly recovery: ChestEditorRecovery | null;
}

/** Errors after which only the chest as saved can go on: someone changed it meanwhile. */
const RELOAD_CODES: ReadonlySet<string> = new Set([
  CHEST_ERROR_CODES.VERSION_CONFLICT,
  CHEST_ERROR_CODES.STATE_CONFLICT,
  CHEST_ERROR_SLUGS.VERSION_CONFLICT,
  CHEST_ERROR_SLUGS.STATE_CONFLICT,
]);

/**
 * The callout text of a failed editor action, in the professor's own words, and the way out it
 * offers. Commands read their errors as `chestCommandFailure` does; a save gets the known chest
 * errors or its own failure text, so no backend text reaches the screen.
 * @param i18n translation port, read in the active language
 * @param action the action that failed
 * @param error the caught error
 * @returns the message and the recovery to offer
 */
export function chestEditorFailure(
  i18n: I18nPort,
  action: ChestEditorAction,
  error: unknown,
): ChestEditorFailure {
  const code = extractMarketCode(error);
  const slug = extractMarketSlug(error);
  if ((code && RELOAD_CODES.has(code)) || (slug && RELOAD_CODES.has(slug))) {
    const conflict =
      code === CHEST_ERROR_CODES.VERSION_CONFLICT || slug === CHEST_ERROR_SLUGS.VERSION_CONFLICT
        ? 'versionConflict'
        : 'stateConflict';
    return { message: i18n.t(`marketplace.chests.editor.review.${conflict}`), recovery: 'reload' };
  }
  const status = httpStatusOf(error);
  if (status === 0) {
    return { message: i18n.t('marketplace.errors.market.connect'), recovery: 'retry' };
  }
  const recovery = status !== null && status >= 500 ? 'retry' : null;
  if (action === 'saveDraft' || action === 'saveChanges') {
    const key = knownChestErrorKey(error);
    return {
      message: i18n.t(key ?? `marketplace.chests.editor.review.failed.${action}`),
      recovery,
    };
  }
  return { message: chestCommandFailure(i18n, action, error).message, recovery };
}
