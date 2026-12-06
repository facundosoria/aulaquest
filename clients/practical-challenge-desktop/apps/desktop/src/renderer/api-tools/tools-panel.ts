import { getLocale, t } from '../i18n';
import type { ApiPair, ApiRequest } from '../../shared/api';
import { NO_AUTH, withAuth, type AuthSpec } from './auth';
import {
  createApiStore,
  emptyStore,
  exportCollections,
  HISTORY_LIMIT,
  importCollections,
  toSavedRequest,
  type ApiStore,
  type ApiStoreData,
  type Collection,
  type HistoryRecord,
  type SavedRequest,
  type StoreBackend,
} from './store';
import {
  applyVariables,
  formatVariableLines,
  GLOBAL_SCOPE,
  merged,
  missingVariables,
  parseVariableLines,
  persistable,
  type Variables,
} from './variables';

/** El request que el alumno tiene armado en pantalla y todavía no mandó. */
export interface CurrentRequest {
  readonly request: ApiRequest;
  readonly target: string | undefined;
}

export interface ApiToolsDeps {
  /** Dónde se persiste (en el navegador, `localStorage`); sin él, nada se guarda. */
  readonly storage: StoreBackend | undefined;
  /** El request armado ahora, para guardarlo o copiarlo como cURL. */
  readonly current: () => CurrentRequest | undefined;
  /** El alumno cargó un request guardado: la vista lo pone en el formulario manual. */
  readonly load: (saved: SavedRequest) => void;
  /** Copia un texto al portapapeles; devuelve si pudo. */
  readonly copy: (text: string) => Promise<boolean>;
  /** Ante un cambio que la vista debe repintar (por ejemplo, el historial). */
  readonly changed: () => void;
}

export interface ApiToolsPanel {
  readonly element: HTMLElement;
  /** La clave opaca del intento: con ella se carga lo guardado; `undefined` descarta lo cargado. */
  setScope(scope: string | undefined): void;
  /** Los backends a los que se les puede dar variables y autenticación propias. */
  setTargets(targets: readonly { id: string; name: string }[], selected: string | undefined): void;
  /** Aplica variables y autenticación del destino y dice qué variables usadas faltan definir. */
  prepare(
    request: ApiRequest,
    target: string | undefined,
  ): { request: ApiRequest; missing: string[] };
  recordHistory(record: HistoryRecord): void;
  history(): readonly HistoryRecord[];
  /** Cambia el texto de los controles cuando cambia el idioma. */
  relabel(): void;
  dispose(): void;
}

type Maker = <K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
) => HTMLElementTagNameMap[K];

const AUTH_TYPES = ['none', 'bearer', 'basic', 'apikey'] as const;
type AuthType = (typeof AUTH_TYPES)[number];

/** El request como lo escribiría el alumno: la ruta con su query. */
function pathWithQuery(request: ApiRequest): string {
  if (request.query.length === 0) return request.path;
  const params = new URLSearchParams();
  for (const pair of request.query) params.append(pair.name, pair.value);
  return `${request.path}?${params.toString()}`;
}

