// Read-only review window of a verified submission: the files, the code review the teacher is
// writing (line comments with suggestions and a summary) and the correction's tests. It has no
// Node access and no review token: everything privileged goes through `window.reviewCode`.
import { createCodeEditor } from './code-editor';
import { mountReviewLayout } from './review-layout';
import type { ReviewCodeApi, ReviewCodeReadResult } from '../shared/review-code';
import type {
  ReviewAuthoringComment,
  ReviewAuthoringCommentInput,
  ReviewAuthoringState,
  ReviewSessionStatus,
} from '../shared/review-authoring';
import type { ReviewTestsView } from '../shared/ipc';

declare global {
  interface Window {
    readonly reviewCode: ReviewCodeApi;
  }
}

const COPY = {
  es: {
    title: 'Revisión del intento',
    summaryAttempt: 'Intento {attempt} · commit {commit}',
    summaryFiles: '{count} archivo(s) para revisar',
    files: '{count} archivo(s)',
    searchFiles: 'Buscar archivos',
    resizeTree: 'Ajustar el ancho de los archivos',
    resizeComments: 'Ajustar el ancho de los comentarios',
    searchResults: '{count} archivo(s)',
    noFiles: 'Ningún archivo coincide.',
    select: 'Elegí un archivo de la izquierda para leerlo.',
    current: 'Sin archivo',
    loading: 'Cargando…',
    binary: 'Archivo binario: no se muestra en el visor.',
    tooLarge:
      'Archivo demasiado grande para el visor ({size}). Abrilo desde el archivo del intento.',
    listFailed: 'No se pudieron listar los archivos.',
    editor: 'Código del intento',
    tabCode: 'Código',
    tabTests: 'Tests',
    tabNotes: 'Notas',
    templateToggle: 'Cambios vs template',
    templateFile: 'Ver archivo',
    templateTitle: 'Cambios contra el template',
    templateTruncated:
      'El diff es muy grande y está recortado: se muestran las primeras diferencias.',
    commentsTitle: 'Comentarios de la revisión',
    commentsHint: 'Seleccioná una o más líneas y escribí un comentario. Se envían con la revisión.',
    commentsEmpty: 'Todavía no hay comentarios.',
    commentAdd: 'Comentar selección',
    commentEdit: 'Editar',
    commentDelete: 'Borrar',
    commentBody: 'Comentario',
    commentSuggestion: 'Sugerencia (opcional)',
    commentCancel: 'Cancelar',
    commentSave: 'Guardar comentario',
    commentSaving: 'Guardando…',
    commentRangeOne: 'Línea {line}',
    commentRange: 'Líneas {start}–{end}',
    commentEditing: 'Editando el comentario de la línea {line}',
    commentSaved: 'Comentario guardado.',
    commentDeleted: 'Comentario borrado.',
    commentDeleteConfirm: '¿Borrar este comentario del borrador?',
    commentError: 'No se pudo guardar el comentario.',
    commentPublished: 'La revisión ya fue enviada; los comentarios quedaron publicados.',
    testsTitle: 'Tests',
    testsStart: 'Ejecutar tests',
    testsRunning: 'Ejecutando…',
    testsProgress: 'Ejecutando: {done} de {total}',
    testsFinished: '{passed} pasaron · {failed} fallaron',
    testsUnavailable: 'No se pudieron ejecutar los tests.',
    correctionTitle: 'Corrección',
    correctionHint: 'Resultado guardado de la corrección del intento.',
    runTitle: 'Ejecución',
    runHint: 'Corrida local con el runner del review.',
    noCorrection: 'La corrección no trae el detalle por test.',
    noRun: 'Los tests todavía no se ejecutaron desde el desktop.',
    noTestsResults: 'La corrida terminó sin encontrar tests.',
    testPassed: 'pasó',
    testFailed: 'falló',
    testSkipped: 'omitido',
    testRunning: 'corriendo',
    testUnknown: 'sin estado',
    notesTitle: 'Notas de la revisión',
    notesCommentsTitle: 'Comentarios en el código',
    notesCommentsHint: 'Se publican junto con el resumen, en la misma ronda.',
    notesHint:
      'La nota y los comentarios por línea se publican juntos como una ronda de revisión. Hasta enviarla, los comentarios quedan en borrador.',
    sessionRemaining: 'Vence en {time}',
    sessionWarning: 'La revisión vence en 15 minutos. Extendé desde la barra de sesión.',
    sessionExtend: 'Extender 1 h',
    sessionExtended: 'Revisión extendida.',
    sessionExtendFailed: 'No se pudo extender la revisión.',
    sessionMax: 'Máximo alcanzado',
    notesSaving: 'Guardando…',
    notesSaved: 'Borrador guardado.',
    pendingRestored: 'Comentario sin guardar recuperado.',
    summaryLabel: 'Resumen',
    send: 'Guardar borrador',
    sending: 'Guardando…',
    sent: 'Borrador guardado. Publicalo desde la web.',
    sendBlocked: 'Escribí una nota o agregá al menos un comentario para enviar.',
    sendPublished: 'Esta revisión ya fue enviada.',
    unauthorized: 'La sesión de revisión ya no es válida. Pedí un código nuevo.',
    conflict: 'La revisión cambió en otro lugar. Volvé a abrirla con un código nuevo.',
    unavailable: 'El servidor de revisión no está disponible.',
    network: 'No se pudo conectar con el servidor.',
    generic: 'No se pudo completar la operación.',
    publishError: 'No se pudo enviar la revisión.',
    summaryMissing: 'Sin resumen.',
  },
  en: {
    title: 'Submission review',
    summaryAttempt: 'Attempt {attempt} · commit {commit}',
    summaryFiles: '{count} file(s) to review',
    files: '{count} file(s)',
    searchFiles: 'Search files',
    resizeTree: 'Resize the file list',
    resizeComments: 'Resize the review comments',
    searchResults: '{count} file(s)',
    noFiles: 'No file matches.',
    select: 'Choose a file on the left to read it.',
    current: 'No file',
    loading: 'Loading…',
    binary: 'Binary file: not shown in the viewer.',
    tooLarge: 'File too large for the viewer ({size}). Open it from the attempt archive.',
    listFailed: 'The files could not be listed.',
    editor: 'Submission code',
    tabCode: 'Code',
    tabTests: 'Tests',
    tabNotes: 'Notes',
    templateToggle: 'Changes vs template',
    templateFile: 'View file',
    templateTitle: 'Changes vs the template',
    templateTruncated: 'The diff is too large and was cut: only the first differences are shown.',
    commentsTitle: 'Review comments',
    commentsHint: 'Select one or more lines and write a comment. It is sent with the review.',
    commentsEmpty: 'There are no comments yet.',
    commentAdd: 'Comment selection',
    commentEdit: 'Edit',
    commentDelete: 'Delete',
    commentBody: 'Comment',
    commentSuggestion: 'Suggestion (optional)',
    commentCancel: 'Cancel',
    commentSave: 'Save comment',
    commentSaving: 'Saving…',
    commentRangeOne: 'Line {line}',
    commentRange: 'Lines {start}–{end}',
    commentEditing: 'Editing the comment at line {line}',
    commentSaved: 'Comment saved.',
    commentDeleted: 'Comment deleted.',
    commentDeleteConfirm: 'Delete this draft comment?',
    commentError: 'The comment could not be saved.',
    commentPublished: 'The review was sent; its comments are published.',
    testsTitle: 'Tests',
    testsStart: 'Run tests',
    testsRunning: 'Running…',
    testsProgress: 'Running: {done} of {total}',
    testsFinished: '{passed} passed · {failed} failed',
    testsUnavailable: 'The tests could not run.',
    correctionTitle: 'Correction',
    correctionHint: 'Stored result of the attempt correction.',
    runTitle: 'Run',
    runHint: 'Local run with the review runner.',
    noCorrection: 'The correction does not carry per-test detail.',
    noRun: 'Tests have not been run from the desktop yet.',
    noTestsResults: 'The run found no tests.',
    testPassed: 'passed',
    testFailed: 'failed',
    testSkipped: 'skipped',
    testRunning: 'running',
    testUnknown: 'unknown',
    notesTitle: 'Review notes',
    notesCommentsTitle: 'Comments in the code',
    notesCommentsHint: 'They are published with the summary in the same round.',
    notesHint:
      'The note and the line comments are published together as one review round. Until it is sent, comments stay in the draft.',
    sessionRemaining: 'Expires in {time}',
    sessionWarning: 'The review expires in 15 minutes. Extend it from the session bar.',
    sessionExtend: 'Extend 1 h',
    sessionExtended: 'Review extended.',
    sessionExtendFailed: 'The review could not be extended.',
    sessionMax: 'Maximum reached',
    notesSaving: 'Saving…',
    notesSaved: 'Draft saved.',
    pendingRestored: 'Unsaved comment restored.',
    summaryLabel: 'Summary',
    send: 'Save draft',
    sending: 'Saving…',
    sent: 'Draft saved. Publish it from the web.',
    sendBlocked: 'Write a note or add at least one comment before sending.',
    sendPublished: 'This review was already sent.',
    unauthorized: 'The review session is no longer valid. Ask for a new code.',
    conflict: 'The review changed elsewhere. Open it again with a new code.',
    unavailable: 'The review server is not available.',
    network: 'The server could not be reached.',
    generic: 'The operation could not be completed.',
    publishError: 'The review could not be sent.',
    summaryMissing: 'No summary.',
  },
  pt: {
    title: 'Revisão da entrega',
    summaryAttempt: 'Tentativa {attempt} · commit {commit}',
    summaryFiles: '{count} arquivo(s) para revisar',
    files: '{count} arquivo(s)',
    searchFiles: 'Buscar arquivos',
    resizeTree: 'Ajustar a largura dos arquivos',
    resizeComments: 'Ajustar a largura dos comentários',
    searchResults: '{count} arquivo(s)',
    noFiles: 'Nenhum arquivo corresponde.',
    select: 'Escolha um arquivo à esquerda para ler.',
    current: 'Nenhum arquivo',
    loading: 'Carregando…',
    binary: 'Arquivo binário: não é exibido no visualizador.',
    tooLarge:
      'Arquivo grande demais para o visualizador ({size}). Abra-o a partir do arquivo da entrega.',
    listFailed: 'Não foi possível listar os arquivos.',
    editor: 'Código da entrega',
    tabCode: 'Código',
    tabTests: 'Testes',
    tabNotes: 'Notas',
    templateToggle: 'Mudanças vs template',
    templateFile: 'Ver arquivo',
    templateTitle: 'Mudanças contra o template',
    templateTruncated:
      'O diff é muito grande e foi cortado: apenas as primeiras diferenças são exibidas.',
    commentsTitle: 'Comentários da revisão',
    commentsHint:
      'Selecione uma ou mais linhas e escreva um comentário. Ele é enviado com a revisão.',
    commentsEmpty: 'Ainda não há comentários.',
    commentAdd: 'Comentar seleção',
    commentEdit: 'Editar',
    commentDelete: 'Apagar',
    commentBody: 'Comentário',
    commentSuggestion: 'Sugestão (opcional)',
    commentCancel: 'Cancelar',
    commentSave: 'Salvar comentário',
    commentSaving: 'Salvando…',
    commentRangeOne: 'Linha {line}',
    commentRange: 'Linhas {start}–{end}',
    commentEditing: 'Editando o comentário da linha {line}',
    commentSaved: 'Comentário salvo.',
    commentDeleted: 'Comentário apagado.',
    commentDeleteConfirm: 'Apagar este comentário do rascunho?',
    commentError: 'Não foi possível salvar o comentário.',
    commentPublished: 'A revisão já foi enviada; os comentários ficaram publicados.',
    testsTitle: 'Testes',
    testsStart: 'Executar testes',
    testsRunning: 'Executando…',
    testsProgress: 'Executando: {done} de {total}',
    testsFinished: '{passed} passaram · {failed} falharam',
    testsUnavailable: 'Não foi possível executar os testes.',
    correctionTitle: 'Correção',
    correctionHint: 'Resultado salvo da correção da tentativa.',
    runTitle: 'Execução',
    runHint: 'Execução local com o runner da revisão.',
    noCorrection: 'A correção não traz o detalhe por teste.',
    noRun: 'Os testes ainda não foram executados pelo desktop.',
    noTestsResults: 'A execução não encontrou testes.',
    testPassed: 'passou',
    testFailed: 'falhou',
    testSkipped: 'omitido',
    testRunning: 'executando',
    testUnknown: 'sem estado',
    notesTitle: 'Notas da revisão',
    notesCommentsTitle: 'Comentários no código',
    notesCommentsHint: 'São publicados com o resumo, na mesma rodada.',
    notesHint:
      'A nota e os comentários por linha são publicados juntos como uma rodada de revisão. Até enviar, os comentários ficam no rascunho.',
    sessionRemaining: 'Vence em {time}',
    sessionWarning: 'A revisão vence em 15 minutos. Estenda na barra da sessão.',
    sessionExtend: 'Estender 1 h',
    sessionExtended: 'Revisão estendida.',
    sessionExtendFailed: 'Não foi possível estender a revisão.',
    sessionMax: 'Máximo atingido',
    notesSaving: 'Salvando…',
    notesSaved: 'Rascunho salvo.',
    pendingRestored: 'Comentário não salvo recuperado.',
    summaryLabel: 'Resumo',
    send: 'Salvar rascunho',
    sending: 'Salvando…',
    sent: 'Rascunho salvo. Publique-o na web.',
    sendBlocked: 'Escreva uma nota ou adicione pelo menos um comentário antes de enviar.',
    sendPublished: 'Esta revisão já foi enviada.',
    unauthorized: 'A sessão de revisão não é mais válida. Peça um código novo.',
    conflict: 'A revisão mudou em outro lugar. Abra-a de novo com um código novo.',
    unavailable: 'O servidor de revisão não está disponível.',
    network: 'Não foi possível conectar com o servidor.',
    generic: 'Não foi possível concluir a operação.',
    publishError: 'Não foi possível enviar a revisão.',
    summaryMissing: 'Sem resumo.',
  },
} as const;

