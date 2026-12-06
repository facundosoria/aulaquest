import { readdir, rm, stat } from 'node:fs/promises';
import { join } from 'node:path';
import type { LocalDataEntry, LocalDataKind, LocalDataPort } from '@tpi/core';
import { SECURE_STORAGE_FILES } from './safe-secure-storage';
import { ASSISTANT_CHATS_DIR } from './assistant-chat-store';
import { m } from '@tpi/core';

export interface LocalDataStoreOptions {
  /** `app.getPath('userData')`. */
  readonly userDataDir: string;
  /** `app.getPath('crashDumps')`. */
  readonly crashDumpsDir: string;
}

interface KnownFile {
  readonly name: string;
  readonly label: string;
  readonly kind: LocalDataKind;
}

/**
 * Files of the user data folder the app creates itself (design 7.1). The labels do not say how the
 * secret files are protected: with the OS secret store they are encrypted, with `TPI_SECRET_STORE=volume`
 * (container flavours) they are plaintext 0600 files.
 */
const KNOWN_FILES: readonly KnownFile[] = [
  {
    name: SECURE_STORAGE_FILES.installId,
    get label() {
      return m('adaptersLocalDataStore.identificador-de-instalacion');
    },
    kind: 'identity',
  },
  {
    name: SECURE_STORAGE_FILES.deviceKey,
    get label() {
      return m('adaptersLocalDataStore.clave-del-dispositivo');
    },
    kind: 'secret',
  },
  {
    name: SECURE_STORAGE_FILES.token,
    get label() {
      return m('adaptersLocalDataStore.token-de-la-sesion');
    },
    kind: 'secret',
  },
  {
    name: SECURE_STORAGE_FILES.session,
    get label() {
      return m('adaptersLocalDataStore.registro-de-la-sesion');
    },
    kind: 'secret',
  },
  {
    name: 'setup-state.json',
    get label() {
      return m('adaptersLocalDataStore.estado-de-la-preparacion-del');
    },
    kind: 'state',
  },
  // Only files something writes belong here. `local-session.json` was removed from the app,
  // `tray-notice.json` belonged to the installer's tray (not ported to container mode) and
  // `images-ledger.json` does not exist until U11.4 (the image ledger): add each with its writer.
];

/** `assessment-telemetry-<session id>.bin`: evidence waiting to be delivered. */
const TELEMETRY_FILE = /^assessment-telemetry-[A-Za-z0-9_-]+\.bin$/;
/**
 * `<file>.<uuid>.tmp` is what an atomic write (`atomic-write.ts`) leaves behind when the process is
 * killed between creating the temporary file and renaming it. Only the temporary files of the app's own
 * files qualify: the base name must be a known file or an evidence file.
 */
const ORPHAN_SUFFIX = /\.[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.tmp$/;

function isOrphanTemporary(name: string): boolean {
  if (!ORPHAN_SUFFIX.test(name)) return false;
  const base = name.replace(ORPHAN_SUFFIX, '');
  return KNOWN_FILES.some((file) => file.name === base) || TELEMETRY_FILE.test(base);
}

/** Whether a local-data id names evidence that still waits to be sent (its removal loses it). */
export const isPendingEvidenceId = (id: string): boolean => TELEMETRY_FILE.test(id);
const LOGS = 'logs';
const CRASH_DUMPS = 'crash-dumps';

const exists = (path: string): Promise<boolean> =>
  stat(path).then(
    () => true,
    () => false,
  );

/**
 * The files the app owns, behind `LocalDataPort`. Entries are named by closed ids (a known file name,
 * a telemetry file matching a strict pattern, `logs`, `crash-dumps`): `remove` never takes a path, so
 * nothing outside the app's own files can be removed through it. Chromium's own caches in the same
 * folder are not listed. In container mode the user data folder is the data volume (`/data`): the
 * folder itself is the mount point and is never removed; removing the volume with Docker wipes it all.
 */
export function createLocalDataStore(options: LocalDataStoreOptions): LocalDataPort {
  const pathOf = (id: string): string => {
    if (
      KNOWN_FILES.some((file) => file.name === id) ||
      TELEMETRY_FILE.test(id) ||
      isOrphanTemporary(id)
    ) {
      return join(options.userDataDir, id);
    }
    if (id === LOGS) return join(options.userDataDir, LOGS);
    if (id === ASSISTANT_CHATS_DIR) return join(options.userDataDir, ASSISTANT_CHATS_DIR);
    if (id === CRASH_DUMPS) return options.crashDumpsDir;
    throw new Error('That is not app data.');
  };

  return {
    async list(): Promise<readonly LocalDataEntry[]> {
      const entries: LocalDataEntry[] = [];
      for (const file of KNOWN_FILES) {
        if (await exists(join(options.userDataDir, file.name))) {
          entries.push({ id: file.name, label: file.label, kind: file.kind });
        }
      }
      const names = await readdir(options.userDataDir).catch(() => [] as string[]);
      for (const name of names.filter((n) => TELEMETRY_FILE.test(n)).sort()) {
        entries.push({
          id: name,
          label: m('adaptersLocalDataStore.evidencia-de-la-evaluacion-pendiente'),
          kind: 'secret',
        });
      }
      for (const name of names.filter(isOrphanTemporary).sort()) {
        entries.push({
          id: name,
          label: 'Escritura sin terminar (archivo temporal)',
          kind: 'other',
        });
      }
      if (await exists(join(options.userDataDir, ASSISTANT_CHATS_DIR))) {
        entries.push({
          id: ASSISTANT_CHATS_DIR,
          label: m('adaptersLocalDataStore.conversaciones-del-asistente'),
          kind: 'secret',
        });
      }
      if (await exists(join(options.userDataDir, LOGS))) {
        entries.push({
          id: LOGS,
          label: m('adaptersLocalDataStore.archivos-de-registro'),
          kind: 'log',
        });
      }
      if (await exists(options.crashDumpsDir)) {
        entries.push({
          id: CRASH_DUMPS,
          label: m('adaptersLocalDataStore.informes-de-fallos'),
          kind: 'crash-dump',
        });
      }
      return entries;
    },
    async remove(id: string): Promise<void> {
      await rm(pathOf(id), { recursive: true, force: true });
    },
  };
}
