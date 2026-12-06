// Student-facing copy of the guided flow, in Spanish (voseo, the tone of the course web page).
//
// One flat catalog, typed keys, `{name}` placeholders. The finished sentences that `packages/core`
// and the main process build (check remediations, session errors, setup failures, submit messages)
// are written in Spanish at their source; this catalog holds what the renderer words itself.
// Strings for diagnostics and logs stay in English elsewhere: support reads those, not the student.

export const es = {
  // App chrome
  'app.name': 'TPI Assessment',
  'app.progress': 'Progreso',
  'app.stepOf': 'Paso {n} de 5: {name}',
  'step.1': 'Tu equipo',
  'step.2': 'Vincular',
  'step.3': 'Consentimiento',
  'step.4': 'Preparar',
  'step.5': 'Resolver',
  'step.state.done': 'completado',
  'step.state.current': 'paso actual',
  'step.state.todo': 'pendiente',

  // Evidence chip
  'evidence.idle': 'Evidencia sin iniciar',
  'evidence.starting': 'Evidencia iniciando',
  'evidence.online': 'Evidencia activa',
  'evidence.nearFull': 'Evidencia: cola casi llena',
  'evidence.offline': 'Evidencia en cola',
  'evidence.interrupted': 'Evidencia con interrupciones',
  'evidence.blocked': 'Evidencia: requiere atención',
  'evidence.stopped': 'Evidencia detenida',
  'evidence.done': 'Evidencia enviada',
  'evidence.title': 'Estado del registro de evidencia. El detalle está en “Detalles técnicos”.',

  // Shared actions
  'action.copyDiagnostics': 'Copiar diagnóstico',
  'action.openChallengePage': 'Abrir la página del desafío',
  'action.logout': 'Desvincular esta computadora',
  'action.back': 'Volver',
  'action.retry': 'Reintentar',
  'action.copy': 'Copiar',
  'action.copied': 'Copiado',

  // Step 1: Tu equipo
  'checks.running.title': 'Revisando tu equipo',
  'checks.running.lead':
    'Comprobamos que esta computadora puede correr la evaluación. Tarda unos segundos.',
  'checks.running.what':
    'Revisamos Docker, la memoria, el espacio en disco y la conexión con la plataforma.',
  'checks.running.what.vm':
    'Revisamos la virtualización, el motor de máquinas virtuales, la memoria, el espacio en disco y la conexión con la plataforma.',
  'checks.ok.title': 'Tu equipo está listo',
  'checks.ok.lead': 'Todo lo necesario está en orden. Siguiente: vincular la app con tu intento.',
  'checks.ok.banner.one': '1 verificación correcta',
  'checks.ok.banner.many': '{n} verificaciones correctas',
  'checks.ok.bannerText': 'Docker, memoria, espacio en disco y conexión con la plataforma.',
  'checks.ok.bannerText.vm':
    'Virtualización, motor de máquinas virtuales, memoria, espacio en disco y conexión con la plataforma.',
  'checks.ok.all.one': 'Ver la verificación',
  'checks.ok.all.many': 'Ver las {n} verificaciones',
  'checks.ok.notApplicable.one': '1 no aplica en este modo',
  'checks.ok.notApplicable.many': '{n} no aplican en este modo',
  'checks.ok.continue': 'Continuar',
  'checks.ok.recheck': 'Volver a revisar',
  'checks.ok.autoNote': 'Pasamos solos al siguiente paso en un instante.',
  'checks.ok.autoCancel': 'No avanzar solo',
  'checks.ok.autoCancelHint': 'Quedarte en este paso y no avanzar solo',
  'checks.ok.autoAnnounce':
    'Tu equipo está listo. Pasamos al paso 2 en un instante. Podés usar “No avanzar solo” para quedarte acá.',
  'checks.fail.title.one': 'Hay 1 cosa para arreglar',
  'checks.fail.title.many': 'Hay {n} cosas para arreglar',
  'checks.fail.lead': 'Resolvelas y volvé a revisar. Las que están bien las dejamos aparte.',
  'checks.fail.recheck': 'Volver a revisar',
  'checks.fail.rest.one': '1 verificación correcta o que no aplica',
  'checks.fail.rest.many': '{n} verificaciones correctas o que no aplican',
  'checks.fail.restShow': 'Ver',
  'checks.fail.detail': 'Detalle técnico: {text}',
  'checks.starting.title': 'Docker todavía está iniciando',
  'checks.starting.lead':
    'Esperá a que Docker diga que está corriendo. Volvemos a revisar solos cada pocos segundos.',
  'checks.starting.banner': 'Esperando a Docker',
  'checks.starting.bannerText':
    'Revisión {n}. Todavía no es un error: Docker suele tardar un rato en arrancar.',
  'checks.starting.recheck': 'Volver a revisar ahora',
  'checks.starting.gaveUp': 'Docker sigue sin responder',
  'checks.starting.gaveUpText':
    'Revisá que Docker Desktop esté abierto y que diga que está corriendo. Después tocá “Volver a revisar ahora”.',
  'checks.error.title': 'No pudimos revisar tu equipo',
  'checks.error.lead': 'Reiniciá la app y probá de nuevo.',
  'checks.error.banner': 'La revisión no se pudo ejecutar',
  'checks.error.bannerText': 'Si sigue pasando, copiá el diagnóstico y mandáselo a soporte.',
  'checks.status.pass': 'Correcta',
  'checks.status.warn': 'Con aviso',
  'checks.status.fail': 'Con problema',
  'checks.status.skipped': 'Sin revisar',
  'checks.status.not-applicable': 'No aplica',
  'check.app-build': 'Instalación de la app',
  'check.docker-access': 'Acceso a Docker',
  'check.docker-running': 'Docker está corriendo',
  'check.docker-version': 'Versión de Docker',
  'check.engine-os-type': 'Contenedores Linux',
  'check.engine-memory': 'Memoria del motor de contenedores',
  'check.engine-supported': 'Motor de contenedores',
  'check.wsl2': 'WSL 2 (Windows)',
  'check.ram': 'Memoria (RAM)',
  'check.disk': 'Espacio libre en disco',
  'check.connectivity': 'Conexión con la plataforma',
  'check.display': 'Pantalla',
  'check.network-mode': 'Red del contenedor de la app',
  'check.data-volume': 'Volumen de datos de la app',
  'check.vm-accelerator': 'Acelerador de virtualización',
  'check.vm-engine': 'Motor de máquinas virtuales',
  // Title of a FAILED check card: it names the problem, not the check.
  'check.problem.app-build': 'La app no está bien instalada',
  'check.problem.docker-access': 'Tu usuario no puede usar Docker',
  'check.problem.docker-running': 'Docker no está corriendo',
  'check.problem.docker-version': 'Tu versión de Docker es demasiado vieja',
  'check.problem.engine-os-type': 'Docker no está usando contenedores Linux',
  'check.problem.engine-memory': 'Docker tiene poca memoria',
  'check.problem.engine-supported': 'Tu motor de contenedores no es compatible',
  'check.problem.wsl2': 'WSL 2 no está listo',
  'check.problem.ram': 'Poca memoria RAM',
  'check.problem.disk': 'Poco espacio libre en disco',
  'check.problem.connectivity': 'No hay conexión con la plataforma',
  'check.problem.display': 'La app no llega a la pantalla',
  'check.problem.network-mode': 'La red del contenedor de la app no es la correcta',
  'check.problem.data-volume': 'Falta el volumen de datos de la app',
  'check.problem.vm-accelerator': 'El acelerador de virtualización no está disponible',
  'check.problem.vm-engine': 'El motor de máquinas virtuales no está listo',

  // Step 2: Vincular
  'pair.title': 'Vinculá la app con tu intento',
  'pair.lead':
    'En la página del desafío, tocá “Pedir el código” y escribí acá el código que te muestra.',
  'pair.field.label': 'Código de vinculación',
  'pair.field.newLabel': 'Código nuevo',
  'pair.field.hint':
    'Podés pegarlo o escribirlo: 8 letras y números, como 7KQ2-M9XP. Vence a los 5 minutos y sirve una vez.',
  'pair.field.placeholder': 'XXXX-XXXX',
  'pair.submit': 'Vincular con este código',
  'pair.submitting': 'Vinculando…',
  'pair.invalidFormat.title': 'Ese código no tiene el formato correcto',
  'pair.invalidFormat.text':
    'Tiene 8 letras y números, como 7KQ2-M9XP. Copialo de la página del desafío.',
  'pair.codeCheckFailed': 'No pudimos comprobar el código. Probá de nuevo.',
  'pair.fail.code': 'Ese código ya no sirve',
  'pair.fail.attemptClosed': 'Este intento ya no está en curso',
  'pair.fail.sessionActive': 'Ya hay una sesión activa',
  'pair.fail.offline': 'No hay conexión con la plataforma',
  'pair.fail.generic': 'No se pudo vincular',
  'pair.declined.title': 'Rechazaste el consentimiento',
  'pair.declined.text':
    'No se creó ninguna sesión ni se envió nada. Podés cerrar la app, o volver a abrir el enlace o pedir un código nuevo en la página del desafío si cambiás de idea.',
  'pair.notice.title': 'Aviso',
  'pair.openWebFailed': 'No pudimos abrir la página. Abrila desde tu navegador.',
  'pair.logout.title': 'Cerraste la sesión en esta computadora',
  'pair.logout.wipeFailed':
    'Una parte de los datos locales de la sesión no se pudo borrar. Reiniciá la app y volvé a cerrar la sesión.',
  'pair.logout.offline':
    'Se borraron las credenciales de esta computadora. No pudimos avisarle al servidor: la sesión sigue abierta allá hasta que venza o vuelvas a vincular el intento.',
  'pair.blocked.title': 'Hay que actualizar la app',
  'pair.blocked.lead':
    'Esta versión ({version}) ya no es compatible. Instalá la última versión para continuar.',
  'pair.blocked.banner': 'Esta versión de la app ya no se puede usar',
  'pair.blocked.text': 'Descargá la última versión desde la página del desafío y abrila de nuevo.',

  // Step 3: Consentimiento
  'consent.title': 'Antes de empezar, tu consentimiento',
  'consent.lead': 'No se envía nada hasta que aceptes.',
  'consent.codeHint': 'Código {code}.',
  'consent.summary.note': 'Resumen. Lo que aceptás es el texto completo (versión {version}).',
  'consent.point.recorded.title': 'Qué se registra',
  'consent.point.notRecorded.title': 'Qué no se registra',
  'consent.point.who.title': 'Quién lo ve y por cuánto tiempo',
  // Summary of the text the backend serves (version 2).
  'consent.v2.recorded.text':
    'Los archivos de tu proyecto, los comandos de la terminal y su resultado, tu actividad de Git, tus mensajes con el tutor de IA, el estado de conexión de la app, cuando copiás y pegás en el IDE y cada vez que la app pierde y recupera el foco.',
  'consent.v2.notRecorded.text':
    'El resto de tu computadora, la cámara, el micrófono, la pantalla, lo que tecleás fuera del IDE y tu portapapeles fuera de lo que pegás en el IDE.',
  'consent.v2.who.text':
    'Los profesores del curso y el personal autorizado de la cátedra, nadie más. Se guarda cinco años.',
  // Summary of the text the backend serves (version 3): version 2 plus the preview window.
  'consent.v3.recorded.text':
    'Los archivos de tu proyecto, los comandos de la terminal y su resultado, tu actividad de Git, tus mensajes con el tutor de IA, el estado de conexión de la app, cuando copiás y pegás en el IDE, cada vez que la app pierde y recupera el foco y, en los desafíos con una página web, la ventana de vista previa: su apertura y su cierre, el uso de las herramientas para desarrolladores, un resumen de los errores de la consola y los intentos de acceder a otra dirección.',
  'consent.v3.notRecorded.text':
    'El resto de tu computadora, la cámara, el micrófono, la pantalla, lo que tecleás fuera del IDE, tu portapapeles fuera de lo que pegás en el IDE, el contenido de la vista previa y lo que hacés dentro de las herramientas para desarrolladores.',
  'consent.v3.who.text':
    'Los profesores del curso y el personal autorizado de la cátedra, nadie más. Se guarda cinco años.',
  // Summary of the text the backend serves (version 4): version 3 plus insertions, device and comparison.
  'consent.v4.recorded.text':
    'Los archivos de tu proyecto, los comandos de la terminal y su resultado, tu actividad de Git, tus mensajes con el tutor de IA, el estado de conexión de la app, cuando copiás y pegás en el IDE, cada vez que la app pierde y recupera el foco, los bloques grandes de texto que entran sin el atajo de pegar (solo su tamaño y una huella), una huella de tu equipo y, en los desafíos con una página web, la ventana de vista previa: su apertura y su cierre, el uso de las herramientas para desarrolladores, un resumen de los errores de la consola y los intentos de acceder a otra dirección.',
  'consent.v4.notRecorded.text':
    'El resto de tu computadora, la cámara, el micrófono, la pantalla, lo que tecleás fuera del IDE, tu portapapeles fuera de lo que pegás en el IDE, el contenido de la vista previa, lo que hacés dentro de las herramientas para desarrolladores y el texto de los bloques que entran sin el atajo de pegar.',
  'consent.v4.who.text':
    'Los profesores del curso y el personal autorizado de la cátedra, nadie más. Se guarda cinco años. Tu entrega se compara con las de los otros alumnos del mismo desafío y curso para detectar copias: son coincidencias a revisar, no una acusación.',
  'consent.full': 'Leer el texto completo',
  'consent.fullVersion': 'Versión {version}',
  'consent.loading': 'Cargando el texto del consentimiento…',
  'consent.loadFailed':
    'No pudimos cargar el texto del consentimiento. Reiniciá la app y probá de nuevo.',
  'consent.noSummary': 'Leé el texto completo de abajo (versión {version}) antes de aceptar.',
  'consent.accept': 'Aceptar y conectar',
  'consent.decline': 'Rechazar',
  'consent.exchanging.title': 'Conectando tu intento',
  'consent.exchanging.lead': 'Validamos el código con el servidor. Tarda unos segundos.',
  'consent.retry.title': 'No pudimos conectar',
  'consent.retry.lead': 'Todavía no se creó ninguna sesión. Probá de nuevo.',
  'consent.retry.cancel': 'Cancelar',

  // Step 4: Preparar
  'prepare.title': 'Preparando tu entorno',
  'prepare.lead':
    'Solo la primera vez tarda varios minutos: después se reutiliza lo descargado. Podés dejar esta ventana abierta.',
  'prepare.download': 'La primera vez descarga varios GB: podés cancelar.',
  'prepare.progress': 'Progreso de la preparación',
  'prepare.cancel': 'Cancelar la preparación',
  'prepare.idle.title': 'Preparar tu entorno',
  'prepare.idle.lead':
    'Armamos el entorno para que puedas resolver el desafío. Tus archivos se conservan entre sesiones.',
  'prepare.idle.action': 'Preparar el entorno',
  'prepare.cancelling.title': 'Deteniendo la preparación…',
  'prepare.cancelling.lead':
    'Esperamos que termine el paso actual y quitamos los contenedores de la sesión. Tus archivos se conservan.',
  'prepare.cancelled.title': 'La preparación se detuvo',
  'prepare.cancelled.user': 'Cancelaste la preparación. Tus archivos se conservan.',
  'prepare.cancelled.sessionEnded': 'Tu sesión terminó, así que la preparación se detuvo.',
  'prepare.cancelled.appQuit':
    'La preparación se detuvo al cerrar la app. Tus archivos se conservan.',
  'prepare.failed.title': 'No pudimos preparar el entorno',
  'prepare.failed.lead': 'Probá de nuevo; si sigue, copiá el diagnóstico y mandáselo a soporte.',
  'prepare.failed.code': 'Código: {code}',
  'prepare.failed.generic': 'Algo salió mal. Probá de nuevo.',
  'prepare.aborted.title': 'La preparación se detuvo por un problema técnico',
  'prepare.aborted.text': 'El intento no llegó a comenzar. No se inició el reloj académico.',
  'prepare.aborted.compensation':
    'La confirmación de la restauración de recursos se consulta en la web; esta app no puede confirmarla.',
  'prepare.failed.retry': 'Reintentar',
  'prepare.step.validate': 'Revisamos el desafío',
  'prepare.step.images': 'Descargamos el entorno',
  'prepare.step.workspace': 'Preparamos tu espacio de trabajo',
  'prepare.step.repository': 'Preparamos el repositorio',
  'prepare.step.editor': 'Iniciamos el editor',
  'prepare.step.report': 'Registramos el entorno',
  'prepare.now.validate': 'Revisando el desafío',
  'prepare.now.images': 'Descargando las herramientas del entorno',
  'prepare.now.workspace': 'Preparando tu espacio de trabajo',
  'prepare.now.repository': 'Preparando el repositorio',
  'prepare.now.editor': 'Iniciando el editor',
  'prepare.now.report': 'Registrando el entorno',
  'prepare.status.pending': 'pendiente',
  'prepare.status.active': 'en curso',
  'prepare.status.done': 'listo',
  'prepare.status.failed': 'falló',
  'prepare.status.skipped': 'omitido',
  'prepare.detail.imagesResolving':
    'Buscando las imágenes de la plataforma. En desarrollo se construyen la primera vez y puede tardar varios minutos.',
  'prepare.detail.imageCount': 'imagen {done} de {total}',
  'prepare.detail.image':
    'Descargando la imagen {n} de {total}: {purpose}. Pasa solo la primera vez; las próximas sesiones la reutilizan.',
  'prepare.detail.repoTransfer': 'Transfiriendo el repositorio ({percent}%)',
  'prepare.detail.repoWorking': 'Trabajando en el repositorio',
  'prepare.clockStarted': 'El reloj académico ya comenzó. Plazo: {deadline}.',
  'prepare.detail.waitingDesktop':
    'El repositorio está listo. Estamos confirmando el inicio del intento…',
  'prepare.detail.activating': 'Activando el intento…',
  'prepare.detail.editorImage':
    'Revisando la imagen del editor. La primera vez se construye y puede tardar varios minutos.',
  'prepare.detail.editorWorkspace': 'Preparando tu espacio de trabajo.',
  'prepare.detail.editorContainer': 'Iniciando el contenedor del editor.',
  'prepare.detail.editorWaiting': 'Esperando que el editor responda.',
  'prepare.detail.working': 'Trabajando…',
  'prepare.detail.retrying': 'Algo salió mal, reintentando ({attempt} de {of})…',
  'prepare.detail.workspacePreparing':
    'Preparando tu repositorio... (intento {attempt}, {elapsed} s de {budget} s como máximo)',
  'prepare.announce.waitingDesktop':
    'El repositorio está listo. Confirmando el inicio del intento.',
  'prepare.announce.activating': 'Activando el intento.',
  'prepare.announce.preparing':
    'Preparando tu repositorio. Puede tardar unos segundos, no cierres la app.',
  'prepare.purpose.ide': 'el editor donde escribís tu código',
  'prepare.purpose.editor-gateway': 'la puerta que deja abrir tu editor solo desde esta app',
  'prepare.purpose.egress-proxy': 'el filtro de red que limita a qué puede conectarse tu código',
  'prepare.purpose.toolchain': 'las herramientas que compilan y prueban tu código',
  'prepare.purpose.service': 'un servicio que usa tu desafío (por ejemplo, una base de datos)',
  'prepare.purpose.sql-runner': 'el motor donde probás tus consultas SQL',
  'prepare.purpose.repository-provisioner': 'el ayudante que copia tu repositorio',
  'prepare.class.CHECK_CONNECTION': 'Se cortó la conexión',
  'prepare.class.RETRY_LATER': 'La plataforma no respondió a tiempo',
  'prepare.class.SESSION_ENDED': 'Tu sesión terminó',
  'prepare.class.ATTEMPT_CLOSED': 'Este intento ya no está en curso',
  'prepare.class.ENVIRONMENT_BROKEN': 'El entorno no se pudo armar en esta computadora',
  'prepare.class.WORKSPACE_CONFLICT': 'Tu espacio de trabajo tiene archivos que la app no creó',
  'prepare.class.FREE_DISK': 'Falta espacio en disco',
  'prepare.class.START_DOCKER': 'Docker dejó de responder',
  'prepare.class.DOCKER_PERMISSION': 'Tu usuario no puede usar Docker',
  'prepare.class.CHALLENGE_CONFIG': 'El desafío no está bien configurado',
  'prepare.vmUnsupported.title': 'Este desafío no está disponible en Mac',
  'prepare.vmUnsupported.sql':
    'Los desafíos SQL no están disponibles en Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.vmUnsupported.dotnet':
    'C# y .NET no están disponibles en Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.vmUnsupported.toolchain':
    'Las herramientas de este desafío no están disponibles en Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.vmUnsupported.preview':
    'La vista previa y los servidores web de este desafío no están disponibles en Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.vmUnsupported.service':
    'Los servicios que requiere este desafío no están disponibles en Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.vmUnsupported.empty':
    'Este desafío no indica herramientas compatibles con Mac. Consultá a tu docente o usá la app de Windows o Linux.',
  'prepare.class.WORKSPACE_PROVISIONING': 'Tu repositorio todavía no está listo',
  'prepare.class.WORKSPACE_FAILED': 'No pudimos preparar tu repositorio',

  // Session ended (steps 2, 4 and 5)
  'ended.title': 'Tu sesión terminó',
  'ended.replaced': 'Esta sesión fue reemplazada',
  'ended.lead': 'Tus archivos locales están a salvo.',
  'ended.lead.setup': 'La preparación se detuvo, pero tus archivos locales están a salvo.',

  // Step 5: Resolver
  'resolve.title': 'Tu entorno está listo',
  'resolve.lead': 'Resolvé el desafío en el editor y entregá cuando termines.',
  'resolve.tile.session': 'Sesión',
  'resolve.tile.editor': 'Editor',
  'resolve.tile.deadline': 'Plazo',
  'resolve.session.active': 'Activa',
  'resolve.session.retrying': 'Activa, reconectando',
  'resolve.openEditor': 'Abrir el editor',
  'resolve.stop': 'Detener',
  'resolve.resume': 'Reanudar',
  'resolve.restart': 'Reiniciar el entorno',
  'resolve.closeSession': 'Cerrar sesión',
  'resolve.closeSessionHint': 'Quita el entorno de esta sesión. Tus archivos se conservan.',
  'resolve.done.title': 'Intento entregado',
  'resolve.done.lead': 'Tu entrega quedó congelada: nada de lo que hagas ahora la cambia.',

  // Editor states
  'ide.tile.idle': 'Sin iniciar',
  'ide.tile.starting': 'Iniciando',
  'ide.tile.running': 'En ejecución',
  'ide.tile.unhealthy': 'No responde',
  'ide.tile.stopped': 'Detenido',
  'ide.tile.closing': 'Cerrando',
  'ide.tile.error': 'Con error',
  'ide.tile.degraded': 'Con problemas',
  'ide.tile.recovering': 'Recuperándose',
  'ide.environment.stopped.title': 'El entorno se detuvo',
  'ide.environment.stopped.detail':
    'Tus archivos están a salvo en el espacio de trabajo. Lo estamos reiniciando.',
  'ide.environment.unresponsive.title': 'El entorno no responde',
  'ide.environment.unresponsive.detail':
    'Tus archivos están a salvo en el espacio de trabajo. Usá "Reiniciar el entorno" para probar de nuevo.',
  'ide.idle.title': 'El editor todavía no arrancó',
  'ide.idle.detail':
    'Arranca solo cuando el entorno está preparado. Tus archivos se conservan entre sesiones.',
  'ide.starting.title': 'Iniciando el editor…',
  'ide.step.image':
    'Revisando la imagen del editor. La primera vez se construye y puede tardar varios minutos.',
  'ide.step.workspace': 'Preparando tu espacio de trabajo.',
  'ide.step.container': 'Iniciando el contenedor del editor.',
  'ide.step.waiting': 'Esperando que el editor responda.',
  'ide.step.resuming': 'Volviendo a iniciar el editor sobre tu espacio de trabajo.',
  'ide.running.title': 'El editor está en ejecución',
  'ide.running.native':
    'El editor está abierto en su propia ventana. ¿La cerraste sin querer? Tocá “Abrir el editor”.',
  'ide.running.web':
    'El editor está listo. Tocá “Abrir el editor” para abrirlo en una pestaña nueva.',
  'ide.gateway.title': 'Se detuvo la puerta del editor',
  'ide.gateway.detail':
    'La parte que conecta la ventana del editor con el entorno se detuvo y no pudo reiniciarse sola. Tus archivos están a salvo. Tocá “Detener” y después “Reanudar” para recuperarla; si vuelve a pasar, cerrá la sesión y empezá de nuevo.',
  'ide.proxy.title': 'Se detuvo el proxy de red del editor',
  'ide.proxy.detail':
    'El editor no puede conectarse con la plataforma por ahora, así que Git y los servicios de la evaluación no van a funcionar. Tus archivos están a salvo y el editor puede seguir abriéndose. Tocá “Detener” y después “Reanudar” para reiniciar el proxy.',
  'ide.relay.title': 'Se detuvo el relé de Git',
  'ide.relay.detail':
    'Git no puede conectarse con el servicio de la evaluación por ahora. Tus archivos están a salvo. Tocá “Detener” y después “Reanudar” para reconectar el canal de Git de la sesión.',
  'ide.unhealthy.title': 'El editor no responde',
  'ide.unhealthy.detail':
    'El contenedor del editor está corriendo pero dejó de responder. Probá “Abrir el editor”; si no vuelve, tocá “Detener” y después “Reanudar”.',
  'ide.stopped.title': 'El editor está detenido',
  'ide.stopped.detail':
    'Tus archivos se conservan. Tocá “Iniciar los servidores” para seguir donde dejaste.',
  'ide.closing.title': 'Cerrando la sesión…',
  'ide.closing.detail': 'Quitamos los contenedores de la sesión. Tus archivos se conservan.',
  'ide.error.title': 'Algo salió mal con el editor',
  'ide.requestFailed': 'No se pudo completar el pedido. Reiniciá la app y probá de nuevo.',

  // Preview window (HU24-D-T01)
  'preview.tile': 'Vista previa',
  'preview.tile.unavailable': 'No disponible',
  'preview.tile.starting': 'Iniciando…',
  'preview.tile.ready': 'Lista',
  'preview.tile.error': 'Con error',
  'preview.tile.closed': 'Cerrada',
  'preview.action.open': 'Abrir',
  'preview.action.open.hint': 'Abrir de nuevo la vista previa de {component}',
  'preview.tile.readyCount': '{ready}/{total} listas',
  'preview.unavailable.title': 'Vista previa no disponible',
  'preview.unavailable.detail':
    'Inicia el frontend desde la terminal del editor para ver la vista previa.',
  'preview.starting.title': 'Iniciando la vista previa…',
  'preview.starting.detail':
    'Se está iniciando el servidor de vista previa. Esto tarda unos segundos.',
  'preview.ready.title': 'Vista previa lista',
  'preview.ready.detail.one':
    'La aplicación está en ejecución. La pestaña Vista previa está disponible en el editor.',
  'preview.ready.detail.many':
    '{ready} de {n} vistas previas están listas. Cada una tiene su pestaña en el editor.',
  'preview.error.title': 'Error en la vista previa',
  'preview.error.detail': '{message}',
  'preview.error.detail.component': '{component}: {message}',

  // Starting the servers of the challenge (runner:start-composition)
  'composition.none':
    'Este desafío no tiene servidores para iniciar: trabajá directamente desde el editor.',
  'composition.start': 'Iniciar los servidores',
  'composition.starting.label': 'Iniciando los servidores…',
  'composition.starting.title': 'Iniciando los servidores…',
  'composition.starting.detail':
    'Se están iniciando los servicios del desafío. Esto tarda unos segundos.',
  'composition.failed.title': 'No se pudieron iniciar los servidores',
  'composition.failed.noSession':
    'El editor todavía no está listo. Esperá a que termine de arrancar y volvé a intentarlo.',
  'composition.failed.inProgress': 'Ya hay un inicio de servidores en curso.',
  'composition.failed.config':
    'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
  'composition.failed.notReady':
    'Alguno de los servidores no llegó a estar listo. Mirá “Detalles técnicos” para ver su salida.',
  'composition.failed.unreachable':
    'No se pudo pedir el inicio de los servidores. Probá de nuevo en unos segundos.',

  // Submit
  'submit.idle.title': 'Entregar tu trabajo',
  'submit.idle.text':
    'Al entregar, guardamos automáticamente todos tus cambios en un commit y los subimos. Se entrega lo que hay ahora en tu carpeta de trabajo.',
  'submit.start': 'Entregar mi trabajo',
  'submit.confirm.title': 'Vas a entregar tu trabajo actual',
  'submit.confirm.lead':
    'Antes de confirmar, conviene revisar qué se entrega. Esta acción no se puede deshacer.',
  'submit.confirm.text':
    'Al entregar, guardamos automáticamente todos tus cambios en un commit y los subimos a GitHub (rama main). Se entrega lo que hay ahora en tu carpeta de trabajo. Después ya no se podrá cambiar tu trabajo.',
  'submit.confirm.yes': 'Sí, entregar mi trabajo',
  'submit.confirm.no': 'Cancelar y revisar',
  'submit.submitting.title': 'Entregando tu trabajo…',
  'submit.submitting.text':
    'Guardamos tus cambios, los subimos y congelamos tu entrega en el servidor. Puede tardar unos segundos.',
  'submit.done.banner': 'Entregamos tu trabajo (commit {sha})',
  'submit.done.bannerNoSha': 'Entregamos tu trabajo',
  'submit.done.already': 'Tu intento ya estaba entregado',
  'submit.done.late': 'Esta entrega se registra como tardía.',
  'submit.done.text':
    'Lo que hagas desde ahora no lo cambia. Se puede desvincular esta computadora.',
  'submit.done.dispatchFailed':
    'Tu trabajo quedó entregado, pero el envío a la corrección no se completó. No hace falta que entregues de nuevo.',
  'submit.failed.title': 'No se entregó el intento',
  'submit.uncertain.title': 'Conviene revisar tu entrega',
  'submit.retry': 'Probar de nuevo',

  // Automatic submission at the academic deadline
  'submit.auto.notice': 'Se acabó el tiempo. Estamos guardando y enviando tus cambios.',
  'submit.auto.sealing.text':
    'Estamos guardando lo que había en tu carpeta de trabajo al terminar el tiempo.',
  'submit.auto.uploading.text': 'Estamos subiendo el último estado guardado al terminar el tiempo.',
  'submit.auto.waiting.text':
    'Estamos esperando que el servidor informe cómo quedó cerrado tu intento.',
  'submit.auto.verified.title': 'Entrega confirmada por el servidor',
  'submit.auto.verified.noCommitTitle': 'Intento cerrado por el servidor',
  'submit.auto.verified.snapshot': 'Recibimos tu entrega (commit {sha}).',
  'submit.auto.verified.snapshotNoSha': 'Recibimos tu entrega.',
  'submit.auto.verified.fallback':
    'Recibimos tu entrega con el último avance que había llegado al servidor. El último guardado no llegó.',
  'submit.auto.verified.noCommit':
    'El servidor cerró tu intento sin registrar un commit. Esto no indica si hay archivos guardados en tu equipo.',
  'submit.auto.verified.unknown': 'El servidor confirmó la entrega, pero no informó qué se guardó.',
  'submit.auto.failed.title': 'No pudimos confirmar el envío automático',
  'submit.auto.failed.text':
    'El servidor no confirmó el envío. Los archivos de tu carpeta de trabajo no se eliminaron.',

  // Technical details drawer
  'drawer.title': 'Detalles técnicos',
  'drawer.aside': 'Runner · conexiones bloqueadas · evidencia · diagnóstico',
  'drawer.runner.title': 'Runner',
  'drawer.runner.lead':
    'Compilaciones y tests que lanzás desde la terminal del editor (tpi-run), en contenedores aislados.',
  'drawer.runner.empty': 'Todavía no hay corridas.',
  'drawer.blocked.title': 'Conexiones bloqueadas',
  'drawer.blocked.lead':
    'Solo se permite lo que declara el desafío (Maven Central, npm y el backend). El resto se bloquea y aparece acá.',
  'drawer.blocked.empty': 'No se bloqueó nada.',
  'drawer.evidence.title': 'Evidencia',
  'drawer.diagnostics.title': 'Diagnóstico',
  'drawer.diagnostics.lead':
    'Versiones, estados y últimas líneas del registro, sin contraseñas, tokens ni códigos.',
  'drawer.diagnostics.copy': 'Copiar diagnóstico',
  'drawer.diagnostics.save': 'Guardar diagnóstico (zip)',
  'drawer.session.title': 'Sesión',
  'drawer.session.lead':
    'Desvincular borra las credenciales de esta computadora. Para volver a empezar, abrí de nuevo el enlace desde la página del desafío.',
  'drawer.risk.title': 'Zona de riesgo',
  'drawer.risk.lead':
    'Borra lo que la app guarda en esta computadora. Te pide confirmación antes de borrar nada.',
  'drawer.risk.action': 'Borrar los datos de la app…',
  'drawer.review.action': 'Revisar una entrega…',
  'drawer.col.run': 'Corrida',
  'drawer.col.toolchain': 'Toolchain',
  'drawer.col.kind': 'Tipo',
  'drawer.col.command': 'Comando',
  'drawer.col.status': 'Estado',
  'drawer.col.exit': 'Salida',
  'drawer.col.duration': 'Duración',
  'drawer.col.endedBy': 'Terminó por',
  'drawer.col.destination': 'Destino',
  'drawer.col.protocol': 'Protocolo',
  'drawer.col.source': 'Origen',
  'drawer.col.attempts': 'Intentos',
  'runner.status.starting': 'Iniciando',
  'runner.status.running': 'En curso',
  'runner.status.finished': 'Terminó',
  'runner.ended.EXIT': 'Terminó solo',
  'runner.ended.TIMEOUT': 'Se agotó el tiempo',
  'runner.ended.OOM': 'Sin memoria',
  'runner.ended.CANCELLED': 'Cancelada',
  'runner.ended.DAEMON_ERROR': 'Error del motor',

  // Telemetry (drawer)
  'telemetry.starting': 'El agente de evidencia está iniciando',
  'telemetry.online': 'Se está registrando la evidencia',
  'telemetry.nearFull': 'La cola de evidencia está casi llena',
  'telemetry.nearFullDetail':
    '{queue}. Reconectá para que el agente suba la evidencia antes de que se registren más cambios.',
  'telemetry.offline': 'Sin conexión con el backend: la evidencia queda en cola',
  'telemetry.offlineNearFull':
    'La cola está casi llena. Reconectá pronto para no perder evidencia nueva.',
  'telemetry.offlineRetry': 'El agente reintenta solo.',
  'telemetry.blocked': 'El registro de evidencia necesita atención',
  'telemetry.blockedDetail': '{queue}. Consultá con tu docente antes de seguir.',
  'telemetry.bannerText':
    'Consultá con tu docente antes de seguir. El detalle está en “Detalles técnicos”.',
  'evidence.alert.attention':
    'La evidencia requiere atención. Consultá con tu docente; el detalle está en “Detalles técnicos”.',
  'evidence.alert.stopped':
    'El registro de evidencia se detuvo. El detalle está en “Detalles técnicos”.',
  'evidence.alert.recovered': 'La evidencia volvió a registrarse.',
  'telemetry.stopped': 'El registro de evidencia está detenido',
  'telemetry.queue.one': '1 evento en cola ({bytes})',
  'telemetry.queue.many': '{n} eventos en cola ({bytes})',
  'telemetry.capturer': 'se interrumpió la captura de {component}',
  'telemetry.capturerReason': 'se interrumpió la captura de {component} ({reason})',

  // Frame notices
  'web.sessionExpired':
    'Terminó la sesión de tu navegador. Abrí de nuevo el enlace que imprimió el contenedor para continuar.',
  'notice.storage':
    'Tu sesión se guarda en esta computadora, en el volumen de datos Docker de esta app, sin cifrar: no compartas ese volumen ni copias de él.',
  'notice.openAddress': 'Abrí esta dirección en tu navegador:',
  'notice.openAddressWindows': 'Abrí esta dirección en tu navegador de Windows:',
  'notice.selectAddress': 'Seleccioná la dirección y copiala',
  'notice.pairingStartFailed':
    'No pudimos iniciar la vinculación. Revisá que las verificaciones hayan pasado y probá de nuevo.',
  'notice.declineFailed': 'No pudimos cancelar la vinculación. Probá de nuevo.',

  // Diagnostics
  'diag.crashNote':
    'Los informes de fallos nunca se incluyen en este archivo porque pueden contener partes de la memoria de la app. Quedan en esta computadora, en la carpeta de datos de la app.',
  'diag.copied': 'Copiamos el resumen del diagnóstico. Pegalo en tu consulta a soporte.',
  'diag.copyFailed': 'No pudimos copiar el diagnóstico. Probá guardando el zip.',
  'diag.saved': 'Guardamos {file} ({kb} KB). Adjuntalo a tu consulta a soporte.',
  'diag.saveFailed':
    'No pudimos guardar el archivo de diagnóstico. Elegí otra carpeta y probá de nuevo.',

  // Remove app data screen
  'removal.sessionActive':
    'Hay una sesión de evaluación activa. Primero desvinculá esta computadora y después borrá los datos de la app.',
  'removal.confirm.placeholder': 'Últimos 4 caracteres de la clave',
  'removal.confirm.label': 'Confirmación para {name}',
  'removal.failed': 'No se pudo completar el borrado. Cerrá la app y probá de nuevo.',
  'removal.summary.noFiles': 'No se encontraron archivos de la app en esta computadora.',
  'removal.summary.files': 'Archivos de la app que se van a borrar: {list}.',
  'removal.summary.evidence.one':
    'Atención: hay 1 archivo de evidencia de la evaluación que todavía no se envió a la plataforma. Si borrás los datos de la app ahora, tu docente nunca lo va a recibir. Esperá a que la app lo envíe, salvo que estés seguro de que no lo necesitás.',
  'removal.summary.evidence.many':
    'Atención: hay {n} archivos de evidencia de la evaluación que todavía no se enviaron a la plataforma. Si borrás los datos de la app ahora, tu docente nunca los va a recibir. Esperá a que la app los envíe, salvo que estés seguro de que no los necesitás.',
  'removal.summary.docker':
    'Recursos de Docker creados por esta app que se van a borrar: {containers}, {networks} y {volumes}.',
  'removal.summary.dockerDown':
    'Docker no está disponible, así que no se pudieron revisar los recursos de la sesión.',
  'removal.unit.container.one': '1 contenedor de sesión',
  'removal.unit.container.many': '{n} contenedores de sesión',
  'removal.unit.network.one': '1 red',
  'removal.unit.network.many': '{n} redes',
  'removal.unit.volume.one': '1 volumen temporal',
  'removal.unit.volume.many': '{n} volúmenes temporales',
  'removal.summary.images.one':
    'Las imágenes de la plataforma (1 imagen en esta computadora) nunca se borran desde acá; si querés recuperar el espacio, quitalas con Docker.',
  'removal.summary.images.many':
    'Las imágenes de la plataforma ({n} imágenes en esta computadora) nunca se borran desde acá; si querés recuperar el espacio, quitalas con Docker.',
  'removal.reason.mismatch':
    'El texto que escribiste no coincide, así que ese espacio de trabajo se conservó.',
  'removal.reason.notFound': 'No encontramos ese espacio de trabajo, así que no se borró nada.',
  'removal.reason.kept': 'Se conservó.',
  'removal.result.removed.one': 'Se borró 1 elemento.',
  'removal.result.removed.many': 'Se borraron {n} elementos.',
  'removal.result.failure': 'No se pudo borrar {name}: {message}',
  'removal.result.kept.one':
    '1 espacio de trabajo quedó en esta computadora. Podés borrarlo después con Docker (docker volume rm <nombre>).',
  'removal.result.kept.many':
    '{n} espacios de trabajo quedaron en esta computadora. Podés borrarlos después con Docker (docker volume rm <nombre>).',

  // Demo build
  'demo.banner':
    'DEMO: versión de prueba local, no sirve para evaluaciones reales. El repositorio es de prueba y está en esta computadora.',

  // Generic
  'generic.loading': 'Cargando…',
  'generic.working': 'Trabajando',
  'storage.closeLink': 'Cerrar',

  // Header controls
  'lang.group': 'Idioma',
  'lang.switch': 'Cambiar el idioma a {language}',
  'appearance.group': 'Apariencia',
  'appearance.experience': 'Experiencia',
  'appearance.toLight': 'Cambiar a tema claro',
  'appearance.toDark': 'Cambiar a tema oscuro',

  // Remove app data screen (the fixed text of the page)
  'removal.title': 'Borrar los datos de la app',
  'removal.lead':
    'Esto borra lo que la app guarda en esta computadora. Tu trabajo de la evaluación, que está en los espacios de trabajo, no se borra a menos que lo elijas más abajo.',
  'removal.workspaces.title': 'Espacios de trabajo',
  'removal.workspaces.hint':
    'No hay nada seleccionado de antemano. Para borrar un espacio de trabajo, tildalo y escribí los últimos 4 caracteres de su clave.',
  'removal.run': 'Borrar los datos de la app',
  'removal.finish': 'Cerrar la app',

  // Bytes of a download: `640 MB de 1,1 GB`
  'prepare.detail.bytes': '{done} de {total}',

  // SQL exercise screen
  'sql.loading': 'Cargando ejercicio SQL…',
  'sql.openFailed.title': 'No se pudo abrir el ejercicio SQL',
  'sql.openFailed.hint': 'Reintentá cuando Practical esté disponible.',
  'sql.kind': 'Ejercicio {kind}',
  'sql.material.label': 'Material del ejercicio',
  'sql.editor.label': 'Respuesta SQL ({path})',
  'sql.editor.errorTitle': 'Error de la prueba',
  'sql.actions.label': 'Acciones de la respuesta',
  'sql.work.label': 'Tu respuesta',
  'sql.save': 'Guardar',
  'sql.save.hint': 'Guardar en tu repositorio (Ctrl/Cmd+S)',
  'sql.run': 'Probar (local)',
  'sql.run.hint': 'Probar en esta máquina (Ctrl/Cmd+Enter)',
  'sql.verify': 'Verificar en el servidor',
  'sql.verify.hint': 'La misma prueba en el servidor',
  'sql.stop': 'Detener prueba',
  'sql.reset': 'Restaurar starter',
  'sql.reset.confirm': 'Confirmar: reemplazar mi texto por el starter',
  'sql.submit': 'Entregar',
  'sql.submit.hint': 'Entregar la respuesta guardada',
  'sql.keepMine': 'Mantener la mía',
  'sql.takeRemote': 'Usar la del servidor',
  'sql.noLocalTrial':
    'La prueba local solo existe para consultas (QUERY). Para este ejercicio usá «Verificar en el servidor».',
  'sql.notice.grade':
    'La corrección oficial se ve en la web, en tu intento, cuando termine de calcularse. Esta sesión ya no acepta cambios.',
  'sql.notice.deadline':
    'Se corrige el último commit guardado. Lo que no guardes antes del cierre queda afuera.',
  'sql.notice.localFailedTitle': 'No se pudo probar en esta máquina',
  'sql.notice.trialFailedTitle': 'La prueba no se pudo hacer',
  'sql.unavailable.docker':
    'Docker no está disponible en esta máquina, así que no se puede probar localmente.',
  'sql.unavailable.image': 'Falta la imagen SQL local.',
  'sql.unavailable.docker-error': 'No se pudo revisar la imagen SQL local: {detail}',
  'sql.unavailable.engine':
    'La imagen SQL local no es la versión del motor que corrige el servidor, así que se bloqueó la prueba local.',
  'sql.unavailable.cancelled': 'Prueba detenida.',
  'sql.unavailable.other': 'La prueba local no pudo completarse.',
  'sql.deadline.none': 'Sin plazo de cierre',
  'sql.deadline.closed': 'Cerrado',
  'sql.deadline.left.hours': 'Quedan {h} h {m} min',
  'sql.deadline.left.minutes': 'Quedan {m} min',
  'sql.state.closed': 'Intento cerrado',
  'sql.state.saving': 'Guardando…',
  'sql.state.conflict': 'Conflicto',
  'sql.state.dirty': 'Cambios sin guardar',
  'sql.state.saved': 'Guardado',
  'sql.state.savedCommit': 'Guardado · commit {sha}',
  'sql.closed.title': 'Intento cerrado: solo lectura',
  'sql.closed.pinned': 'Commit fijado para la corrección: {sha}.',
  'sql.say.draftFailed': 'No se pudo guardar el borrador local. El texto sigue en el editor.',
  'sql.say.conflict': 'Conflicto al guardar.',
  'sql.say.saved': 'Respuesta guardada.',
  'sql.say.saveUnconfirmed':
    'No se pudo confirmar el guardado. Tu texto sigue en el editor; reintentá.',
  'sql.say.attemptClosed': 'El intento ya no acepta cambios.',
  'sql.say.saveFailed': 'No se pudo guardar. Tu texto sigue en el editor; reintentá.',
  'sql.say.cancelled': 'Prueba detenida. Podés iniciar otra.',
  'sql.say.cancelUnconfirmed':
    'No se pudo confirmar la cancelación. La prueba sigue en curso: esperá a que termine o volvé a tocar Detener.',
  'sql.say.verifying': 'Verificando en el servidor (Practical a Sandbox)… No es la nota oficial.',
  'sql.say.trialDirty':
    'Probando en esta máquina el texto del editor (hay cambios sin guardar). No es la nota oficial.',
  'sql.say.trial': 'Probando en esta máquina…',
  'sql.say.stopping': 'Deteniendo la prueba…',
  'sql.say.resetAsk': 'Se reemplazará tu texto por el starter. Volvé a tocar para confirmar.',
  'sql.say.resetDone':
    'Se restauró el starter en el editor. Tu repositorio no cambia hasta que guardes. Cada prueba ya empieza de una base nueva.',
  'sql.say.submitted': 'Respuesta entregada.',
  'sql.say.submittedOther':
    'Entregado. Se fijó el commit {sha}, distinto del último que guardaste ({saved}).',
  'sql.say.notSaved': 'No se pudo guardar antes de entregar. No se entregó nada; reintentá.',
  'sql.say.submitFailed':
    'No se pudo entregar. Tu respuesta guardada sigue intacta; podés reintentar.',
  'sql.say.resolveFailed': 'No se pudo resolver el conflicto. No se cambió nada.',
  'sql.confirm.title': 'Confirmar la entrega',
  'sql.confirm.cancel': 'Cancelar',
  'sql.confirm.dirty':
    'Hay cambios sin guardar. Si confirmás, se guardan y se entrega ese texto. Después no vas a poder editar.',
  'sql.confirm.saved': 'Tu respuesta está guardada. Después de entregar no vas a poder editar.',
  'sql.confirm.savedCommit':
    'Guardado hasta el commit {sha}. Después de entregar no vas a poder editar.',
  'sql.confirm.saveAndSubmit': 'Guardar y entregar',
  'sql.confirm.submit': 'Confirmar entrega',
  'sql.conflict.title': 'Conflicto al guardar',
  'sql.conflict.text':
    'Tu repositorio tiene cambios que no están en tu copia. No se sobrescribió nada: elegí cómo seguir.',
  'sql.conflict.mine': 'Tu versión (la del editor)',
  'sql.conflict.remote': 'Versión del servidor',
  'sql.conflict.remoteUnknown':
    'Todavía no se puede mostrar el texto de tu repositorio: se baja cuando elegís «Usar la del servidor».',
  'sql.tab.statement': 'Enunciado',
  'sql.tab.tables': 'Tablas',
  'sql.tab.relations': 'Relaciones',
  'sql.tab.schema': 'Esquema',
  'sql.statement.note': 'Ejercicio {kind}. Cada prueba usa una base nueva con los datos visibles.',
  'sql.tables.none': 'El ejercicio no tiene tablas visibles.',
  'sql.code.schema': 'Esquema',
  'sql.code.schemaLabel': 'el esquema',
  'sql.code.data': 'Datos visibles',
  'sql.code.dataLabel': 'los datos visibles',
  'sql.code.copyLabel': 'Copiar {what}',
  'sql.code.copyFailed': 'No se pudo copiar',
  'sql.result.title': 'Resultado',
  'sql.result.empty': 'Probá la consulta para ver el resultado acá.',
  'sql.result.noRows': 'La consulta no devolvió filas.',
  'sql.result.rows.one': '1 fila',
  'sql.result.rows.many': '{n} filas',
  'sql.result.truncated': 'Resultado truncado ({rows})',
  'sql.result.summary': '{rows} · {ms} ms · {where} · no es la nota oficial.',
  'sql.result.where.local': 'prueba local',
  'sql.result.where.server': 'del servidor',
  'sql.result.error.SCRIPT_ERROR': 'Error en tu consulta',
  'sql.result.error.TIMEOUT': 'La prueba tardó demasiado',
  'sql.result.error.MEMORY': 'La prueba usó demasiada memoria',
  'sql.result.error.REJECTED': 'Sentencia no permitida',
  'sql.result.position': 'Línea {line}, columna {column}',
  'sql.result.goTo': 'Ir a la línea',
  'sql.result.goToLabel': 'Ir a la línea {line} del editor',
  'sql.table.rowsShown': 'Se muestran {shown} de {total} filas.',
  'sql.table.pk': 'Clave primaria',
  'sql.table.fk': 'Referencia a {ref}',
  'sql.table.nn': 'No admite NULL',
  'sql.relations.title': 'Relaciones entre las tablas',
  'sql.relations.noEdges': 'Tablas: {names}. Las tablas no tienen relaciones declaradas.',
  'sql.relations.describe': 'Tablas: {names}. Relaciones: {edges}.',
  'sql.relations.legend':
    'PK: clave primaria. FK: clave foránea. Cada flecha sale de la columna FK y llega a la columna que referencia; con el foco en una flecha se resaltan sus dos tablas.',
  'sql.env.label': 'Entorno SQL local',
  'sql.env.ready': 'Entorno SQL local listo',
  'sql.env.readyAnnounce': 'Entorno SQL local listo.',
  'sql.env.docker.title': 'Docker no está disponible',
  'sql.env.docker.text': 'Abrí Docker Desktop y esperá a que arranque.',
  'sql.env.docker-error.title': 'No se pudo revisar el entorno SQL',
  'sql.env.docker-error.text': 'Docker respondió con un error. Revisá Docker Desktop y reintentá.',
  'sql.env.image.title': 'Falta preparar el entorno SQL local',
  'sql.env.image.canPrepare':
    'Hay que bajar la imagen una vez. Podés seguir leyendo y escribiendo mientras se prepara.',
  'sql.env.image.notIncludedTitle': 'La imagen SQL local no está incluida',
  'sql.env.image.notIncluded': 'Esta versión de la app todavía no incluye la imagen.',
  'sql.env.preparing': 'Preparando el entorno SQL',
  'sql.env.progress': 'Avance de la preparación',
  'sql.env.mismatch.title': 'La imagen SQL es de otra versión del motor',
  'sql.env.mismatch.text':
    'La prueba local está bloqueada para no darte un resultado distinto del de la corrección. Podés actualizarla.',
  'sql.env.failed.title': 'No se pudo preparar el entorno SQL',
  'sql.env.failure.no-space':
    'No hay espacio en disco para la imagen. Liberá espacio (Docker Desktop: Settings > Resources) y reintentá.',
  'sql.env.failure.download': 'No se pudo preparar la imagen. Revisá tu conexión y reintentá.',
  'sql.env.failure.not-published': 'Esta versión de la app todavía no incluye la imagen SQL local.',
  'sql.env.failure.no-build-context':
    'No se encontró el material para construir la imagen en desarrollo.',
  'sql.env.action.prepare': 'Preparar entorno SQL',
  'sql.env.action.update': 'Actualizar entorno SQL',
  'sql.failure.wait': ' Esperá {seconds} s antes de reintentar.',
  'sql.failure.tooMany': 'Hiciste demasiadas pruebas seguidas.{wait}',
  'sql.failure.capacity':
    'Tu respuesta no se perdió: sigue en el editor y en tu repositorio. Practical no tiene capacidad ahora.{wait}',
  'sql.failure.closed': 'Este intento ya no acepta cambios: fue entregado o venció el plazo.',
  'sql.failure.unauthorized':
    'La sesión de este intento no está autorizada. Volvé a abrir el desafío desde la web.',
  'sql.failure.disabled': 'Los ejercicios SQL no están habilitados en este entorno.',
  'sql.failure.offline':
    'No hay conexión con Practical. Tu respuesta sigue en el editor y en tu repositorio.',
  'sql.failure.generic':
    'Practical no pudo atender el pedido. Tu respuesta no se perdió; reintentá en un momento.',

  // Ventana del editor (el shell que rodea al IDE, la vista previa y la vista SQL)
  'shell.sql.label': 'Editor de SQL',
  'shell.sql.unavailable':
    'No se pudo abrir la vista SQL. Cerrá esta ventana y abrila de nuevo desde la app; si sigue pasando, reiniciá la app.',
  'shell.views': 'Vistas del editor',
  'shell.ide': 'IDE',
  'shell.preview': 'Vista previa',
  'shell.status.starting': 'Iniciando',
  'shell.status.available': 'Disponible',
  'shell.status.error': 'Error',
  'shell.reload': 'Recargar',
  'shell.reload.label': 'Recargar vista previa',
  'shell.preview.frontend': 'Vista previa · {component}',
  'shell.close.frontend.label': 'Cerrar la vista de {component} y detener su frontend',
  'shell.close.backend.label': 'Cerrar la vista de {component}. El servidor sigue en ejecución.',
  'shell.preview.backend': '{component} · {page}',
  'shell.preview.swagger': 'Swagger',
  'shell.tab.starting': 'iniciando',
  'shell.tab.error': 'con error',
  'shell.divider': 'Cambiar el ancho de las herramientas',
  'shell.language.notice': 'El idioma del editor cambió. Recargá el editor para verlo.',
  'shell.language.reload': 'Recargar el editor',
  'shell.countdown.label': 'Tiempo restante',
  'shell.countdown.over': 'Tiempo agotado',
  'shell.countdown.late': 'Entrega tardía',
  'shell.countdown.warning': 'Quedan {m} minutos. Hacé commit de tus cambios.',
  'shell.countdown.dismiss': 'Entendido',
  'shell.countdown.hide': 'Ocultar el tiempo restante',
  'shell.countdown.show': 'Mostrar el tiempo restante',

  // Code editor language note (next to the language selector)
  'lang.monacoInfo.label': 'Idioma del editor de código',
  'lang.monacoInfo':
    'El editor SQL no soporta el idioma Portugués, se muestra en inglés en cambio. Para cambiar de idioma en el editor SQL se debe reiniciar.',
  // Workbench (VM runtime)
  'workbench.title': 'Workbench',
  'workbench.files': 'Tus archivos',
  'workbench.empty': 'No hay archivos para mostrar.',
  'workbench.chooseFile': 'Elegí un archivo para empezar.',
  'workbench.loading': 'Cargando tus archivos…',
  'workbench.offline': 'Se perdió la conexión. Tu trabajo está guardado; reintentamos solos.',
  'workbench.readOnly': 'La entrega está cerrada: el editor es solo lectura.',
  'workbench.retry': 'Reintentar',
  'workbench.build': 'Compilar',
  'workbench.test': 'Probar',
  'workbench.submit': 'Entregar',
  'workbench.tests.empty': 'Todavía no corriste las pruebas. Probar (Ctrl+Shift+T)',
  'workbench.areas': 'Áreas del workbench',
  'workbench.explorer': 'Explorador',
  'workbench.problems': 'Problemas',
  'workbench.tests': 'Pruebas',
  'workbench.output': 'Salida',
  'workbench.tutor': 'Tutor',
  'workbench.editorLabel': 'Editor de código Java',
  'workbench.brand': 'Desafío',
  'workbench.connected': 'Conectado',
  'workbench.editable': 'Edición habilitada',
  'workbench.loadFailed': 'No pudimos cargar tus archivos.',
  'workbench.openFailed': 'No se pudo abrir el archivo.',

  // Workbench Panels State Matrix & Actions
  'workbench.problems.loading': 'Buscando problemas en tu código…',
  'workbench.problems.empty': 'No se encontraron problemas en el código.',
  'workbench.problems.title': 'Problemas detectados',
  'workbench.problems.recoverableError': 'No pudimos analizar el código. Podés volver a intentar.',
  'workbench.problems.blocking': 'El analizador de código se detuvo.',
  'workbench.problems.offline': 'Sin conexión. El análisis continuará cuando vuelva la red.',
  'workbench.problems.readOnly': 'El desafío finalizó. Podés revisar los problemas detectados.',
  'workbench.problems.severityError': 'Error crítico',
  'workbench.problems.severityWarning': 'Advertencia',
  'workbench.problems.severityInfo': 'Información',

  'workbench.tests.loading': 'Ejecutando las pruebas del proyecto…',
  'workbench.tests.title': 'Resultados de las pruebas',
  'workbench.tests.recoverableError': 'Hubo una falla al correr las pruebas. Podés reintentar.',
  'workbench.tests.blocking': 'El entorno de pruebas no responde.',
  'workbench.tests.offline': 'Sin conexión. Podés seguir editando; reintentamos solos.',
  'workbench.tests.readOnly': 'La entrega está cerrada. Las pruebas son de solo lectura.',
  'workbench.tests.summary': '{passed} pasaron, {failed} fallaron, {skipped} omitidas',
  'workbench.tests.statusPassed': 'Pasó',
  'workbench.tests.statusFailed': 'Falló',
  'workbench.tests.statusSkipped': 'Omitida',
  'workbench.tests.run': 'Probar',
  'workbench.tests.runAgain': 'Volver a probar',

  'workbench.tutor.empty': 'Te ayuda a razonar el desafío; no te da la solución.',
  'workbench.tutor.title': 'Tutor pedagógico',
  'workbench.tutor.offline': 'Sin conexión. El tutor requiere red para responder.',
  'workbench.tutor.send': 'Enviar',
  'workbench.tutor.inputPlaceholder': 'Escribí tu consulta para el tutor…',
  'workbench.tutor.roleUser': 'Vos',
  'workbench.tutor.roleAssistant': 'Tutor',
  'workbench.tutor.subtitle': 'Las consultas quedan registradas',
  'workbench.tutor.emptyTitle': 'Consultale al tutor',
  'workbench.tutor.emptyExample1': '¿Qué caso borde me falta probar?',
  'workbench.tutor.emptyExample2': 'No entiendo este error de compilación',
  'workbench.tutor.thinking': 'El tutor está pensando…',
  'workbench.tutor.hint': 'Enter envía · Shift+Enter, nueva línea',
  'workbench.tutor.counter': '{count}/{max}',
  'workbench.tutor.retry': 'Repetir pregunta',
  'workbench.tutor.blocked':
    'El tutor no puede responder esa consulta. Reformulala contando qué probaste o qué parte no entendés.',
  'workbench.tutor.unavailable':
    'El tutor no está disponible por el momento. Podés seguir trabajando; tus archivos están a salvo.',
  'workbench.tutor.rateLimited':
    'Llegaste al límite de consultas al tutor. Podés volver a preguntar en {time}.',
  'workbench.tutor.rateLimitedNoTime':
    'Llegaste al límite de consultas al tutor. Probá de nuevo en un rato.',
  'workbench.tutor.timeout': 'El tutor no respondió a tiempo. Repetí la pregunta.',
  'workbench.tutor.uncertain':
    'No estamos seguros de que el tutor haya respondido. Repetí la misma pregunta antes de mandar otra.',
  'workbench.tutor.invalidMessage': 'Escribí una pregunta de hasta 2000 caracteres.',
  'workbench.tutor.denied': 'El tutor no está disponible para este intento.',
  'workbench.tutor.invalidResponse':
    'El tutor devolvió una respuesta inválida. Repetí la pregunta.',
  'workbench.tutor.unknown': 'No se pudo enviar la pregunta.',
  'workbench.tutor.closed':
    'El tutor no recibe más consultas: la entrega está cerrada o terminó la sesión.',
  'workbench.tutor.contextChip': '{file} · L{start}–{end}',
  'workbench.tutor.contextChipFile': '{file}',
  'workbench.tutor.contextTitle': 'El tutor ve este archivo y tu selección',
  'workbench.tutor.status.ready': 'Tutor listo',
  'workbench.tutor.status.waiting': 'Tutor respondiendo',
  'workbench.tutor.status.paused': 'Tutor en pausa',
  'workbench.tutor.status.uncertain': 'Tutor sin confirmar',
  'workbench.tutor.status.unavailable': 'Tutor no disponible',
  'workbench.tutor.status.closed': 'Tutor cerrado',
  'workbench.tutor.a11y.log': 'Conversación con el tutor',

  'workbench.output.loading': 'Esperando la salida del sistema…',
  'workbench.output.empty': 'No hay salida reciente.',
  'workbench.output.title': 'Salida del sistema',
  'workbench.output.recoverableError': 'No se pudo obtener la salida. Podés reintentar.',
  'workbench.output.blocking': 'El canal de salida se interrumpió.',
  'workbench.output.offline': 'Sin conexión. La salida se actualizará al reconectar.',
  'workbench.output.readOnly': 'La entrega está cerrada. Salida en solo lectura.',

  'workbench.terminal.title': 'Terminal',
  'workbench.terminal.loading': 'Iniciando terminal…',
  'workbench.terminal.empty': 'Escribí “help” para ver los comandos permitidos.',
  'workbench.terminal.ready': 'Terminal lista',
  'workbench.terminal.running': 'Ejecutando comando…',
  'workbench.terminal.recoverableError': 'No se pudo ejecutar el comando.',
  'workbench.terminal.blocking': 'El entorno de la terminal no responde.',
  'workbench.terminal.offline': 'Sin conexión. La terminal no puede ejecutar comandos.',
  'workbench.terminal.readOnly':
    'La entrega está cerrada o el plazo venció. Terminal en solo lectura.',
  'workbench.terminal.outputTruncated': '\r\n[salida truncada]\r\n',
  'workbench.terminal.helpText':
    'Comandos disponibles: help, clear, history, tpi-run, mvn, npm, ls, tree, cat, git',
  'workbench.terminal.help.help': 'help [comando] - Muestra ayuda de comandos permitidos',
  'workbench.terminal.help.clear': 'clear - Limpia la pantalla de la terminal',
  'workbench.terminal.help.history': 'history - Muestra el historial de comandos de la sesión',
  'workbench.terminal.help.tpi-run':
    'tpi-run build | tpi-run test [--class <FQN>] [--method <id>] | tpi-run run | tpi-run install [paquete]',
  'workbench.terminal.help.mvn':
    'mvn [-q] [clean] compile | test [-Dtest=Clase] | package. No se permiten plugins ni otros argumentos.',
  'workbench.terminal.help.npm':
    'npm test | start | run <script declarado en package.json> | ci | install <paquete>. Sin npx ni comandos de configuración o publicación.',
  'workbench.terminal.summary.build.ok': '✓ Compilación correcta.',
  'workbench.terminal.summary.build.failed':
    '✗ La compilación falló. Revisá los errores de arriba.',
  'workbench.terminal.summary.build.stopped':
    'La compilación se canceló o superó el tiempo límite.',
  'workbench.terminal.summary.test.ok': '✓ Pasaron todas las pruebas.',
  'workbench.terminal.summary.test.failed': '✗ Fallaron las pruebas. Revisá el detalle de arriba.',
  'workbench.terminal.summary.test.stopped':
    'Las pruebas se cancelaron o superaron el tiempo límite.',
  'workbench.terminal.summary.run.ok': '✓ El programa terminó.',
  'workbench.terminal.summary.run.failed': '✗ El programa terminó con error (código {code}).',
  'workbench.terminal.summary.run.stopped': 'La ejecución se canceló o superó el tiempo límite.',
  'workbench.toolbar.executeFailed': 'No se pudo iniciar el comando.',
  'workbench.gitSync.failed': 'No se pudo hacer el commit y subir los cambios.',
  'workbench.gitSync.noChanges': 'No hay cambios nuevos para subir.',
  'workbench.gitSync.savedAndPushed': 'Commit {oid} hecho y subido.',
  'workbench.gitSync.pushed': 'Cambios subidos.',
  'workbench.gitSync.busy': 'Hay un comando en curso. Esperá a que termine y probá de nuevo.',
  'workbench.gitSync.pushFailed':
    'No se pudieron subir los cambios al servidor. Se vuelven a intentar solos cada minuto.',
  'workbench.terminal.commandInProgress':
    'Hay un comando en curso. Esperá a que termine o cancelalo con Ctrl+C.',
  'workbench.terminal.help.ls': 'ls [ruta] - Lista archivos y carpetas del proyecto',
  'workbench.terminal.help.tree': 'tree [ruta] [--depth N] - Muestra el árbol de archivos',
  'workbench.terminal.help.cat': 'cat <archivo> - Muestra el contenido de un archivo de texto',
  'workbench.terminal.help.git': 'git status | git diff [ruta] | git log [-n N]',
  'workbench.terminal.unknownHelpTopic': 'Comando desconocido para ayuda: {topic}',
  'workbench.terminal.emptyHistory': 'No hay comandos en el historial',
  'workbench.terminal.invalidPasteControlChar':
    'Pegado rechazado: contiene caracteres de control o saltos de línea',
  'workbench.terminal.lineTooLong': 'Línea demasiado larga (máximo 512 bytes)',
  'workbench.terminal.a11y.label': 'Terminal de comandos',

  'workbench.blocking.safeNotice': 'Tus archivos y cambios están a salvo en el entorno.',
  'workbench.blocking.copyDiagnosis': 'Copiar diagnóstico',
  'workbench.blocking.copied': 'Diagnóstico copiado',

  // Title bar & Countdown
  'workbench.titlebar.challenge': 'Desafío',
  'workbench.titlebar.attempt': 'Intento {id}',
  'workbench.titlebar.deadline': 'Tiempo restante: {time}',
  'workbench.titlebar.deadlineExpired': 'Plazo vencido',
  'workbench.deadline.warn15': 'Atención: quedan 15 minutos para entregar.',
  'workbench.deadline.warn5': 'Atención: quedan 5 minutos para entregar.',
  'workbench.deadline.warn1': 'Urgente: queda 1 minuto para el cierre del plazo.',
  'workbench.deadline.expired': 'El plazo del desafío venció. El editor pasó a modo solo lectura.',
  'workbench.deadline.dismiss': 'Entendido',

  // Status bar
  'workbench.statusbar.branch': 'Rama: {branch}',
  'workbench.statusbar.position': 'Lín {line}, Col {column}',
  'workbench.statusbar.language': 'Java',
  'workbench.statusbar.jdtActive': 'JDT LS activo',
  'workbench.statusbar.jdtLoading': 'JDT LS iniciando',
  'workbench.statusbar.jdtError': 'JDT LS con errores',
  'workbench.statusbar.connectionOk': 'Conectado',
  'workbench.statusbar.connectionOffline': 'Sin conexión',
  'workbench.statusbar.evidenceOk': 'Evidencia al día',
  'workbench.statusbar.evidencePending': 'Evidencia pendiente',
  'workbench.statusbar.deliveryOpen': 'Entrega abierta',
  'workbench.statusbar.deliverySubmitting': 'Enviando entrega…',
  'workbench.statusbar.deliveryDone': 'Entregado',
  'workbench.statusbar.deliveryReadOnly': 'Entrega: entregada',

  // Submit confirmation dialog
  'workbench.submit.confirmTitle': 'Confirmar entrega del desafío',
  'workbench.submit.confirmLead':
    'Revisá el resumen de tu intento antes de entregar definitivamente.',
  'workbench.submit.summaryFiles': 'Archivos en el proyecto: {count}',
  'workbench.submit.summaryDirty': 'Hay modificaciones sin guardar en el editor.',
  'workbench.submit.summaryClean': 'Todos los archivos guardados.',
  'workbench.submit.summaryTests': 'Pruebas: {summary}',
  'workbench.submit.summaryTestsNone': 'Pruebas: todavía no corriste las pruebas.',
  'workbench.submit.unpushedWarning':
    'Al entregar, se congela el estado actual del repositorio en el servidor.',
  'workbench.submit.confirmAction': 'Sí, confirmar y entregar',
  'workbench.submit.cancelAction': 'Cancelar y seguir editando',
  'workbench.submit.submittingTitle': 'Entregando tu trabajo…',
  'workbench.submit.submittingDetail': 'Congelamos tu entrega en el servidor. Tarda unos segundos.',
  'workbench.submit.successTitle': '¡Entrega confirmada!',
  'workbench.submit.received': 'Recibimos tu entrega el {date} a las {time}.',
  'workbench.submit.receipt': 'Comprobante: {receipt}.',
  'workbench.submit.readOnlyDetail': 'El editor pasó a modo solo lectura.',
  'workbench.submit.alreadySubmittedTitle': 'Intento ya entregado',
  'workbench.submit.alreadySubmittedDetail':
    'Tu intento ya había sido entregado. El editor permanece en solo lectura.',
  'workbench.submit.failureTitle': 'No se pudo entregar el intento',
  'workbench.submit.failureConflict':
    'El servidor detectó un conflicto al entregar. Tu trabajo sigue disponible para editar; esperá unos segundos y probá de nuevo.',
  'workbench.submit.failureAlreadySubmitted':
    'El servidor informa que este intento ya fue entregado. Actualizá la app para confirmar el estado antes de seguir editando.',
  'workbench.submit.failurePendingGitEvidence':
    'Todavía se está sincronizando la evidencia de Git necesaria para entregar. Esperá unos segundos y reintentá.',
  'workbench.submit.failureGeneric':
    'No pudimos entregar el intento. Tu trabajo sigue disponible para editar; probá de nuevo.',
  'workbench.submit.retryAction': 'Reintentar entrega',
  'workbench.submit.closeAction': 'Cerrar',
  'workbench.clipboard.externalPasteBlocked': 'Pegar desde fuera del editor no está permitido.',

  // Pestaña API (cliente HTTP del propio backend)
  'api.tab': 'API',
  'api.status.idle': 'Sin sesión de API',
  'api.status.waiting': 'Levantá tu backend para probar la API',
  'api.status.ready': 'Conectado',
  'api.status.error': 'No se pudo conectar con tu backend',
  'api.waiting.hint': 'Cuando tu servidor responda, vas a ver acá sus endpoints.',
  'api.endpoints.title': 'Endpoints',
  'api.endpoints.search': 'Buscar endpoint',
  'api.endpoints.refresh': 'Actualizar',
  'api.endpoints.none': 'Sin resultados',
  'api.pick': 'Elegí un endpoint de la lista para probarlo',
  'api.manual.title': 'Petición manual',
  'api.manual.hint': 'No se detectó un documento OpenAPI: escribí la ruta a mano.',
  'api.params.title': 'Parámetros',
  'api.params.required': 'obligatorio',
  'api.request.method': 'Método',
  'api.request.path': 'Ruta',
  'api.request.headers': 'Encabezados (opcional)',
  'api.request.headersHint': 'Uno por línea, con el formato Nombre: valor',
  'api.request.body': 'Cuerpo (JSON)',
  'api.request.try': 'Probar',
  'api.request.sending': 'Enviando…',
  'api.request.cancel': 'Cancelar',
  'api.response.title': 'Respuesta',
  'api.response.headers': 'Encabezados de la respuesta',
  'api.response.copy': 'Copiar',
  'api.response.copied': 'Copiado',
  'api.response.copyFailed': 'No se pudo copiar',
  'api.response.failed': 'No se pudo completar el envío',
  'api.response.truncated': 'Respuesta truncada por tamaño',
  'api.history.title': 'Historial',
  'api.history.empty': 'Sin pedidos en esta sesión',
  'api.status.noServer': 'Tu programa no escucha en ningún puerto',
  'api.status.connecting': 'Conectando con tu programa…',
  'api.noServer.title': 'Tu programa todavía no escucha en ningún puerto',
  'api.noServer.hint':
    'Si escribís un endpoint (por ejemplo GET /ping) y ejecutás tu programa, lo vas a ver acá.',
  'api.noServer.example': 'Ver un ejemplo mínimo',
  'api.choose.title': 'Tu programa escucha en varios puertos',
  'api.choose.hint': 'Elegí cuál es tu API para conectarte:',
  'api.choose.port': 'Puerto {port}',
  'api.source.code': 'en tu código',
  'api.source.api': 'publicado por tu API',
  'api.source.both': 'en tu código y publicado por tu API',
  'api.restart': 'Reiniciá tu programa para probar este endpoint',
  'api.partial.hint': 'Reemplazá el * de la ruta por el valor que corresponda.',
  'api.listedOffline': 'Estos endpoints salen de tu código. Ejecutá tu programa para probarlos.',
  'api.detail.offline': 'Ejecutá tu programa para probarlo',
  'api.manual.ping': 'Probar /ping',
  'review.heading': 'Revisar un intento',
  'review.lead':
    'Un intento entregado corre localmente en Docker. Detené la revisión para borrar todo lo que creó.',
  'review.submission': 'Intento',
  'review.technicalLog': 'Registro técnico',
  'review.viewCode': 'Ver código',
  'review.openPreview': 'Abrir vista previa',
  'review.stop': 'Detener revisión',
  'review.stopConfirm':
    '¿Detener la revisión? El borrador queda guardado y podés retomarlo con un código nuevo.',
  'review.sessionExpires': 'Revisión abierta · vence en {time}',
  'review.sessionWarning': 'La revisión vence en 15 minutos. Extendé desde la barra de sesión.',
  'review.sessionExtend': 'Extender 1 h',
  'review.sessionExtended': 'Revisión extendida.',
  'review.sessionExtendFailed': 'No se pudo extender la revisión.',
  'review.sessionMax': 'Máximo alcanzado',
  'review.commit': 'Commit {sha}',
  'review.archive': 'Archivo: {size}',
  'review.state.idle.title': 'Revisar un intento',
  'review.state.idle.detail': 'Abrí el link de revisión desde la web para empezar.',
  'review.state.launching.title': 'Abriendo la revisión…',
  'review.state.launching.detail': 'Verificando el código con el servidor.',
  'review.state.preparing.title': 'Preparando el espacio de trabajo…',
  'review.state.preparing.detail':
    'Descargando el intento, verificando su SHA-256 y extrayéndolo en su propio volumen.',
  'review.state.starting.title': 'Iniciando los componentes…',
  'review.state.starting.detail': 'Composición del commit {sha}.',
  'review.state.ready.title': 'Revisión lista',
  'review.state.ready.detail': 'Commit {sha}: {files} archivo(s), {size}.',
  'review.notice.rootful':
    'Docker Engine en esta máquina Linux corre rootful. Los contenedores del review están endurecidos, etiquetados y en una red privada, pero el daemon no es rootless.',
  'review.state.stopping.title': 'Cerrando la revisión…',
  'review.state.stopping.detail':
    'Deteniendo los componentes y borrando lo que creó esta revisión.',
  'review.state.stopped.title': 'La revisión está cerrada',
  'review.state.stopped.detail.user': 'Sus componentes y su espacio de trabajo fueron borrados.',
  'review.state.stopped.detail.ttl':
    'La revisión llegó a su límite de tiempo, así que se borraron sus componentes y su espacio de trabajo. Abrí un nuevo link para empezar de nuevo.',
  'review.failure.invalid-code': 'El código de revisión no es válido',
  'review.failure.code-used': 'Este código de revisión ya se usó',
  'review.failure.docker-unavailable': 'Docker no está disponible',
  'review.failure.network': 'No se pudo conectar con el servidor',
  'review.failure.unsupported-stack': 'Este intento no puede correr en esta app',
  'review.failure.workspace': 'No se pudo preparar el intento',
  'review.failure.composition': 'Los componentes no iniciaron',
  'review.failure.exchange': 'No se pudo abrir la revisión',
  'review.failure.internal': 'No se pudo abrir la revisión',
  'api.language.java': 'Java',
  'api.language.csharp': 'C#',
  'api.language.node': 'Node',
  'api.target.label': 'Backend al que va la API',
  'api.target.choose.title': 'Elegí a qué backend querés pegarle',
  'api.target.choose.hint':
    'Este desafío tiene varios backends. Elegí uno para ver sus endpoints y probarlos.',
  'api.target.port': 'puerto {port}',
  'api.target.state.ready': 'conectado',
  'api.target.state.waiting': 'levantando…',
  'api.target.state.noServer': 'sin servidor',
  'api.target.state.connecting': 'conectando…',
  'api.target.state.idle': 'sin sesión',
  'api.target.state.error': 'sin conexión',
  'api.request.to': 'Destino: {name} ({language})',
  'api.component.waiting': 'El backend «{name}» todavía no levantó',
  'api.component.noServer': '«{name}» todavía no escucha en ningún puerto',
  'api.component.connecting': 'Conectando con «{name}»…',
  'api.choose.titleFor': '«{name}» escucha en varios puertos',
  'api.node.noScan':
    'En un backend Node la lista sale del OpenAPI que publique; si no publica uno, usá el modo manual.',
  'api.error.componentDown':
    'El backend «{name}» todavía no responde. Levantalo para probar la API.',
  'api.error.invalid-request': 'El request no tiene el formato esperado.',
  'api.error.invalid-method': 'Ese método HTTP no está permitido.',
  'api.error.invalid-path':
    'La ruta no es válida: tiene que empezar con / y no llevar caracteres de control.',
  'api.error.absolute-url':
    'Escribí solo la ruta (por ejemplo /students), sin http:// ni el servidor.',
  'api.error.path-traversal': 'La ruta sale de la raíz del backend con ../ y no se envía.',
  'api.error.foreign-origin': 'Solo se puede llamar al backend del desafío, no a otro servidor.',
  'api.error.forbidden-header':
    'Ese header lo controla la app (Host, Content-Length, Proxy-*…) y no se puede fijar.',
  'api.error.invalid-pair': 'Un header o parámetro no es válido: revisá el nombre y el valor.',
  'api.error.body-too-large': 'El body supera el máximo de 1 MiB.',
  'api.error.invalid-body': 'El body tiene que ser texto.',
  'api.error.invalid-target': 'El backend elegido no es válido.',
  'api.error.invalid-url': 'No se pudo armar la URL con esa ruta y esos parámetros.',
  'api.error.no-target': 'Primero elegí a qué backend querés pegarle.',
  'api.error.no-backend': 'Todavía no hay conexión con el backend. Esperá a que levante.',
  'api.error.unavailable': 'La pestaña API no está disponible ahora.',
  'api.tools.title': 'Variables, autenticación y colecciones',
  'api.vars.title': 'Variables',
  'api.vars.scope': 'Ámbito',
  'api.vars.scope.global': 'Todos los componentes',
  'api.vars.hint':
    'Una por línea: nombre=valor. Usalas como {example} en la ruta, los headers y el body. Los valores de nombres como token o password no se guardan.',
  'api.vars.missing': 'Falta definir: {names}',
  'api.auth.title': 'Autenticación',
  'api.auth.type': 'Tipo',
  'api.auth.none': 'Ninguna',
  'api.auth.bearer': 'Bearer token',
  'api.auth.basic': 'Basic',
  'api.auth.apikey': 'API key',
  'api.auth.token': 'Token',
  'api.auth.user': 'Usuario',
  'api.auth.password': 'Contraseña',
  'api.auth.header': 'Nombre del header',
  'api.auth.value': 'Valor',
  'api.auth.hint': 'No se guarda: vale hasta que cierres esta pestaña.',
  'api.collections.title': 'Colecciones',
  'api.collections.empty': 'Todavía no guardaste ningún request.',
  'api.collections.save': 'Guardar en colección',
  'api.collections.name': 'Nombre del request',
  'api.collections.collection': 'Colección',
  'api.collections.defaultName': 'Mi colección',
  'api.collections.includeBody': 'Incluir el body',
  'api.collections.includeBody.hint': 'Dejalo apagado si el body tiene datos sensibles.',
  'api.collections.saved': 'Guardado',
  'api.collections.load': 'Cargar',
  'api.collections.delete': 'Borrar',
  'api.collections.export': 'Exportar',
  'api.collections.exported': 'Copiado',
  'api.collections.import': 'Importar',
  'api.collections.import.hint': 'Pegá acá lo que exportaste y tocá Importar.',
  'api.collections.import.invalid': 'Ese texto no es una colección válida.',
  'api.collections.imported': 'Importado',
  'api.curl.copy': 'Copiar como cURL',
  'api.curl.copied': 'Copiado',
  'api.curl.hint': 'Los headers con credenciales salen sin su valor.',
  'api.history.persisted': 'El historial se guarda en esta máquina, sin body ni headers.',

  // "Preparar mi equipo" (tutorial, separate from the challenge)
  'tutorial.title': 'Preparar mi equipo',
  'tutorial.entry': 'Preparar mi equipo para practicar',
  'tutorial.lead':
    'Baja lo necesario para practicar en tu computadora. Es aparte de tus desafíos: no crea intentos ni entregas.',
  'tutorial.loading': 'Cargando…',
  'tutorial.back': 'Volver',
  'tutorial.cancel': 'Cancelar',
  'tutorial.quit': 'Cerrar la aplicación',
  'tutorial.retry': 'Reintentar',
  'tutorial.unavailable.session': 'Terminá o cerrá tu intento antes de preparar el equipo.',
  'tutorial.unavailable.restoring': 'Esperá un momento: la app todavía está recuperando tu sesión.',
  'tutorial.unavailable.docker': 'Docker no responde. Abrilo y volvé a intentar.',
  'tutorial.review.imagesTitle': 'Se van a bajar estas imágenes',
  'tutorial.review.total': 'En total ocupan unos {size} en el disco.',
  'tutorial.review.docker': 'La práctica usa el Docker de tu computadora.',
  'tutorial.review.cleanup':
    'Al terminar se borran solo los contenedores, la red y los volúmenes temporales de la práctica. Las imágenes quedan para tus desafíos.',
  'tutorial.review.noRecords': 'No genera intentos, entregas, puntajes ni registros.',
  'tutorial.review.noTelemetry': 'No se envía telemetría y no se usa IA.',
  'tutorial.review.extra': 'Bajar también Node y C#',
  'tutorial.review.omitted': 'No hay imagen disponible para {families}: se omite.',
  'tutorial.review.noJava':
    'Java no está disponible ahora: no vas a poder correr el programa de ejemplo. Igual podés bajar la plataforma y lo que esté disponible.',
  'tutorial.review.accept': 'Aceptar y empezar',
  'tutorial.downloading.title': 'Bajando las imágenes',
  'tutorial.downloading.lead': 'Puede tardar varios minutos. Podés cancelar.',
  'tutorial.downloading.starting': 'Empezando la descarga…',
  'tutorial.downloading.current': 'Bajando {role}…',
  'tutorial.downloading.present': 'Las imágenes ya están descargadas',
  'tutorial.downloading.count': 'imagen {done} de {total}',
  'tutorial.downloading.cancelling': 'Cancelando…',
  'tutorial.preparing.title': 'Preparando tu equipo',
  'tutorial.preparing.lead': 'Esto puede tardar un poco.',
  'tutorial.preparing.workspace': 'Creando el espacio de trabajo…',
  'tutorial.preparing.sample': 'Copiando el programa de ejemplo…',
  'tutorial.preparing.dependencies': 'Instalando las dependencias…',
  'tutorial.preparing.editor': 'Abriendo el editor…',
  'tutorial.editor.title': 'Práctica en el editor',
  'tutorial.editor.lead': 'El programa de ejemplo ya está en el editor.',
  'tutorial.editor.banner': 'Modo práctica — no es un desafío',
  'tutorial.editor.step1': 'Abrí Greeter.java en el explorador de archivos del editor.',
  'tutorial.editor.step2': 'Ejecutá los tests: en la terminal escribí tpi-run maven test.',
  'tutorial.editor.step3': 'Mirá los tests: tienen que quedar en verde.',
  'tutorial.editor.check.tests': 'Los tests del programa de ejemplo pasaron',
  'tutorial.editor.finish': 'Terminar práctica',
  'tutorial.cleaning.title': 'Limpiando…',
  'tutorial.cleaning.lead':
    'Se borran los contenedores, la red y los volúmenes temporales de la práctica. Las imágenes se quedan.',
  'tutorial.finished.title': 'Tu equipo está listo',
  'tutorial.finished.lead': 'Ya podés practicar. Esto quedó instalado:',
  'tutorial.finished.platform': 'Plataforma de práctica (editor y servicios)',
  'tutorial.finished.titleImages': 'Imágenes listas',
  'tutorial.finished.leadImages':
    'Se bajaron las imágenes, pero no se verificó que el programa de ejemplo corra.',
  'tutorial.finished.imagesTitle': 'Imágenes listas',
  'tutorial.finished.tests.verified': 'Tests del ejemplo: verificados, pasaron en tu equipo.',
  'tutorial.finished.tests.notVerified':
    'Tests del ejemplo: sin verificar. Corrélos en el editor para comprobarlo.',
  'tutorial.finished.tests.noJava':
    'Tests del ejemplo: no se pudieron correr porque Java no está disponible.',
  'tutorial.cleanupPending.title': 'Limpieza pendiente',
  'tutorial.cleanupPending.lead': 'Algo de la práctica pudo quedar en tu computadora.',
  'tutorial.cleanupPending.banner':
    'No se pudo cerrar el editor o borrar los archivos temporales de la práctica. Reintentá la limpieza.',
  'tutorial.cleanupPending.retry': 'Reintentar limpieza',
  'tutorial.finished.omitted': 'No hay imagen disponible para {families}: se omitió.',
  'tutorial.failed.title': 'No se pudo preparar tu equipo',
  'tutorial.failed.generic':
    'Algo falló al preparar tu equipo. Probá de nuevo; si sigue igual, avisá a quien da el curso.',
  'tutorial.failed.network': 'No hay conexión para bajar las imágenes. Revisá la red y reintentá.',
  'tutorial.failed.pull-timeout':
    'La descarga tardó demasiado. Reintentá con una conexión más estable.',
  'tutorial.failed.registry-unavailable':
    'El servidor de imágenes no responde. Reintentá más tarde.',
  'tutorial.failed.disk-full':
    'No hay espacio en el disco para las imágenes. Liberá espacio y reintentá.',
  'tutorial.failed.daemon-unavailable': 'Docker no está corriendo. Abrilo y reintentá.',
  'tutorial.failed.docker-permission':
    'Tu usuario no puede usar Docker. Revisá los permisos de Docker en tu computadora.',
  'tutorial.failed.image-not-found':
    'Falta una de las imágenes del tutorial. Avisá a quien da el curso.',
  'tutorial.failed.digest-mismatch':
    'Una imagen descargada no coincide con su verificación, así que no se usó. Reintentá o avisá a quien da el curso.',
  'tutorial.failed.lock-unusable':
    'La lista de imágenes de la app está dañada. Reinstalá la app o avisá a quien da el curso.',
  'tutorial.failed.java-not-configured':
    'La app no tiene Java configurado para este tutorial. Avisá a quien da el curso.',
  'tutorial.failed.catalog-unavailable':
    'No se pudo leer la lista de imágenes del servidor. No se descarga nada sin esa lista. Reintentá en unos segundos.',
  'tutorial.failed.ide-prepare-failed': 'No se pudo preparar el editor. Reintentá.',
  'tutorial.failed.ide-launch-failed': 'No se pudo abrir el editor. Reintentá.',
  'tutorial.failed.workspace-conflict':
    'Ya hay un espacio de trabajo del tutorial que no coincide. Reintentá; si sigue igual, avisá a quien da el curso.',
  'tutorial.failed.internal':
    'Pasó algo inesperado. Reintentá; si sigue igual, avisá a quien da el curso.',
  'tutorial.role.toolchain': 'Herramientas de compilación',
  'tutorial.role.toolchain.java': 'Java (Maven)',
  'tutorial.role.toolchain.node': 'Node.js',
  'tutorial.role.toolchain.csharp': 'C# (.NET)',
  'tutorial.role.service': 'Servicio de prueba',
  'tutorial.role.ide': 'Entorno de edición (IDE)',
  'tutorial.role.editor-gateway': 'Puerta de acceso al editor',
  'tutorial.role.egress-proxy': 'Proxy de salida',
  'tutorial.role.sql-runner': 'Ejecutor de SQL',
  'tutorial.role.repository-provisioner': 'Preparador del repositorio',
} as const;

export type MessageKey = keyof typeof es;
export type MessageParams = Readonly<Record<string, string | number>>;