export function mountApiTools(root: Document, deps: ApiToolsDeps): ApiToolsPanel {
  const make: Maker = (tag, className, text) => {
    const node = root.createElement(tag);
    if (className !== undefined) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  };
  const cleanups: (() => void)[] = [];
  const on = (target: HTMLElement, type: string, listener: EventListener): void => {
    target.addEventListener(type, listener);
    cleanups.push(() => {
      target.removeEventListener(type, listener);
    });
  };
  /**
   * Los listeners de los campos de autenticación, que se rehacen en cada cambio de destino: se quitan antes de
   * rehacerlos para no dejar vivos los inputs que ya no están en el documento.
   */
  const authCleanups: (() => void)[] = [];
  const onAuth = (target: HTMLElement, listener: EventListener): void => {
    target.addEventListener('input', listener);
    authCleanups.push(() => {
      target.removeEventListener('input', listener);
    });
  };

  let store: ApiStore = createApiStore(deps.storage, undefined);
  let data: ApiStoreData = emptyStore();
  let targets: readonly { id: string; name: string }[] = [];
  let selected: string | undefined;
  /** La autenticación vive sólo en memoria, por componente: nunca se escribe. */
  const auths = new Map<string, AuthSpec>();
  /** Lo que el alumno escribió sin guardar todavía (incluye los valores de credenciales). */
  const live = new Map<string, Record<string, string>>();

  const persist = (): void => {
    store.save(data);
  };
  const authKey = (): string => selected ?? GLOBAL_SCOPE;

  // --- Variables ----------------------------------------------------------------------------
  const varsTitle = make('summary');
  const varsScope = make('select', 'api-input api-vars-scope');
  const varsArea = make('textarea', 'api-input api-vars');
  varsArea.rows = 4;
  varsArea.spellcheck = false;
  const varsHint = make('p', 'api-hint');
  const varsLabel = make('span', 'api-field-label');
  const varsFold = make('details', 'api-fold api-tool');
  varsFold.append(varsTitle, varsLabel, varsScope, varsArea, varsHint);

  function scopeVariables(scope: string): Variables {
    return live.get(scope) ?? data.variables[scope] ?? {};
  }

  function renderScopeOptions(): void {
    const previous = varsScope.value;
    varsScope.replaceChildren();
    const global = make('option', undefined, t('api.vars.scope.global'));
    global.value = GLOBAL_SCOPE;
    varsScope.append(global);
    for (const target of targets) {
      const option = make('option', undefined, target.name);
      option.value = target.id;
      varsScope.append(option);
    }
    varsScope.value = [...varsScope.options].some((option) => option.value === previous)
      ? previous
      : GLOBAL_SCOPE;
    varsScope.hidden = targets.length < 2;
    varsLabel.hidden = targets.length < 2;
    varsArea.value = formatVariableLines(scopeVariables(varsScope.value));
  }

  on(varsScope, 'change', () => {
    varsArea.value = formatVariableLines(scopeVariables(varsScope.value));
  });
  on(varsArea, 'input', () => {
    const scope = varsScope.value;
    const parsed = parseVariableLines(varsArea.value);
    live.set(scope, parsed);
    data = { ...data, variables: { ...data.variables, [scope]: persistable(parsed) } };
    persist();
  });

  // --- Autenticación ------------------------------------------------------------------------
  const authTitle = make('summary');
  const authType = make('select', 'api-input api-auth-type');
  const authTypeLabel = make('span', 'api-field-label');
  const authFields = make('div', 'api-auth-fields');
  const authHint = make('p', 'api-hint');
  const authFold = make('details', 'api-fold api-tool');
  authFold.append(authTitle, authTypeLabel, authType, authFields, authHint);

  const input = (type: 'text' | 'password', placeholder: string): HTMLInputElement => {
    const node = make('input', 'api-input');
    node.type = type;
    node.autocomplete = 'off';
    node.spellcheck = false;
    node.placeholder = placeholder;
    return node;
  };

  function authFromFields(type: AuthType, values: readonly HTMLInputElement[]): AuthSpec {
    const [a = '', b = ''] = values.map((node) => node.value);
    switch (type) {
      case 'bearer':
        return { type, token: a };
      case 'basic':
        return { type, user: a, password: b };
      case 'apikey':
        return { type, header: a, value: b };
      default:
        return NO_AUTH;
    }
  }

  function renderAuth(): void {
    for (const clean of authCleanups) clean();
    authCleanups.length = 0;
    authType.replaceChildren();
    const labels: Record<AuthType, string> = {
      none: t('api.auth.none'),
      bearer: t('api.auth.bearer'),
      basic: t('api.auth.basic'),
      apikey: t('api.auth.apikey'),
    };
    for (const type of AUTH_TYPES) {
      const option = make('option', undefined, labels[type]);
      option.value = type;
      authType.append(option);
    }
    const current = auths.get(authKey()) ?? NO_AUTH;
    authType.value = current.type;
    authFields.replaceChildren();
    const fields: HTMLInputElement[] = [];
    if (current.type === 'bearer') fields.push(input('password', t('api.auth.token')));
    if (current.type === 'basic') {
      fields.push(input('text', t('api.auth.user')), input('password', t('api.auth.password')));
    }
    if (current.type === 'apikey') {
      fields.push(input('text', t('api.auth.header')), input('password', t('api.auth.value')));
    }
    const initial: string[] =
      current.type === 'bearer'
        ? [current.token]
        : current.type === 'basic'
          ? [current.user, current.password]
          : current.type === 'apikey'
            ? [current.header, current.value]
            : [];
    fields.forEach((node, index) => {
      node.value = initial[index] ?? '';
      onAuth(node, () => {
        auths.set(authKey(), authFromFields(current.type, fields));
      });
      authFields.append(node);
    });
    authHint.hidden = current.type === 'none';
  }

  on(authType, 'change', () => {
    const type = authType.value as AuthType;
    auths.set(
      authKey(),
      type === 'bearer'
        ? { type, token: '' }
        : type === 'basic'
          ? { type, user: '', password: '' }
          : type === 'apikey'
            ? { type, header: 'X-API-Key', value: '' }
            : NO_AUTH,
    );
    renderAuth();
  });

  // --- Colecciones --------------------------------------------------------------------------
  const collectionsTitle = make('summary');
  const collectionsList = make('div', 'api-collections-list');
  const saveCollection = make('input', 'api-input');
  saveCollection.type = 'text';
  saveCollection.maxLength = 80;
  const saveName = make('input', 'api-input');
  saveName.type = 'text';
  saveName.maxLength = 80;
  const includeBody = make('input');
  includeBody.type = 'checkbox';
  const includeLabel = make('label', 'api-field api-field-inline');
  const includeText = make('span', 'api-field-label');
  const includeHint = make('span', 'api-hint');
  includeLabel.append(includeBody, includeText, includeHint);
  const saveButton = make('button', 'api-cancel');
  saveButton.type = 'button';
  const exportButton = make('button', 'api-cancel');
  exportButton.type = 'button';
  const importArea = make('textarea', 'api-input api-import');
  importArea.rows = 3;
  importArea.spellcheck = false;
  const importButton = make('button', 'api-cancel');
  importButton.type = 'button';
  const importHint = make('p', 'api-hint');
  const collectionsStatus = make('p', 'api-hint');
  collectionsStatus.setAttribute('role', 'status');
  const collectionsFold = make('details', 'api-fold api-tool');
  collectionsFold.append(
    collectionsTitle,
    collectionsList,
    saveCollection,
    saveName,
    includeLabel,
    make('div', 'api-actions'),
    importArea,
    importHint,
    collectionsStatus,
  );
  collectionsFold.querySelector('.api-actions')?.append(saveButton, exportButton, importButton);

  function say(message: string): void {
    collectionsStatus.textContent = message;
  }

  function renderCollections(): void {
    collectionsList.replaceChildren();
    if (data.collections.length === 0) {
      collectionsList.append(make('p', 'api-hint', t('api.collections.empty')));
      return;
    }
    data.collections.forEach((collection, collectionIndex) => {
      collectionsList.append(make('h3', 'api-group', collection.name));
      collection.items.forEach((item, itemIndex) => {
        const row = make('div', 'api-history-item');
        const verb = make('span', 'api-method', item.request.method);
        verb.dataset['method'] = item.request.method;
        const load = make('button', 'api-cancel', t('api.collections.load'));
        load.type = 'button';
        load.addEventListener('click', () => {
          deps.load(item.request);
        });
        const remove = make('button', 'api-cancel', t('api.collections.delete'));
        remove.type = 'button';
        remove.addEventListener('click', () => {
          removeItem(collectionIndex, itemIndex);
        });
        row.append(verb, make('span', 'api-path', item.name), load, remove);
        collectionsList.append(row);
      });
    });
  }

  function removeItem(collectionIndex: number, itemIndex: number): void {
    const collections = data.collections
      .map((collection, index) =>
        index === collectionIndex
          ? { ...collection, items: collection.items.filter((_, i) => i !== itemIndex) }
          : collection,
      )
      .filter((collection) => collection.items.length > 0);
    data = { ...data, collections };
    persist();
    renderCollections();
  }

  on(saveButton, 'click', () => {
    const current = deps.current();
    if (current === undefined) return;
    const name =
      saveName.value.trim() === ''
        ? `${current.request.method} ${current.request.path}`
        : saveName.value.trim();
    const collectionName =
      saveCollection.value.trim() === ''
        ? t('api.collections.defaultName')
        : saveCollection.value.trim();
    const item = {
      name,
      request: toSavedRequest(
        {
          method: current.request.method,
          path: pathWithQuery(current.request),
          headers: current.request.headers,
          body: current.request.body,
        },
        { target: current.target, includeBody: includeBody.checked },
      ),
    };
    const existing = data.collections.find((collection) => collection.name === collectionName);
    const collections: Collection[] =
      existing === undefined
        ? [...data.collections, { name: collectionName, items: [item] }]
        : data.collections.map((collection) =>
            collection === existing
              ? { ...collection, items: [...collection.items, item] }
              : collection,
          );
    data = { ...data, collections };
    persist();
    renderCollections();
    say(t('api.collections.saved'));
  });

  on(exportButton, 'click', () => {
    void deps.copy(exportCollections(data.collections)).then((copied) => {
      say(copied ? t('api.collections.exported') : t('api.response.copyFailed'));
    });
  });

  on(importButton, 'click', () => {
    const imported = importCollections(importArea.value);
    if (imported === undefined) {
      say(t('api.collections.import.invalid'));
      return;
    }
    data = { ...data, collections: [...data.collections, ...imported].slice(0, 20) };
    persist();
    importArea.value = '';
    renderCollections();
    say(t('api.collections.imported'));
  });

  // --- Estructura y texto -------------------------------------------------------------------
  const element = make('details', 'api-tools');
  const toolsTitle = make('summary');
  element.append(toolsTitle, varsFold, authFold, collectionsFold);

  function relabel(): void {
    toolsTitle.textContent = t('api.tools.title');
    varsTitle.textContent = t('api.vars.title');
    varsLabel.textContent = t('api.vars.scope');
    const example =
      getLocale() === 'es' ? '{{nombre}}' : getLocale() === 'pt' ? '{{nome}}' : '{{name}}';
    varsHint.textContent = t('api.vars.hint', { example });
    authTitle.textContent = t('api.auth.title');
    authTypeLabel.textContent = t('api.auth.type');
    authHint.textContent = t('api.auth.hint');
    collectionsTitle.textContent = t('api.collections.title');
    saveCollection.placeholder = t('api.collections.collection');
    saveName.placeholder = t('api.collections.name');
    includeText.textContent = t('api.collections.includeBody');
    includeHint.textContent = t('api.collections.includeBody.hint');
    saveButton.textContent = t('api.collections.save');
    exportButton.textContent = t('api.collections.export');
    importButton.textContent = t('api.collections.import');
    importArea.placeholder = t('api.collections.import.hint');
    importHint.textContent = t('api.curl.hint');
    renderScopeOptions();
    renderAuth();
    renderCollections();
  }

  relabel();

  return {
    element,
    setScope(scope) {
      store = createApiStore(deps.storage, scope);
      data = store.load();
      live.clear();
      relabel();
      deps.changed();
    },
    setTargets(next, chosen) {
      const sameTargets =
        next.length === targets.length &&
        next.every((item, index) => item.id === targets[index]?.id);
      targets = next;
      const changed = chosen !== selected;
      selected = chosen;
      if (!sameTargets) renderScopeOptions();
      if (changed) renderAuth();
    },
    prepare(request, target) {
      const own = target === undefined ? {} : scopeVariables(target);
      const variables = merged(scopeVariables(GLOBAL_SCOPE), own);
      const withVariables = applyVariables(request, variables);
      const auth = auths.get(target ?? GLOBAL_SCOPE) ?? NO_AUTH;
      const headers: readonly ApiPair[] = withAuth(withVariables.headers, auth);
      const used = [
        request.path,
        request.body,
        ...request.query.map((pair) => pair.value),
        ...request.headers.map((pair) => pair.value),
      ];
      const missing = [...new Set(used.flatMap((text) => missingVariables(text, variables)))];
      return { request: { ...withVariables, headers }, missing };
    },
    recordHistory(record) {
      data = { ...data, history: [record, ...data.history].slice(0, HISTORY_LIMIT) };
      persist();
    },
    history: () => data.history,
    relabel,
    dispose() {
      for (const clean of cleanups) clean();
      for (const clean of authCleanups) clean();
      authCleanups.length = 0;
    },
  };
}