type Copy = Record<keyof (typeof COPY)['es'], string>;

const locale = (() => {
  const value = new URLSearchParams(location.search).get('locale');
  return value === 'en' || value === 'pt' ? value : 'es';
})();
const copy: Copy = COPY[locale];
const fill = (text: string, values: Record<string, string>): string =>
  text.replace(/\{(\w+)\}/g, (_match, key: string) => values[key] ?? '');
const formatSize = (bytes: number): string => `${(bytes / (1024 * 1024)).toFixed(1)} MB`;

function required(id: string): HTMLElement {
  const element = document.getElementById(id);
  if (element === null) throw new Error(`The review code page is incomplete: ${id}`);
  return element;
}

function setText(id: string, text: string): void {
  const element = document.getElementById(id);
  if (element !== null) element.textContent = text;
}

function setStatus(
  element: HTMLElement,
  message: string,
  tone: 'neutral' | 'danger' | 'success',
): void {
  element.textContent = message;
  element.dataset['tone'] = tone;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : String(error);

function errorCopy(error: unknown): string {
  const message = messageOf(error);
  if (message.includes('unauthorized')) return copy.unauthorized;
  if (message.includes('conflict')) return copy.conflict;
  if (message.includes('unavailable')) return copy.unavailable;
  if (message.includes('network')) return copy.network;
  if (message.includes('invalid')) return copy.generic;
  return copy.generic;
}

document.documentElement.lang = locale;
document.title = copy.title;
setText('review-code-title', copy.title);
setText('review-tab-code', copy.tabCode);
setText('review-tab-tests', copy.tabTests);
setText('review-tab-notes', copy.tabNotes);
setText('review-template-toggle', copy.templateToggle);
setText('review-template-truncated', copy.templateTruncated);
setText('review-comment-add', copy.commentAdd);
setText('review-comment-body-label', copy.commentBody);
setText('review-comment-suggestion-label', copy.commentSuggestion);
setText('review-comment-cancel', copy.commentCancel);
setText('review-comment-save', copy.commentSave);
setText('review-comments-title', copy.commentsTitle);
setText('review-comments-hint', copy.commentsHint);
setText('review-tests-title', copy.testsTitle);
setText('review-tests-start', copy.testsStart);
setText('review-tests-correction-title', copy.correctionTitle);
setText('review-tests-correction-hint', copy.correctionHint);
setText('review-tests-run-title', copy.runTitle);
setText('review-tests-run-hint', copy.runHint);
setText('review-notes-title', copy.notesTitle);
setText('review-notes-hint', copy.notesHint);
setText('review-notes-comments-title', copy.notesCommentsTitle);
setText('review-notes-comments-hint', copy.notesCommentsHint);
setText('review-summary-label', copy.summaryLabel);
setText('review-send', copy.send);

const summary = required('review-code-summary') as HTMLParagraphElement;
const tree = required('review-code-tree');
const roots = required('review-roots');
const fileSearch = required('review-file-search') as HTMLInputElement;
const searchStatus = required('review-search-status') as HTMLParagraphElement;
fileSearch.placeholder = copy.searchFiles;
fileSearch.setAttribute('aria-label', copy.searchFiles);
const diffView = required('review-diff-view');
const diffPre = required('review-diff-pre') as HTMLPreElement;
const current = required('review-code-current') as HTMLParagraphElement;
const host = required('review-code-monaco');
const commentAdd = required('review-comment-add') as HTMLButtonElement;
const templateToggle = required('review-template-toggle') as HTMLButtonElement;
const templateTruncated = required('review-template-truncated') as HTMLParagraphElement;
const editorSection = required('review-code-editor');
const codePanel = required('review-panel-code');
const treeSplitter = required('review-split-tree');
const commentsSplitter = required('review-split-comments');
const commentForm = required('review-comment-form') as HTMLFormElement;
const commentRange = required('review-comment-range') as HTMLParagraphElement;
const commentBody = required('review-comment-body') as HTMLTextAreaElement;
const commentSuggestion = required('review-comment-suggestion') as HTMLTextAreaElement;
const commentCancel = required('review-comment-cancel') as HTMLButtonElement;
const commentSave = required('review-comment-save') as HTMLButtonElement;
const commentStatus = required('review-comment-status') as HTMLParagraphElement;
const commentList = required('review-comment-list') as HTMLUListElement;
const notesCommentList = required('review-notes-comment-list') as HTMLUListElement;
const commentsPanel = required('review-comments-panel');
const notesCommentsPanel = required('review-notes-comments-panel');
const sessionBar = required('review-session');
const sessionRemaining = required('review-session-remaining');
const sessionExtend = required('review-session-extend') as HTMLButtonElement;
const sessionCap = required('review-session-cap');
const reviewToast = required('review-toast');

/** A panel that only scrolls vertically: a focus must not shift its content sideways. */
function lockHorizontalScroll(panel: HTMLElement): void {
  panel.addEventListener(
    'scroll',
    () => {
      if (panel.scrollLeft !== 0) panel.scrollLeft = 0;
    },
    { passive: true },
  );
  panel.addEventListener('focusin', () => {
    panel.scrollLeft = 0;
    // A long path inside a focused button can scroll its own text; bring every path back to its
    // start so the ellipsis always trims the end, never the beginning.
    for (const path of panel.querySelectorAll<HTMLElement>('.review-comment__path')) {
      path.scrollLeft = 0;
    }
  });
}

lockHorizontalScroll(commentsPanel);
lockHorizontalScroll(notesCommentsPanel);
const testsStart = required('review-tests-start') as HTMLButtonElement;
const testsSummary = required('review-tests-summary') as HTMLParagraphElement;
const testsBar = required('review-tests-bar');
const testsFill = required('review-tests-fill');
const correctionList = required('review-tests-correction') as HTMLUListElement;
const runList = required('review-tests-run') as HTMLUListElement;
const notes = required('review-summary') as HTMLTextAreaElement;
const send = required('review-send') as HTMLButtonElement;
const reviewStatus = required('review-status') as HTMLParagraphElement;
treeSplitter.setAttribute('aria-label', copy.resizeTree);
treeSplitter.title = copy.resizeTree;
commentsSplitter.setAttribute('aria-label', copy.resizeComments);
commentsSplitter.title = copy.resizeComments;
mountReviewLayout({
  panel: codePanel,
  treeSplitter,
  commentsSplitter,
  storage: window.localStorage,
}).start();

let sessionStatus: ReviewSessionStatus | null = null;
let sessionWarnedFor: string | null = null;
let toastTimer: ReturnType<typeof setTimeout> | undefined;
let notesSaveTimer: ReturnType<typeof setTimeout> | undefined;
let lastSavedSummary: string | null = null;
let notesDirty = false;
let pendingRestoreTried = false;

const PENDING_COMMENT_KEY = 'tpi.review.pending-comment';

interface PendingComment {
  readonly attemptId: string;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly suggestion: string;
  readonly editingCommentId: string | null;
}

function showReviewToast(message: string): void {
  if (toastTimer !== undefined) clearTimeout(toastTimer);
  reviewToast.textContent = message;
  reviewToast.hidden = false;
  toastTimer = setTimeout(() => {
    reviewToast.hidden = true;
    toastTimer = undefined;
  }, 3_000);
}

function remainingLabel(milliseconds: number): string {
  const totalSeconds = Math.max(0, Math.ceil(milliseconds / 1_000));
  const hours = Math.floor(totalSeconds / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${String(hours)} h ${String(minutes)} min`;
  if (minutes > 0) return `${String(minutes)} min ${String(seconds)} s`;
  return `${String(seconds)} s`;
}

function renderSession(): void {
  const current = sessionStatus;
  if (current === null || !current.active || current.expiresAt === null) {
    sessionBar.hidden = true;
    return;
  }
  const expires = Date.parse(current.expiresAt);
  const extendable = current.extendableAt === null ? NaN : Date.parse(current.extendableAt);
  if (Number.isNaN(expires)) {
    sessionBar.hidden = true;
    return;
  }
  const now = Date.now();
  const remaining = Math.max(0, expires - now);
  const inWindow = !Number.isNaN(extendable) && now >= extendable;
  sessionBar.hidden = false;
  sessionBar.classList.toggle('is-warning', inWindow);
  sessionRemaining.textContent = fill(copy.sessionRemaining, {
    time: remainingLabel(remaining),
  });
  sessionExtend.textContent = copy.sessionExtend;
  sessionExtend.hidden = !(inWindow && current.canExtend);
  sessionCap.textContent = copy.sessionMax;
  const maxReached =
    inWindow && !current.canExtend && current.maxExpiresAt !== null && remaining > 0;
  sessionCap.hidden = !maxReached;
  if (inWindow && current.expiresAt !== sessionWarnedFor) {
    sessionWarnedFor = current.expiresAt;
    showReviewToast(copy.sessionWarning);
  } else if (!inWindow) {
    sessionWarnedFor = null;
  }
}

function applySession(next: ReviewSessionStatus): void {
  sessionStatus = next;
  renderSession();
}

async function extendReview(): Promise<void> {
  if (sessionStatus === null || !sessionStatus.canExtend) return;
  sessionExtend.disabled = true;
  try {
    const next = await window.reviewCode.extendSession();
    applySession(next);
    showReviewToast(copy.sessionExtended);
  } catch {
    showReviewToast(copy.sessionExtendFailed);
  } finally {
    sessionExtend.disabled = false;
    renderSession();
  }
}

async function saveNotesDraft(announce: boolean): Promise<void> {
  if (authoring === null || authoring.published) return;
  const text = notes.value.trim();
  if (text === lastSavedSummary) {
    notesDirty = false;
    return;
  }
  if (announce) setStatus(reviewStatus, copy.notesSaving, 'neutral');
  try {
    const saved = await window.reviewCode.saveDraft(text === '' ? null : text);
    lastSavedSummary = saved.summary.trim();
    notesDirty = false;
    authoring = { ...authoring, summary: saved.summary };
    if (announce) setStatus(reviewStatus, copy.notesSaved, 'success');
  } catch {
    if (announce) setStatus(reviewStatus, copy.publishError, 'danger');
  }
}

function scheduleNotesSave(): void {
  if (notesSaveTimer !== undefined) clearTimeout(notesSaveTimer);
  notesSaveTimer = setTimeout(() => {
    notesSaveTimer = undefined;
    void saveNotesDraft(false);
  }, 1_000);
}

async function flushDraft(): Promise<void> {
  if (notesSaveTimer !== undefined) {
    clearTimeout(notesSaveTimer);
    notesSaveTimer = undefined;
  }
  await saveNotesDraft(false);
}

function readPendingComment(): PendingComment | null {
  try {
    const raw = window.localStorage.getItem(PENDING_COMMENT_KEY);
    if (raw === null) return null;
    const value = JSON.parse(raw) as Record<string, unknown>;
    const attemptId = typeof value['attemptId'] === 'string' ? value['attemptId'] : null;
    const path = typeof value['path'] === 'string' ? value['path'] : null;
    const startLine = value['startLine'];
    const endLine = value['endLine'];
    const body = typeof value['body'] === 'string' ? value['body'] : null;
    const suggestion = typeof value['suggestion'] === 'string' ? value['suggestion'] : '';
    if (attemptId === null || path === null || body === null) return null;
    if (typeof startLine !== 'number' || typeof endLine !== 'number') return null;
    if (!Number.isInteger(startLine) || !Number.isInteger(endLine)) return null;
    const editingCommentId =
      typeof value['editingCommentId'] === 'string' ? value['editingCommentId'] : null;
    return { attemptId, path, startLine, endLine, body, suggestion, editingCommentId };
  } catch {
    return null;
  }
}

function writePendingComment(): void {
  if (authoring === null || authoring.published || currentPath === null) return;
  if (commentRangeValue === null || commentForm.hidden) return;
  if (
    commentBody.value.trim() === '' &&
    commentSuggestion.value.trim() === '' &&
    editingCommentId === null
  ) {
    clearPendingComment();
    return;
  }
  const attemptId = authoring.attemptId;
  if (attemptId === undefined) return;
  const pending: PendingComment = {
    attemptId,
    path: currentPath,
    startLine: commentRangeValue.startLine,
    endLine: commentRangeValue.endLine,
    body: commentBody.value,
    suggestion: commentSuggestion.value,
    editingCommentId,
  };
  try {
    window.localStorage.setItem(PENDING_COMMENT_KEY, JSON.stringify(pending));
  } catch {
    // Storage can be unavailable; the saved comments are still on the server.
  }
}

function clearPendingComment(): void {
  try {
    window.localStorage.removeItem(PENDING_COMMENT_KEY);
  } catch {
    // Nothing to clear.
  }
}

function maybeRestorePendingComment(): void {
  if (pendingRestoreTried || authoring === null || authoring.published) return;
  if (allPaths.length === 0) return;
  pendingRestoreTried = true;
  const pending = readPendingComment();
  if (pending === null) return;
  if (authoring.attemptId !== undefined && pending.attemptId !== authoring.attemptId) {
    clearPendingComment();
    return;
  }
  if (!allPaths.includes(pending.path)) {
    clearPendingComment();
    return;
  }
  void openFile(pending.path, undefined, pending.startLine, true).then(() => {
    const comment = authoring?.comments.find(
      (candidate) => candidate.commentId === pending.editingCommentId,
    );
    editingCommentId = comment === undefined ? null : comment.commentId;
    commentRangeValue = { startLine: pending.startLine, endLine: pending.endLine };
    commentBody.value = pending.body;
    commentSuggestion.value = pending.suggestion;
    commentForm.hidden = false;
    renderCommentRange();
    setStatus(commentStatus, copy.pendingRestored, 'neutral');
    commentBody.focus();
  });
}

const tabButtons = {
  code: required('review-tab-code') as HTMLButtonElement,
  tests: required('review-tab-tests') as HTMLButtonElement,
  notes: required('review-tab-notes') as HTMLButtonElement,
};
const panels = {
  code: required('review-panel-code'),
  tests: required('review-panel-tests'),
  notes: required('review-panel-notes'),
};

const editor = createCodeEditor(host, { language: 'plaintext', ariaLabel: copy.editor });
editor.setReadOnly(true);

let currentPath: string | null = null;
let editingCommentId: string | null = null;
let commentRangeValue: { readonly startLine: number; readonly endLine: number } | null = null;
let authoring: ReviewAuthoringState | null = null;
let testsView: ReviewTestsView | null = null;
let templateMode = false;

const languageOf = (path: string): 'java' | 'plaintext' =>
  path.endsWith('.java') ? 'java' : 'plaintext';

function shortSha(sha: string | null | undefined): string {
  return sha === null || sha === undefined || sha === '' ? '' : sha.slice(0, 7);
}

function renderHeader(): void {
  const attempt = authoring?.attemptId;
  const commit = shortSha(authoring?.submittedSha);
  if (attempt !== undefined && commit !== '') {
    summary.textContent = fill(copy.summaryAttempt, { attempt, commit });
    return;
  }
  summary.textContent = fill(copy.summaryFiles, { count: String(fileCount) });
}

let fileCount = 0;
let allPaths: readonly string[] = [];
let rootFilter: string | null = null;
let searchQuery = '';
let lastRootFilter: string | null | undefined;
const openFolders = new Set<string>();

function rootOf(path: string): string {
  const segments = path.split('/');
  const first = segments[0] ?? '';
  if (first === 'components' && segments.length > 2) return `${first}/${segments[1] ?? ''}`;
  if (first === 'frontend') return 'frontend';
  return segments.length > 1 ? first : '.';
}

interface MutableFolder {
  readonly name: string;
  readonly path: string;
  readonly folders: Map<string, MutableFolder>;
  readonly files: { readonly name: string; readonly path: string }[];
}

interface FolderNode {
  readonly name: string;
  readonly path: string;
  readonly folders: readonly FolderNode[];
  readonly files: readonly { readonly name: string; readonly path: string }[];
}

/** Builds the folder tree of the visible paths. A selected root is stripped from the labels. */
function treeOf(paths: readonly string[], root: string | null): FolderNode {
  const rootFolder: MutableFolder = { name: '', path: '', folders: new Map(), files: [] };
  const start = root === null ? 0 : root.split('/').length;
  for (const path of paths) {
    const segments = path.split('/');
    let node = rootFolder;
    for (let index = start; index < segments.length - 1; index += 1) {
      const segment = segments[index] ?? '';
      let child = node.folders.get(segment);
      if (child === undefined) {
        child = {
          name: segment,
          path: segments.slice(0, index + 1).join('/'),
          folders: new Map(),
          files: [],
        };
        node.folders.set(segment, child);
      }
      node = child;
    }
    node.files.push({ name: segments[segments.length - 1] ?? path, path });
  }
  return finalize(rootFolder);
}

function finalize(folder: MutableFolder): FolderNode {
  const folders = [...folder.folders.values()]
    .sort((left, right) => left.name.localeCompare(right.name))
    .map(finalize);
  const files = [...folder.files].sort((left, right) => left.name.localeCompare(right.name));
  return { name: folder.name, path: folder.path, folders, files };
}

function iconOf(kind: 'folder' | 'file'): SVGSVGElement {
  const icon = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  icon.setAttribute('viewBox', '0 0 16 16');
  icon.setAttribute('aria-hidden', 'true');
  icon.setAttribute('class', kind === 'folder' ? 'review-folder__icon' : 'review-file__icon');
  const shape = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  shape.setAttribute(
    'd',
    kind === 'folder'
      ? 'M1.8 4.2h4.1l1.2 1.5h7.1v7.6H1.8z'
      : 'M4.2 1.8h4.7l3.1 3.1v9.3H4.2zM8.9 1.8v3.3h3.1',
  );
  shape.setAttribute('fill', 'none');
  shape.setAttribute('stroke', 'currentColor');
  shape.setAttribute('stroke-width', '1.2');
  shape.setAttribute('stroke-linejoin', 'round');
  icon.append(shape);
  return icon;
}

function fileButton(file: { readonly name: string; readonly path: string }): HTMLButtonElement {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'review-file';
  button.title = file.path;
  const name = document.createElement('span');
  name.className = 'review-file__name';
  name.textContent = file.name;
  button.append(iconOf('file'), name);
  if (file.path === currentPath) button.setAttribute('aria-current', 'true');
  button.addEventListener('click', () => {
    void openFile(file.path, button);
  });
  return button;
}

function folderElement(folder: FolderNode): HTMLDetailsElement {
  const details = document.createElement('details');
  details.className = 'review-folder';
  details.open = searchQuery !== '' || openFolders.has(folder.path);
  const summary = document.createElement('summary');
  summary.className = 'review-folder__summary';
  summary.title = folder.path;
  const name = document.createElement('span');
  name.className = 'review-folder__name';
  name.textContent = folder.name;
  summary.append(iconOf('folder'), name);
  details.append(summary);
  details.addEventListener('toggle', () => {
    if (details.open) openFolders.add(folder.path);
    else openFolders.delete(folder.path);
  });
  for (const child of folder.folders) details.append(folderElement(child));
  for (const file of folder.files) details.append(fileButton(file));
  return details;
}

const COMPONENTS_PREFIX = 'components/';

function rootLabel(name: string): string {
  return name.startsWith(COMPONENTS_PREFIX) ? name.slice(COMPONENTS_PREFIX.length) : name;
}

function renderRoots(): void {
  const names = [...new Set(allPaths.map(rootOf))];
  const activeRoot = searchQuery === '' ? rootFilter : null;
  roots.replaceChildren(
    ...names.map((name) => {
      const button = document.createElement('button');
      button.type = 'button';
      button.role = 'tab';
      button.textContent = rootLabel(name);
      button.title = name;
      button.setAttribute('aria-label', name);
      button.setAttribute('aria-selected', String(activeRoot === name));
      button.addEventListener('click', () => {
        rootFilter = rootFilter === name ? null : name;
        fileSearch.value = '';
        searchQuery = '';
        renderTree();
      });
      return button;
    }),
  );
  roots.hidden = names.length <= 1;
}

function firstFile(folder: FolderNode): string | undefined {
  const direct = folder.files[0];
  if (direct !== undefined) return direct.path;
  for (const child of folder.folders) {
    const found = firstFile(child);
    if (found !== undefined) return found;
  }
  return undefined;
}

/** Opens only the folders that contain the file, not the whole tree. */
function openAncestors(path: string, root: string | null): void {
  const segments = path.split('/');
  const start = root === null ? 0 : root.split('/').length;
  for (let index = start + 1; index < segments.length; index += 1) {
    openFolders.add(segments.slice(0, index).join('/'));
  }
}

function renderTree(): void {
  const rootChanged = lastRootFilter !== rootFilter;
  lastRootFilter = rootFilter;
  const query = searchQuery.toLowerCase();
  // A search looks in the whole submission, not only in the selected root.
  const effectiveRoot = query === '' ? rootFilter : null;
  if (rootChanged) openFolders.clear();
  const visible = allPaths.filter(
    (path) =>
      (effectiveRoot === null || rootOf(path) === effectiveRoot) &&
      (query === '' || path.toLowerCase().includes(query)),
  );
  const rootNode = treeOf(visible, effectiveRoot);
  const focusPath =
    currentPath !== null && visible.includes(currentPath)
      ? currentPath
      : (rootNode.files[0]?.path ?? firstFile(rootNode) ?? visible[0]);
  if (focusPath !== undefined && query === '') openAncestors(focusPath, effectiveRoot);
  if (visible.length === 0) {
    const empty = document.createElement('p');
    empty.className = 'review-tree-empty';
    empty.textContent = copy.noFiles;
    tree.replaceChildren(empty);
  } else {
    tree.replaceChildren(
      ...rootNode.folders.map((folder) => folderElement(folder)),
      ...rootNode.files.map((file) => fileButton(file)),
    );
  }
  searchStatus.textContent =
    query === '' ? '' : fill(copy.searchResults, { count: String(visible.length) });
  renderRoots();
  if (visible.length === 0 || query !== '') return;
  const current = tree.querySelector('button[aria-current="true"]');
  if (current === null && focusPath !== undefined) {
    const button = [...tree.querySelectorAll('button')].find(
      (candidate) => candidate.title === focusPath,
    );
    if (button instanceof HTMLButtonElement) button.click();
  }
}

fileSearch.addEventListener('input', () => {
  searchQuery = fileSearch.value.trim();
  renderTree();
});
fileSearch.addEventListener('keydown', (event) => {
  if (event.key !== 'Enter') return;
  const first = tree.querySelector('button');
  if (first instanceof HTMLButtonElement) {
    event.preventDefault();
    first.click();
  }
});

function renderDiff(patch: string): void {
  diffPre.replaceChildren(
    ...patch.split('\n').map((line) => {
      const span = document.createElement('span');
      if (line.startsWith('+++') || line.startsWith('---') || line.startsWith('@@')) {
        span.className = 'review-diff__meta';
      } else if (line.startsWith('+')) {
        span.className = 'review-diff__add';
      } else if (line.startsWith('-')) {
        span.className = 'review-diff__del';
      } else {
        span.className = 'review-diff__context';
      }
      span.textContent = `${line}\n`;
      return span;
    }),
  );
}

function renderCommentRange(): void {
  if (commentRangeValue === null) {
    commentRange.textContent = '';
    return;
  }
  const { startLine, endLine } = commentRangeValue;
  commentRange.textContent =
    startLine === endLine
      ? fill(copy.commentRangeOne, { line: String(startLine) })
      : fill(copy.commentRange, { start: String(startLine), end: String(endLine) });
}

function commentRangeText(comment: ReviewAuthoringComment): string {
  return comment.startLine === comment.endLine
    ? fill(copy.commentRangeOne, { line: String(comment.startLine) })
    : fill(copy.commentRange, { start: String(comment.startLine), end: String(comment.endLine) });
}

function commentItem(comment: ReviewAuthoringComment): HTMLLIElement {
  const item = document.createElement('li');
  item.className = 'review-comment';
  const head = document.createElement('div');
  head.className = 'review-comment__head';
  const path = document.createElement('button');
  path.type = 'button';
  path.className = 'review-comment__path';
  path.textContent = `${comment.path}:${commentRangeText(comment)}`;
  path.addEventListener('focus', () => {
    path.scrollLeft = 0;
  });
  path.addEventListener('click', () => {
    selectTab('code');
    void openFile(comment.path, undefined, comment.startLine);
  });
  head.append(path);
  item.append(head);
  const body = document.createElement('p');
  body.className = 'review-comment__body';
  body.textContent = comment.body;
  item.append(body);
  if (comment.suggestion !== null) {
    const suggestion = document.createElement('p');
    suggestion.className = 'review-comment__suggestion';
    suggestion.textContent = comment.suggestion;
    item.append(suggestion);
  }
  if (authoring?.published !== true) {
    const actions = document.createElement('div');
    actions.className = 'review-comment__actions';
    const edit = document.createElement('button');
    edit.type = 'button';
    edit.textContent = copy.commentEdit;
    edit.addEventListener('click', () => {
      selectTab('code');
      void openCommentForm(comment);
    });
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.textContent = copy.commentDelete;
    remove.addEventListener('click', () => {
      void deleteComment(comment);
    });
    actions.append(edit, remove);
    item.append(actions);
  }
  return item;
}

function renderCommentList(list: HTMLUListElement): void {
  list.replaceChildren();
  if (authoring === null) {
    const item = document.createElement('li');
    item.className = 'review-hint';
    item.textContent = copy.commentsEmpty;
    list.append(item);
    return;
  }
  if (authoring.published) {
    const item = document.createElement('li');
    item.className = 'review-hint';
    item.textContent = copy.commentPublished;
    list.append(item);
  }
  if (authoring.comments.length === 0) {
    const item = document.createElement('li');
    item.className = 'review-hint';
    item.textContent = copy.commentsEmpty;
    list.append(item);
    return;
  }
  for (const comment of authoring.comments) list.append(commentItem(comment));
}

function renderComments(): void {
  renderCommentList(commentList);
  renderCommentList(notesCommentList);
}

function renderCorrection(): void {
  correctionList.replaceChildren();
  if (authoring === null || authoring.tests.length === 0) {
    const item = document.createElement('li');
    item.className = 'review-hint';
    item.textContent = copy.noCorrection;
    correctionList.append(item);
    return;
  }
  for (const test of authoring.tests) {
    const item = document.createElement('li');
    item.className = 'review-test';
    const name = document.createElement('span');
    name.className = 'review-test__name';
    name.textContent = test.name;
    const status = document.createElement('span');
    status.className = 'review-test__status';
    status.dataset['status'] = test.status;
    status.textContent = testStatusText(test.status);
    item.append(name, status);
    if (test.durationMs !== null || test.message !== null) {
      const meta = document.createElement('span');
      meta.className = 'review-test__meta';
      meta.textContent = [
        test.durationMs === null ? '' : `${test.durationMs} ms`,
        test.message ?? '',
      ]
        .filter(Boolean)
        .join(' · ');
      item.append(meta);
    }
    correctionList.append(item);
  }
}

function testStatusText(status: ReviewAuthoringState['tests'][number]['status']): string {
  switch (status) {
    case 'PASSED':
      return copy.testPassed;
    case 'FAILED':
      return copy.testFailed;
    case 'SKIPPED':
      return copy.testSkipped;
    default:
      return copy.testUnknown;
  }
}

function runStatusText(status: string): string {
  switch (status) {
    case 'pass':
      return copy.testPassed;
    case 'fail':
      return copy.testFailed;
    case 'running':
      return copy.testRunning;
    default:
      return copy.testUnknown;
  }
}

function renderRun(): void {
  runList.replaceChildren();
  if (testsView === null || testsView.tests.length === 0) {
    const item = document.createElement('li');
    item.className = 'review-hint';
    item.textContent =
      testsView === null || testsView.kind === 'idle'
        ? copy.noRun
        : testsView.kind === 'unavailable'
          ? (testsView.detail ?? copy.testsUnavailable)
          : testsView.kind === 'running'
            ? copy.testsRunning
            : copy.noTestsResults;
    runList.append(item);
    return;
  }
  for (const test of testsView.tests) {
    const item = document.createElement('li');
    item.className = 'review-test';
    const name = document.createElement('span');
    name.className = 'review-test__name';
    name.textContent = test.name;
    const status = document.createElement('span');
    status.className = 'review-test__status';
    status.dataset['status'] = test.status;
    status.textContent = runStatusText(test.status);
    item.append(name, status);
    const meta = document.createElement('span');
    meta.className = 'review-test__meta';
    meta.textContent = test.component;
    item.append(meta);
    runList.append(item);
  }
}

function setBar(
  percentage: number,
  state: 'accent' | 'pass' | 'fail',
  indeterminate: boolean,
  statuses: readonly string[] = [],
): void {
  testsBar.dataset['state'] = state;
  testsBar.dataset['indeterminate'] = indeterminate ? 'true' : 'false';
  const value = Math.max(0, Math.min(100, Math.round(percentage)));
  testsFill.style.width = `${String(value)}%`;
  testsBar.setAttribute('aria-valuenow', String(value));
  testsFill.replaceChildren(
    ...statuses.map((status) => {
      const segment = document.createElement('span');
      segment.className = 'review-tests__segment';
      segment.dataset['status'] = status;
      return segment;
    }),
  );
}

function renderTests(): void {
  renderCorrection();
  renderRun();
  if (testsView !== null && testsView.kind === 'running') {
    const done = testsView.passed + testsView.failed;
    const total = testsView.total ?? testsView.tests.length;
    testsSummary.textContent =
      total > 0
        ? fill(copy.testsProgress, { done: String(done), total: String(total) })
        : copy.testsRunning;
    setBar(
      total > 0 ? (done / total) * 100 : 0,
      'accent',
      total === 0,
      testsView.tests.filter((test) => test.status !== 'running').map((test) => test.status),
    );
    testsStart.disabled = true;
    testsStart.textContent = copy.testsRunning;
    return;
  }
  testsStart.disabled = false;
  testsStart.textContent = copy.testsStart;
  if (testsView !== null && (testsView.kind === 'done' || testsView.kind === 'failed')) {
    if (testsView.tests.length === 0) {
      testsSummary.textContent = copy.noTestsResults;
      setBar(0, 'accent', false);
      return;
    }
    testsSummary.textContent = fill(copy.testsFinished, {
      passed: String(testsView.passed),
      failed: String(testsView.failed),
    });
    setBar(
      100,
      testsView.failed > 0 ? 'fail' : 'pass',
      false,
      testsView.tests.map((test) => test.status),
    );
    return;
  }
  if (testsView !== null && testsView.kind === 'unavailable') {
    testsSummary.textContent = testsView.detail ?? copy.testsUnavailable;
    setBar(0, 'accent', false);
    return;
  }
  const correction = authoring?.tests ?? [];
  const passed = correction.filter((test) => test.status === 'PASSED').length;
  const failed = correction.filter((test) => test.status === 'FAILED').length;
  const total = correction.length;
  if (total > 0) {
    testsSummary.textContent = fill(copy.testsFinished, {
      passed: String(passed),
      failed: String(failed),
    });
    setBar(
      100,
      failed > 0 ? 'fail' : 'pass',
      false,
      correction.map((test) => test.status),
    );
    return;
  }
  testsSummary.textContent = copy.noRun;
  setBar(0, 'accent', false);
}

function renderNotes(): void {
  if (!notesDirty) {
    notes.value = authoring?.summary ?? '';
    lastSavedSummary = notes.value.trim();
  }
  notes.readOnly = authoring?.published === true;
  const hasContent =
    authoring !== null && (authoring.comments.length > 0 || notes.value.trim() !== '');
  send.disabled = authoring === null || authoring.published || !hasContent;
  if (authoring?.published === true) {
    setStatus(reviewStatus, copy.sendPublished, 'success');
  }
}

function renderAll(): void {
  if (templateMode && authoring?.templateDiff == null) {
    templateMode = false;
    templateToggle.textContent = copy.templateToggle;
    if (currentPath !== null) void openFile(currentPath, undefined);
  }
  renderHeader();
  templateToggle.hidden = authoring?.templateDiff == null;
  renderComments();
  renderTests();
  renderNotes();
  commentAdd.disabled = authoring?.published === true || templateMode;
  commentForm.hidden = true;
}

async function refreshAuthoring(): Promise<void> {
  authoring = await window.reviewCode.authoring();
  renderAll();
  maybeRestorePendingComment();
}

async function openFile(
  path: string,
  button: HTMLButtonElement | undefined,
  line?: number,
  keepForm = false,
): Promise<void> {
  templateMode = false;
  templateToggle.textContent = copy.templateToggle;
  // Leaving the template view must also restore the editor and hide the diff, or the new file
  // would keep the previous diff under a header that names another path.
  host.hidden = false;
  diffView.hidden = true;
  templateTruncated.hidden = true;
  editorSection.classList.remove('review-code__editor--truncated');
  commentAdd.disabled = authoring?.published === true;
  currentPath = path;
  if (!keepForm) {
    commentForm.hidden = true;
    editingCommentId = null;
  }
  const target =
    button ?? [...tree.querySelectorAll('button')].find((candidate) => candidate.title === path);
  const visible = target !== undefined && target.getClientRects().length > 0;
  if (!visible) {
    // A comment can point to a file inside a closed folder, or to another root: reveal it.
    if (allPaths.includes(path)) {
      if (rootFilter !== null && rootOf(path) !== rootFilter) rootFilter = rootOf(path);
      renderTree();
    }
  } else {
    for (const other of tree.querySelectorAll('button')) {
      other.removeAttribute('aria-current');
    }
    target.setAttribute('aria-current', 'true');
  }
  current.textContent = path;
  editor.setLanguage(languageOf(path));
  editor.setValue(copy.loading);
  editor.setAriaLabel(`${copy.editor}: ${path}`);
  try {
    const result: ReviewCodeReadResult = await window.reviewCode.read(path);
    if (result.kind === 'too-large') {
      editor.setValue(fill(copy.tooLarge, { size: formatSize(result.bytes) }));
    } else if (result.kind === 'binary' || result.text === '') {
      editor.setValue(copy.binary);
    } else {
      editor.setValue(result.text);
    }
    if (line !== undefined) editor.revealLine(line);
  } catch {
    editor.setValue(copy.binary);
  }
  editor.setReadOnly(true);
}

async function openCommentForm(comment?: ReviewAuthoringComment): Promise<void> {
  if (authoring?.published === true) return;
  if (comment !== undefined) {
    await openFile(comment.path, undefined, comment.startLine, true);
    editingCommentId = comment.commentId;
    commentRangeValue = { startLine: comment.startLine, endLine: comment.endLine };
    commentBody.value = comment.body;
    commentSuggestion.value = comment.suggestion ?? '';
    setStatus(
      commentStatus,
      fill(copy.commentEditing, { line: String(comment.startLine) }),
      'neutral',
    );
  } else {
    if (currentPath === null) {
      setStatus(commentStatus, copy.select, 'danger');
      return;
    }
    const range = editor.getSelectionRange();
    if (range === null) return;
    editingCommentId = null;
    commentRangeValue = range;
    commentBody.value = '';
    commentSuggestion.value = '';
    setStatus(commentStatus, '', 'neutral');
  }
  renderCommentRange();
  commentForm.hidden = false;
  commentBody.focus();
}

function commentInput(): ReviewAuthoringCommentInput | null {
  if (currentPath === null || commentRangeValue === null) return null;
  const body = commentBody.value.trim();
  if (body === '') {
    setStatus(commentStatus, copy.commentBody, 'danger');
    return null;
  }
  const suggestion = commentSuggestion.value.trim();
  return {
    path: currentPath,
    startLine: commentRangeValue.startLine,
    endLine: commentRangeValue.endLine,
    body,
    suggestion: suggestion === '' ? null : suggestion,
  };
}

async function saveComment(): Promise<void> {
  if (authoring?.published === true) return;
  const input = commentInput();
  if (input === null) return;
  commentSave.disabled = true;
  setStatus(commentStatus, copy.commentSaving, 'neutral');
  try {
    if (editingCommentId === null) {
      await window.reviewCode.addComment(input);
    } else {
      await window.reviewCode.editComment(editingCommentId, input);
    }
    clearPendingComment();
    await refreshAuthoring();
    commentForm.hidden = true;
    editingCommentId = null;
    setStatus(commentStatus, copy.commentSaved, 'success');
  } catch (error) {
    setStatus(commentStatus, errorCopy(error), 'danger');
  } finally {
    commentSave.disabled = false;
  }
}

async function deleteComment(comment: ReviewAuthoringComment): Promise<void> {
  if (authoring?.published === true) return;
  if (!window.confirm(copy.commentDeleteConfirm)) return;
  try {
    await window.reviewCode.deleteComment(comment.commentId);
    await refreshAuthoring();
    setStatus(commentStatus, copy.commentDeleted, 'success');
  } catch (error) {
    setStatus(commentStatus, errorCopy(error), 'danger');
  }
}

async function startTests(): Promise<void> {
  testsStart.disabled = true;
  try {
    testsView = await window.reviewCode.startTests();
    renderTests();
  } catch (error) {
    testsSummary.textContent = errorCopy(error);
    testsStart.disabled = false;
  }
}

async function sendReview(): Promise<void> {
  if (authoring === null || authoring.published) return;
  send.disabled = true;
  setStatus(reviewStatus, copy.sending, 'neutral');
  try {
    authoring = await window.reviewCode.saveDraft(
      notes.value.trim() === '' ? null : notes.value.trim(),
    );
    lastSavedSummary = authoring.summary.trim();
    notesDirty = false;
    renderAll();
    setStatus(reviewStatus, copy.sent, 'success');
  } catch {
    setStatus(reviewStatus, copy.publishError, 'danger');
    send.disabled = false;
  }
}

function selectTab(name: keyof typeof panels): void {
  for (const [key, button] of Object.entries(tabButtons)) {
    const selected = key === name;
    button.setAttribute('aria-selected', selected ? 'true' : 'false');
  }
  for (const [key, panel] of Object.entries(panels)) {
    panel.hidden = key !== name;
  }
  if (name === 'notes') notes.focus();
}

commentAdd.addEventListener('click', () => {
  void openCommentForm();
});
templateToggle.addEventListener('click', () => {
  if (authoring === null) return;
  if (templateMode) {
    templateMode = false;
    templateToggle.textContent = copy.templateToggle;
    host.hidden = false;
    diffView.hidden = true;
    if (currentPath !== null) {
      const active = tree.querySelector('button[aria-current="true"]');
      void openFile(currentPath, active instanceof HTMLButtonElement ? active : undefined);
    } else {
      editor.setValue('');
      current.textContent = copy.current;
    }
    commentAdd.disabled = authoring.published;
    return;
  }
  if (authoring.templateDiff === null) return;
  templateMode = true;
  templateToggle.textContent = copy.templateFile;
  commentForm.hidden = true;
  commentAdd.disabled = true;
  current.textContent = copy.templateTitle;
  host.hidden = true;
  diffView.hidden = false;
  renderDiff(authoring.templateDiff);
  templateTruncated.hidden = !authoring.templateDiffTruncated;
  editorSection.classList.toggle('review-code__editor--truncated', authoring.templateDiffTruncated);
});
commentBody.addEventListener('input', writePendingComment);
commentSuggestion.addEventListener('input', writePendingComment);
commentCancel.addEventListener('click', () => {
  clearPendingComment();
  commentForm.hidden = true;
  editingCommentId = null;
  setStatus(commentStatus, '', 'neutral');
});
commentForm.addEventListener('submit', (event) => {
  event.preventDefault();
  void saveComment();
});
testsStart.addEventListener('click', () => {
  void startTests();
});
send.addEventListener('click', () => {
  void sendReview();
});
notes.addEventListener('input', () => {
  notesDirty = true;
  scheduleNotesSave();
  send.disabled =
    authoring === null ||
    authoring.published ||
    (authoring.comments.length === 0 && notes.value.trim() === '');
});
tabButtons.code.addEventListener('click', () => {
  selectTab('code');
});
tabButtons.tests.addEventListener('click', () => {
  selectTab('tests');
});
tabButtons.notes.addEventListener('click', () => {
  selectTab('notes');
});

const requestedTab = new URLSearchParams(window.location.search).get('tab');
if (requestedTab !== null && requestedTab in tabButtons) {
  tabButtons[requestedTab as keyof typeof tabButtons].click();
}
window.reviewCode.onTab((tab) => {
  tabButtons[tab].click();
});

window.reviewCode.onTestsChange((view) => {
  testsView = view;
  renderTests();
});

sessionExtend.addEventListener('click', () => {
  void extendReview();
});
void window.reviewCode
  .session()
  .then(applySession)
  .catch(() => undefined);
window.reviewCode.onSession((next) => {
  applySession(next);
});
setInterval(renderSession, 1_000);
window.reviewCode.onFlush(() => {
  void flushDraft().finally(() => {
    window.reviewCode.flushDone();
  });
});

void window.reviewCode
  .list()
  .then((files) => {
    fileCount = files.length;
    allPaths = files;
    const first = files[0];
    rootFilter = first === undefined ? null : rootOf(first);
    renderHeader();
    renderRoots();
    renderTree();
    if (tree.querySelector('button') === null) current.textContent = copy.select;
    maybeRestorePendingComment();
  })
  .catch(() => {
    summary.textContent = copy.listFailed;
  });

void window.reviewCode
  .tests()
  .then((view) => {
    testsView = view;
    renderTests();
  })
  .catch((error: unknown) => {
    testsSummary.textContent = errorCopy(error);
  });

void refreshAuthoring().catch((error: unknown) => {
  authoring = null;
  renderAll();
  setStatus(reviewStatus, errorCopy(error), 'danger');
  setStatus(commentStatus, errorCopy(error), 'danger');
  testsSummary.textContent = errorCopy(error);
});

// The active tab starts in Code, like the web review page.
selectTab('code');
