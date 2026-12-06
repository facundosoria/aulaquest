// Student-facing copy for the Workbench GUI, in Spanish (voseo, neutral rioplatense).
//
// Follows the glossary in docs/microvm/glosario-ui.md:
// - Verbs: Compilar, Probar, Entregar, Reintentar.
// - Concepts: Desafío, Intento, Plazo, Evidencia, Conexión, Explorador, Problemas, Salida, Pruebas, Tutor.
// - Strictly forbidden jargon (microVM, guest, vsock, host, docker, LSP, etc.) is never used.
// - Second-person singular ('Guardaste', 'Tu entrega', 'Podés compilar').

export const workbenchEs = {
  // Brand & Header
  'workbench.header.challenge': 'Desafío: {name}',
  'workbench.header.challengeDefault': 'Desafío de programación',
  'workbench.header.attempt': 'Intento {number}',
  'workbench.header.attemptDefault': 'Intento actual',
  'workbench.header.session': 'Sesión activa',
  'workbench.header.deadline': 'Plazo: {timeRemaining}',
  'workbench.header.deadlineExpired': 'Plazo finalizado',
  'workbench.header.connection.online': 'Conexión activa',
  'workbench.header.connection.offline': 'Sin conexión',

  // Activity Bar
  'workbench.activity.explorer': 'Explorador',
  'workbench.activity.problems': 'Problemas',
  'workbench.activity.tests': 'Pruebas',
  'workbench.activity.output': 'Salida',
  'workbench.activity.tutor': 'Tutor',
  'workbench.activity.submit': 'Entregar',

  // Activity Bar badges & titles
  'workbench.activity.badgeProblems': '{count} problemas encontrados',
  'workbench.activity.badgeTestsFailed': '{count} pruebas fallidas',

  // Actions
  'workbench.actions.compile': 'Compilar',
  'workbench.actions.compileShortcut': 'Ctrl+Shift+B',
  'workbench.actions.test': 'Probar',
  'workbench.actions.run': 'Ejecutar',
  'workbench.actions.testShortcut': 'Ctrl+Shift+T',
  'workbench.actions.submit': 'Entregar',
  'workbench.actions.save': 'Guardar',
  'workbench.actions.saveShortcut': 'Ctrl+S',
  'workbench.actions.retry': 'Reintentar',
  'workbench.actions.cancel': 'Cancelar',
  'workbench.actions.close': 'Cerrar',
  'workbench.actions.stop': 'Detener',
  'workbench.actions.resume': 'Reanudar',
  'workbench.actions.closeSession': 'Cerrar sesión',
  'workbench.actions.closeConfirm':
    '¿Querés cerrar esta sesión? El disco de tu intento se conserva para continuar más adelante.',
  'workbench.state.stopped.title': 'Entorno detenido',
  'workbench.state.stopped.description': 'Tu trabajo está guardado. Reanudá para seguir editando.',
  'workbench.actions.copyDiagnostics': 'Copiar diagnóstico',
  'workbench.actions.diagnosticsCopied': 'Diagnóstico copiado al portapapeles',
  'workbench.actions.quickOpen': 'Abrir archivo rápido',
  'workbench.actions.commandPalette': 'Paleta de comandos',
  'workbench.actions.commandPaletteShortcut': 'Ctrl+Shift+P',

  // Status Bar
  'workbench.status.branch': 'Rama: {branch}',
  'workbench.status.cursor': 'Ln {line}, Col {column}',
  'workbench.status.language': 'Java',
  'workbench.status.assistant.ready': 'Asistente: listo',
  'workbench.status.assistant.indexing': 'Asistente: analizando código',
  'workbench.status.assistant.error': 'Asistente: con fallas',
  'workbench.status.connection.connected': 'Conectado',
  'workbench.status.connection.reconnecting': 'Reconectando…',
  'workbench.status.connection.disconnected': 'Sin conexión',
  'workbench.status.evidence.synced': 'Evidencia: al día',
  'workbench.status.evidence.queueing': 'Evidencia: guardada localmente',
  'workbench.status.evidence.paused': 'Evidencia: en pausa',
  'workbench.status.submission.open': 'Entrega: abierta',
  'workbench.status.submission.submitted': 'Entrega: enviada',
  'workbench.status.submission.closed': 'Entrega: cerrada',

  // States Matrix (§4.0.3)
  'workbench.state.loading.title': 'Cargando tu espacio de trabajo…',
  'workbench.state.loading.description':
    'Estamos preparando tus archivos y las herramientas del desafío. Esto demora unos instantes.',
  'workbench.state.empty.title': 'Espacio de trabajo sin archivos',
  'workbench.state.empty.description':
    'Todavía no hay archivos en tu proyecto. Podés crear uno nuevo desde el explorador.',
  'workbench.state.ready.title': 'Listo para trabajar',
  'workbench.state.recoverableError.title': 'No pudimos completar la operación',
  'workbench.state.recoverableError.description':
    'Ocurrió un problema temporal, pero tu código está a salvo. Podés volver a intentar ahora mismo.',
  'workbench.state.blockingError.title': 'El entorno de trabajo se detuvo',
  'workbench.state.blockingError.description':
    'Ocurrió un problema imprevisto. Todo tu código y trabajo están a salvo en tu computadora. Copiá el diagnóstico y avisale a la cátedra para que te ayuden.',
  'workbench.state.offline.title': 'Sin conexión con el servidor',
  'workbench.state.offline.warning':
    'Se perdió la conexión. Tu trabajo está guardado; seguí editando y reintentamos solos.',
  'workbench.state.offline.description':
    'Podés seguir editando y compilando tu código con normalidad. La sincronización de evidencia y la entrega formal se reanudarán apenas vuelva la conexión.',
  'workbench.state.readonly.title': 'Modo de solo lectura',
  'workbench.state.readonly.submitted':
    'Ya realizaste tu entrega formal para este desafío. El código permanece accesible en modo de solo lectura.',
  'workbench.state.readonly.deadline':
    'El plazo del desafío finalizó. Podés revisar tu código en modo de solo lectura.',

  // Command Palette
  'workbench.palette.placeholder': 'Escribí un comando o buscá una acción…',
  'workbench.palette.noMatches': 'No encontramos ningún comando que coincida.',
  'workbench.command.save': 'Guardar archivo actual',
  'workbench.command.findInFiles': 'Buscar en los archivos del proyecto',
  'workbench.command.showCommands': 'Mostrar todos los comandos disponibles',
  'workbench.command.formatDocument': 'Dar formato al documento',
  'workbench.command.quickOpen': 'Ir rápidamente a un archivo',
  'workbench.command.build': 'Compilar el proyecto',
  'workbench.command.test': 'Ejecutar las pruebas unitarias',
  'workbench.command.submit': 'Entregar el desafío para evaluación',

  // Dialogs
  'workbench.dialog.submit.title': '¿Confirmás la entrega formal?',
  'workbench.dialog.submit.summary':
    'Se enviará la versión guardada en tu último compromiso de cambios. Una vez confirmada la entrega, no vas a poder realizar más modificaciones.',
  'workbench.dialog.submit.confirm': 'Sí, entregar definitiva',
  'workbench.dialog.submit.cancel': 'Continuar editando',

  // Accessibility labels
  'workbench.a11y.editorRegion': 'Editor de código fuente',
  'workbench.a11y.explorerRegion': 'Explorador de archivos del proyecto',
  'workbench.a11y.panelsRegion': 'Paneles inferiores de información',
  'workbench.a11y.statusBar': 'Barra de estado del entorno',
  'workbench.a11y.activityBar': 'Barra lateral de actividades',
  'workbench.a11y.commandPalette': 'Selector de comandos',
  'workbench.clipboard.externalPasteBlocked': 'Pegar desde fuera del editor no está permitido.',
} as const;

export type WorkbenchMessageKey = keyof typeof workbenchEs;
export type WorkbenchMessageParams = Readonly<Record<string, string | number>>;

/**
 * Resolves a workbench i18n key with `{placeholder}` substitution.
 */
export function translateWorkbench(
  key: WorkbenchMessageKey,
  params?: WorkbenchMessageParams,
): string {
  const template: string = workbenchEs[key];
  if (!template) {
    return key;
  }
  if (params === undefined) {
    return template;
  }
  return template.replace(/\{([a-zA-Z]+)\}/g, (whole, name: string) => {
    const value = params[name];
    return value === undefined ? whole : String(value);
  });
}
