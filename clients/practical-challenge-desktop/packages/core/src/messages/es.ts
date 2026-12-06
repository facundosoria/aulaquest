// Finished sentences that the core and the main process build for the student, in Spanish (voseo).
// Same keys and `{name}` placeholders in `en.ts` and `pt.ts`. Read them with `m()` (see `index.ts`).

export const es = {
  'containerChecks.la-app-no-puede-llegar':
    'La app no puede llegar al servidor X de la pantalla que recibió. En macOS instalá XQuartz, abrí XQuartz > Settings > Security y activá "Allow connections from network clients", reiniciá XQuartz, ejecutá "xhost +localhost" en una Terminal y volvé a ejecutar el comando docker.',
  'containerChecks.la-app-no-puede-llegar-2':
    'La app no puede llegar a la pantalla de Windows (WSLg). En PowerShell ejecutá "wsl --update" y después "wsl --shutdown", reiniciá Docker Desktop y volvé a ejecutar el comando docker. WSLg necesita Windows 10 21H2 o más nuevo, o Windows 11, y el comando docker tiene que incluir las opciones de WSLg (-e DISPLAY=:0 y los montajes /run/desktop/mnt/host/wslg).',
  'containerChecks.docker-desktop-tiene-que-usar':
    'Docker Desktop tiene que usar contenedores Linux. Hacé clic derecho en el ícono de Docker de la barra de tareas, elegí "Switch to Linux containers..." y volvé a revisar.',
  'containerChecks.la-app-no-pudo-leer':
    'La app no pudo leer la memoria del motor de Docker. Reiniciá Docker Desktop y probá de nuevo.',
  'containerChecks.docker-tiene-memtotalbytes-gb-de':
    'Docker tiene {memTotalBytes} GB de memoria y la app necesita al menos {minBytes} GB para arrancar la evaluación. Cerrá la app y volvé a ejecutar el comando de la página del curso: ajusta la memoria de WSL a tu computadora y lo reinicia con tu confirmación. Si lo hacés a mano, poné "memory={recommendedGb}GB" en la sección [wsl2] de %UserProfile%\\.wslconfig, ejecutá "wsl --shutdown", reiniciá Docker Desktop y probá de nuevo.',
  'containerChecks.docker-tiene-memtotalbytes-gb-podes-seguir':
    'Docker tiene {memTotalBytes} GB de memoria, menos de los {recommendedGb} GB recomendados. Podés seguir: la evaluación funciona, pero puede andar más lenta. Si notás lentitud, cerrá los programas que no estés usando (navegadores con muchas pestañas, otros editores, juegos) y los contenedores de Docker que no sean de la evaluación para liberar memoria.',
  'containerChecks.el-contenedor-de-la-app':
    'El contenedor de la app necesita una red normal de Docker para llegar al editor y a la plataforma. Quitá la opción "--network" del comando docker (o ejecutá el comando exactamente como lo muestra la página del curso) y volvé a iniciarlo.',
  'containerChecks.la-app-no-pudo-revisar':
    'La app no pudo revisar su volumen de datos. Volvé a ejecutar el comando docker.',
  'containerChecks.la-app-necesita-un-volumen':
    'La app necesita un volumen de Docker para sus datos; sin él, perdés tu sesión al cerrarla. Agregá "-v tpi-desktop-data:/data" al comando docker y ejecutalo de nuevo.',
  'containerChecks.la-app-no-puede-escribir':
    'La app no puede escribir en su volumen de datos. Quitá el volumen con "docker volume rm tpi-desktop-data" (vas a tener que vincular de nuevo) y volvé a ejecutar el comando docker.',
  'containerChecks.no-se-revisa-dentro-del':
    'No se revisa dentro del contenedor: Docker Desktop ya lo está ejecutando sobre WSL 2.',
  'containerChecks.la-clasificacion-del-motor-no':
    'La clasificación del motor no se aplica dentro del contenedor: describiría el socket de Docker montado, no tu motor.',
  'containerChecks.no-hace-falta-en-modo':
    'No hace falta en modo navegador: la app se muestra en tu navegador, no en una ventana.',
  'containerChecks.el-contenedor-no-ve-la':
    'El contenedor no ve la memoria de esta computadora; en su lugar se revisa la memoria del motor de Docker.',
  'dataRemovalExecutor.se-conservo-porque-no-se':
    'Se conservó porque no se pudo quitar otro volumen del mismo espacio de trabajo ({unit}).',
  'dataRemovalExecutor.no-se-confirmo-el-espacio': 'No se confirmó el espacio de trabajo.',
  'dataRemovalInventory.no-se-pudo-leer-la': 'No se pudo leer la lista de datos locales de la app.',
  'dataRemovalInventory.docker-no-esta-corriendo-asi':
    'Docker no está corriendo, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
  'dataRemovalInventory.no-se-pudo-leer-docker':
    'No se pudo leer Docker, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
  'dataRemovalPolicy.este-espacio-de-trabajo-puede':
    'Este espacio de trabajo puede tener trabajo que nunca se subió con push. Borrarlo no se puede deshacer.',
  'dataRemovalPolicy.hay-una-sesion-de-evaluacion':
    'Hay una sesión de evaluación activa. Primero desvinculá esta computadora y después borrá los datos de la app.',
  'egressPolicy.la-direccion-del-backend-api':
    'La dirección del backend (API_GATEWAY_URL) no se puede permitir desde el editor: tiene que ser un nombre de host, y una dirección localhost solo sirve en desarrollo. El editor no puede llegar a la plataforma hasta que se arregle.',
  'egressProxy.ideDegraded':
    'Las conexiones bloqueadas por el proxy de red del editor podrían dejar de informarse: no se pudo seguir su registro.',
  'egressProxy.toolchainDegraded':
    'Las conexiones bloqueadas para las corridas de herramientas podrían dejar de informarse: no se pudo seguir el registro de su proxy de red.',
  'engineCompat.un-motor-de-contenedores-no': 'un motor de contenedores no reconocido',
  'engineCompat.compatibles-docker-desktop-y-docker':
    'Compatibles: Docker Desktop y Docker Engine en Linux. Tolerados, sin garantía: ',
  'engineCompat.label-tolerado-sin-garantia-no':
    '{label} (tolerado, sin garantía: no es parte de los motores validados)',
  'engineCompat.el-motor-de-contenedores-tiene':
    'El motor de contenedores tiene {memTotalBytes} GB de memoria y el entorno de la evaluación necesita al menos {minBytes} GB. ',
  'engineCompat.el-motor-de-contenedores-tiene-podes-seguir':
    'El motor de contenedores tiene {memTotalBytes} GB de memoria, menos de los {recommendedGb} GB recomendados. Podés seguir: la evaluación funciona, pero puede andar más lenta. Si notás lentitud, cerrá los programas que no estés usando (navegadores con muchas pestañas, otros editores, juegos) y los contenedores que no sean de la evaluación para liberar memoria.',
  'engineCompat.crea-o-edita-userprofile-wslconfig':
    'Creá o editá "%UserProfile%\\.wslconfig" con las líneas "[wsl2]", "memory={recommendedGb}GB" y "swap=2GB", ejecutá "wsl --shutdown" en una terminal y volvé a iniciar el motor.',
  'engineCompat.need-con-el-backend-wsl':
    '{need}Con el backend WSL 2: {wsl} Con el backend Hyper-V: Docker Desktop > Settings > Resources > Memory.',
  'engineCompat.need-abri-docker-desktop-settings':
    '{need}Abrí Docker Desktop > Settings > Resources, subí Memory y elegí Apply & restart.',
  'engineCompat.need-abri-rancher-desktop-preferences':
    '{need}Abrí Rancher Desktop > Preferences > Virtual Machine > Hardware, subí Memory y aplicá.',
  'engineCompat.need-ejecuta-colima-stop-y':
    '{need}Ejecutá "colima stop" y después "colima start --memory {recommendedGb}" (mantené tus otras opciones de inicio).',
  'engineCompat.need-este-motor-usa-la':
    '{need}Este motor usa la memoria de esta computadora: cerrá otras aplicaciones o usá una computadora con más RAM.',
  'engineCompat.docker-desktop-esta-usando-contenedores':
    'Docker Desktop está usando contenedores Windows, pero el entorno de la evaluación necesita contenedores Linux. Hacé clic derecho en el ícono de Docker Desktop de la bandeja del sistema, elegí "Switch to Linux containers...", esperá a que reinicie y volvé a revisar.',
  'engineCompat.el-motor-de-contenedores-informa':
    'El motor de contenedores informa el tipo de sistema "{osType}", pero el entorno de la evaluación necesita contenedores Linux. Cambiá el motor a contenedores Linux (o usá Docker Desktop con contenedores Linux) y volvé a revisar.',
  'engineCompat.docker-rootless-no-es-compatible':
    'Docker rootless no es compatible: el entorno de la evaluación necesita un motor con permisos de root para aislar el editor de tu computadora. Usá Docker Engine estándar o Docker Desktop. {supported}',
  'engineCompat.este-motor-de-contenedores-no':
    'Este motor de contenedores no es compatible (detectamos {detected}). El entorno de la evaluación está validado en motores específicos y se niega a correr con un aislamiento más débil. {supported}',
  'engineCompat.no-se-revisa-hasta-que': 'No se revisa hasta que el motor use contenedores Linux.',
  'pairingFlow.no-hay-ninguna-vinculacion-en': 'No hay ninguna vinculación en curso.',
  'pairingFlow.la-app-no-pudo-leer':
    'La app no pudo leer el texto del consentimiento ni su almacenamiento seguro. Reiniciá la app y probá de nuevo.',
  'pairingFlow.la-app-no-pudo-crear':
    'La app no pudo crear las claves que necesita para una sesión segura. Reiniciá la app y probá de nuevo.',
  'pairingFlow.algo-salio-mal-al-conectar':
    'Algo salió mal al conectar. Puede que el código de vinculación ya se haya usado. Pedí un código nuevo en la página del desafío y probá de nuevo.',
  'pairingFlow.no-se-pudo-guardar-la':
    'No se pudo guardar la sesión de forma segura en esta computadora, así que no se inició. Pedí un código nuevo en la página del desafío y probá de nuevo.',
  'pairingFlow.no-se-pudo-guardar-la-keychain':
    'No se pudo guardar la sesión de forma segura en esta computadora, así que no se inició. Si el sistema te pidió permiso para usar el llavero y elegiste «Denegar», pedí un código nuevo en la página del desafío y, cuando vuelva a preguntar, elegí «Permitir siempre».',
  'requirements.tu-usuario-no-puede-usar':
    'Tu usuario no puede usar Docker. Agregalo al grupo docker con "sudo usermod -aG docker $USER" y después cerrá sesión y volvé a entrar. Los miembros del grupo docker tienen acceso equivalente a root en esta computadora.',
  'requirements.tu-usuario-no-puede-usar-2':
    'Tu usuario no puede usar Docker Desktop. Pedile a un administrador que lo agregue al grupo local docker-users (en Administración de equipos, o con "net localgroup docker-users <tu usuario> /add" en un símbolo del sistema de administrador) y después cerrá sesión y volvé a entrar. Los miembros del grupo docker-users tienen acceso equivalente a administrador en esta computadora.',
  'requirements.tu-usuario-no-puede-usar-3':
    'Tu usuario no puede usar Docker. Asegurate de que Docker Desktop esté corriendo y de que este usuario pueda usarlo, y probá de nuevo.',
  'requirements.no-se-reviso-porque-este': 'No se revisó porque este usuario no puede usar Docker.',
  'requirements.no-se-reviso-porque-docker': 'No se revisó porque Docker no está corriendo.',
  'requirements.hace-falta-al-menos-minrambytes':
    'Hace falta al menos {minRamBytes} GB de RAM (detectamos {totalRamBytes} GB). Cerrá otras aplicaciones o usá una computadora con más memoria.',
  'requirements.hace-falta-al-menos-minfreediskbytes':
    'Hace falta al menos {minFreeDiskBytes} GB de espacio libre en el disco del sistema (detectamos {freeDiskBytes} GB). Liberá espacio en ese disco y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'requirements.no-hay-espacio-para-preparar':
    'No hay espacio libre suficiente para preparar el entorno: se necesitan {requiredGb} GB y hay {freeGb} GB libres. Liberá espacio y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'requirements.no-hay-espacio-para-preparar-en':
    'No hay espacio libre suficiente para preparar el entorno: se necesitan {requiredGb} GB y hay {freeGb} GB libres en {path}. Liberá espacio en ese disco y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'requirements.poco-espacio-libre':
    'Quedan {freeGb} GB libres. Alcanza para preparar el entorno, pero se recomiendan al menos {minFreeDiskBytes} GB. Podés continuar; si una descarga falla por falta de espacio, liberá espacio. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'requirements.docker-no-esta-disponible-instala':
    'Docker no está disponible. Instalá o iniciá Docker Desktop (o Docker Engine) y volvé a revisar.',
  'requirements.hace-falta-docker-engine-mindockermajor':
    'Hace falta Docker Engine {minDockerMajor} o más nuevo (detectamos {version}). El entorno de la evaluación usa funciones de aislamiento de red de los motores recientes para que el editor no pueda llegar a tu computadora. Actualizá Docker y volvé a revisar.',
  'requirements.en-windows-hace-falta-wsl':
    'En Windows hace falta WSL 2. Activalo con "wsl --install" y reiniciá la computadora.',
  'requirements.wsl-2-esta-instalado-pero':
    'WSL 2 está instalado pero su máquina virtual no puede arrancar. Ejecutá "wsl --shutdown" y reiniciá Docker Desktop. Si sigue igual, reiniciá la PC, cerrá las aplicaciones que usan mucha memoria y confirmá que la virtualización esté activada en la BIOS.',
  'runRequirementChecks.docker-todavia-esta-iniciando': 'Docker todavía está iniciando.',
  'runRequirementChecks.docker-todavia-esta-iniciando-y':
    'Docker todavía está iniciando y no respondió a tiempo. Esperá a que Docker diga que está corriendo y volvé a revisar.',
  'runRequirementChecks.la-app-no-pudo-leer':
    'La app no pudo leer {what}. Reiniciá la app y probá de nuevo.',
  'runRequirementChecks.los-datos-del-motor-de': 'los datos del motor de contenedores',
  'runRequirementChecks.el-espacio-libre-del-disco':
    'el espacio libre del disco de datos de Docker',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes':
    'Hace falta al menos {minFreeDiskBytes} GB de espacio libre en el disco que usa Docker Desktop (detectamos {dataFree} GB). Liberá espacio en ese disco y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'runRequirementChecks.disco-de-datos-de-la-app':
    'Disco de {path} (los datos de la app): {dataFree} GB libres',
  'runRequirementChecks.disco-de-la-unidad':
    'Disco {unit} (volumen del espacio de trabajo): {gb} GB libres',
  'runRequirementChecks.datos-de-docker-en': 'Datos de Docker ({path}): {gb} GB libres',
  'runRequirementChecks.datos-de-docker-no-medidos':
    'Datos de Docker: no medidos (el motor los guarda dentro de su máquina virtual)',
  'runRequirementChecks.se-necesitan-para-preparar':
    'Se necesitan {requiredGb} GB para preparar {count} imágenes que faltan',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes-en':
    'Hace falta al menos {minFreeDiskBytes} GB de espacio libre en el disco donde está montado {path} (detectamos {dataFree} GB). Docker guarda imágenes y volúmenes en su propia carpeta de datos, que puede estar en otro disco: si {path} es una carpeta de tu equipo, montá una de un disco con espacio. Si no, liberá espacio en ese disco y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'runRequirementChecks.la-app-no-puede-llegar':
    'La app no puede llegar al servidor de la plataforma. Revisá tu conexión a internet (y la VPN o el proxy, si usás) y probá de nuevo.',
  'runnerService.no-se-puede-llegar-a': 'No se puede llegar a Docker.',
  'runnerService.docker-tardo-demasiado-en-responder': 'Docker tardó demasiado en responder.',
  'runnerService.la-politica-de-seguridad-rechazo': 'La política de seguridad rechazó el pedido.',
  'runnerService.un-recurso-de-la-sesion': 'Un recurso de la sesión todavía está en uso.',
  'runnerService.falta-una-imagen-un-contenedor':
    'Falta una imagen, un contenedor o una red necesarios.',
  'runnerService.la-imagen-no-coincide-con': 'La imagen no coincide con su digest fijado.',
  'runnerService.no-hay-espacio-libre-en-disco':
    'No hay espacio libre en disco. Liberá espacio y volvé a correr.',
  'runnerService.docker-respondio-algo-inesperado': 'Docker respondió algo inesperado.',
  'runnerService.la-pila-de-la-sesion': 'La pila de la sesión no es consistente.',
  'runnerService.un-servicio-declarado-de-la':
    'Un servicio declarado de la sesión no está disponible.',
  'runnerService.docker-informo-un-error': 'Docker informó un error.',
  'runnerService.el-componente-componentid-no-esta':
    'el componente "{componentId}" no está corriendo.',
  'runnerService.el-componente-componentid-no-llego':
    'el componente "{componentId}" no llegó a estar listo.',
  'runnerService.tpi-run-no-se-puede':
    '[tpi-run] no se puede verificar la disponibilidad: falta el puerto publicado o el verificador.\n',
  'runnerService.tpi-run-el-componente-esta': '[tpi-run] el componente está listo.\n',
  'runnerService.tpi-run-el-componente-no':
    '[tpi-run] el componente no estuvo listo en {timeoutSec} s.\n',
  'runnerService.tpi-run-no-se-pudo': '[tpi-run] no se pudo iniciar: {blocker}\n',
  'runnerService.tpi-run-no-se-pudo-2': '[tpi-run] no se pudo iniciar:{error}\n',
  'runnerService.la-sesion-se-esta-cerrando':
    'La sesión se está cerrando: no se aceptan corridas nuevas.',
  'runnerService.ya-hay-un-servidor-activo':
    'Ya hay un servidor activo para el alias "{serverAlias}"; cancelalo antes de iniciar otro.',
  'runnerService.como-maximo-maxconcurrent-corridas-pueden':
    'Como máximo {maxConcurrent} corridas pueden estar activas a la vez; esperá a que termine una.',
  'runnerService.el-componente-alias-depende-de':
    'El componente "{alias}" depende de "{missing}", que no está corriendo: iniciá ese primero.',
  'sessionErrors.los-codigos-de-vinculacion-vencen':
    'Los códigos de vinculación vencen a los 5 minutos, sirven una sola vez y un código nuevo reemplaza al anterior.',
  'sessionErrors.el-servicio-de-la-evaluacion':
    'El servicio de la evaluación no está disponible en la plataforma por ahora. No se perdió nada: probá de nuevo más tarde.',
  'sessionErrors.el-servidor-no-respondio-a':
    'El servidor no respondió a tiempo. Probá de nuevo en un momento. Puede que el código de vinculación ya se haya usado: si lo rechaza, pedí uno nuevo en la página del desafío.',
  'sessionErrors.no-hay-conexion-con-el':
    'No hay conexión con el servidor. Revisá tu conexión a internet y probá de nuevo. Si la conexión se cortó mientras conectaba, puede que el código de vinculación ya se haya usado: si lo rechaza, pedí uno nuevo en la página del desafío.',
  'sessionErrors.el-servidor-respondio-algo-que':
    'El servidor respondió algo que esta app no entiende, y puede que el código de vinculación ya se haya usado. Probá de nuevo; si el código se rechaza, pedí uno nuevo en la página del desafío y, si sigue pasando, actualizá la app.',
  'sessionErrors.este-codigo-de-vinculacion-ya':
    'Este código de vinculación ya no sirve. {guidance} Pedí un código nuevo en la página del desafío y escribilo acá abajo: no hace falta reiniciar la app.',
  'sessionErrors.el-servidor-no-acepto-el':
    'El servidor no aceptó el consentimiento. Revisá que la fecha y la hora de tu computadora sean correctas y probá de nuevo.',
  'sessionErrors.este-intento-ya-no-esta':
    'Este intento ya no está en curso: ya se entregó o se terminó el tiempo. Abrí la página del desafío para ver en qué estado quedó.',
  'sessionErrors.este-desafio-no-se-puede':
    'Este desafío no se puede iniciar con la app de evaluación. Abrí la página del desafío para ver los detalles.',
  'sessionErrors.este-intento-ya-tiene-una':
    'Este intento ya tiene una sesión activa: en otra computadora, o quedó de una conexión que se interrumpió antes de que esta app la recibiera. Desvinculá la otra computadora, o esperá a que termine la sesión interrumpida, y probá de nuevo.',
  'sessionErrors.demasiados-intentos-espera-un-momento':
    'Demasiados intentos. Esperá un momento y probá de nuevo.',
  'sessionErrors.demasiados-intentos-espera-retryaftersec-seg':
    'Demasiados intentos. Esperá {retryAfterSec} segundos y probá de nuevo.',
  'sessionErrors.esta-version-de-la-app':
    'Esta versión de la app ya no es compatible. Actualizala para continuar.',
  'sessionErrors.el-servicio-de-la-evaluacion-2':
    'El servicio de la evaluación no está disponible por el momento. Probá de nuevo en unos minutos.',
  'sessionErrors.el-servidor-rechazo-el-pedido':
    'El servidor rechazó el pedido de vinculación. Pedí un código nuevo en la página del desafío y probá de nuevo; si sigue pasando, actualizá la app.',
  'sessionErrors.el-servidor-tuvo-un-problema':
    'El servidor tuvo un problema (HTTP {status}). Probá de nuevo en unos minutos.',
  'sessionErrors.respuesta-inesperada-del-servidor-http':
    'Respuesta inesperada del servidor (HTTP {status}). Pedí un código nuevo en la página del desafío y probá de nuevo.',
  'sessionErrors.la-plataforma-no-esta-disponible':
    'La plataforma no está disponible por el momento. Probá de nuevo en unos minutos.',
  'sessionErrors.el-servidor-rechazo-el-pedido-2':
    'El servidor rechazó el pedido por ser demasiado grande. Si sigue pasando, actualizá la app o contactá a soporte.',
  'sessionErrors.la-plataforma-rechazo-el-pedido':
    'La plataforma rechazó el pedido de forma inesperada. Probá de nuevo en unos minutos; si sigue pasando, contactá a soporte.',
  'sessionErrors.se-cerro-tu-sesion-puede':
    'Se cerró tu sesión. Puede que la hayas reemplazado desde otro dispositivo o que la haya terminado un administrador del curso. Tu espacio de trabajo local está intacto. Abrí la página del desafío para empezar de nuevo.',
  'sessionErrors.este-intento-se-vinculo-de':
    'Este intento se vinculó de nuevo, desde esta u otra computadora, así que esta sesión se cerró. Tu espacio de trabajo local está intacto. Si no fuiste vos, abrí la página del desafío y pedí un código nuevo: al vincular acá se cierra la otra sesión.',
  'sessionErrors.un-administrador-del-curso-cerro':
    'Un administrador del curso cerró esta sesión. Tu espacio de trabajo local está intacto. Abrí la página del desafío para ver cómo seguir.',
  'sessionErrors.tu-sesion-vencio-tu-espacio':
    'Tu sesión venció. Tu espacio de trabajo local está intacto. Abrí la página del desafío para empezar de nuevo.',
  'sessionErrors.el-servidor-ya-no-reconoce':
    'El servidor ya no reconoce esta sesión. Tu espacio de trabajo local está intacto. Abrí la página del desafío para empezar de nuevo.',
  'sessionErrors.este-intento-ya-no-esta-2':
    'Este intento ya no está en curso. Abrí la página del desafío para ver en qué estado quedó.',
  'sessionErrors.ese-no-es-un-codigo':
    'Ese no es un código de vinculación válido. Tiene 8 letras y números, como 7KQ2-M9XP: copialo de la página del desafío.',
  'sessionErrors.se-ignoro-un-enlace-de':
    'Se ignoró un enlace de vinculación porque ya hay una sesión activa. Desvinculá esta computadora primero para vincular de nuevo.',
  'sessionErrors.se-ignoro-un-enlace-de-2':
    'Se ignoró un enlace de vinculación porque hay otra vinculación en curso.',
  'sessionErrors.se-ignoro-un-enlace-de-3':
    'Se ignoró un enlace de vinculación nuevo porque hay otra vinculación esperándote. Terminá o cancelá la actual y después abrí el enlace nuevo de nuevo.',
  'sessionErrors.se-ignoro-un-enlace-de-4':
    'Se ignoró un enlace de vinculación porque primero hay que actualizar esta versión de la app.',
  'sessionErrors.el-enlace-que-abrio-la':
    'El enlace que abrió la app no es un enlace de vinculación válido. Pedí un código nuevo en la página del desafío.',
  'setupImagesStep.modo-desarrollo-no-existe-una':
    'Modo desarrollo: no existe una imagen del stack entregado, así que corre el stack de ejemplo.',
  'setupOrchestrator.se-conservo-un-espacio-de':
    'Se conservó un espacio de trabajo anterior en esta computadora. Esta sesión abre uno nuevo.',
  'setupReportStep.version-de-desarrollo-el-digest':
    'Versión de desarrollo: el digest del editor en el informe del entorno es el id de una imagen construida localmente, no un digest de registro.',
  'setupRepositoryStep.el-espacio-de-trabajo-estaba':
    'El espacio de trabajo estaba vacío, así que se preparó el repositorio de nuevo. El trabajo que no subiste con push ya no está en esta computadora.',
  'setupView.no-pudimos-preparar-el-entorno':
    'No pudimos preparar el entorno. Revisá tu conexión a internet y probá de nuevo.',
  'setupView.la-plataforma-esta-ocupada-o':
    'La plataforma está ocupada o todavía no está lista. Esperá un momento y probá de nuevo.',
  'setupView.docker-dejo-de-responder-inicia':
    'Docker dejó de responder. Iniciá Docker y probá de nuevo.',
  'setupView.no-hay-suficiente-espacio-libre':
    'No hay suficiente espacio libre en disco. Liberá espacio en el disco donde Docker guarda sus datos y probá de nuevo. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema (por ejemplo, C: en Windows) hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'setupView.no-hay-suficiente-espacio-libre-en':
    'Faltan {requiredGb} GB para preparar el entorno: hay {freeGb} GB libres en {path}. Liberá espacio en ese disco y probá de nuevo. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio al disco del sistema (por ejemplo, C: en Windows) hasta compactar el disco virtual de Docker, y esta app no lo compacta.',
  'setupView.tu-sesion-termino-abri-la':
    'Tu sesión terminó. Abrí la evaluación en la web para empezarla de nuevo y vincular esta app.',
  'setupView.este-intento-ya-no-esta':
    'Este intento ya no está en curso, así que no se preparó el entorno.',
  'setupView.el-entorno-de-este-desafio':
    'El entorno de este desafío no está bien configurado. Consultá con tu docente.',
  'setupView.no-se-pudo-armar-el':
    'No se pudo armar el entorno en esta computadora. Reinstalá la app o contactá a soporte.',
  'setupView.tu-espacio-de-trabajo-tiene':
    'Tu espacio de trabajo tiene archivos que esta app no creó, así que se dejó como estaba. No se borró nada. Contactá a soporte.',
  'setupView.tu-repositorio-todavia-se-esta':
    'Tu repositorio todavía se está preparando y tardó más de lo esperado. Esperá un momento y probá de nuevo.',
  'setupView.no-pudimos-preparar-tu-repositorio':
    'No pudimos preparar tu repositorio. Volvé a la web y empezá de nuevo.',
  'setupView.el-motor-de-contenedores-de':
    'El motor de contenedores de esta computadora no es compatible: no ofrece el aislamiento de red que necesita esta app. Usá Docker Desktop, o Docker Engine en Linux, actualizalo a la última versión y probá de nuevo.',
  'setupView.la-descarga-de-las-imagenes':
    'La descarga de las imágenes está tardando demasiado. Probá de nuevo.',
  'submit.esta-sesion-no-conoce-su':
    'Esta sesión no conoce su intento, así que la app no puede entregar. Abrí el intento en la página del desafío y vinculalo de nuevo.',
  'submit.tu-sesion-termino-asi-que':
    'Tu sesión terminó, así que la app no puede entregar. Abrí el intento en la página del desafío para seguir.',
  'submit.todavia-no-hay-nada-para':
    'Todavía no hay nada para entregar: tu carpeta de trabajo está vacía. Cuando tenga tu trabajo, se podrá entregar.',
  'submit.tu-entrega-es-demasiado-grande':
    'Tu entrega es demasiado grande (más de 500 archivos o 5 MiB), así que no se entregó nada. Hay que eliminar los archivos generados o innecesarios (por ejemplo node_modules, bin, obj o target), o agregarlos al archivo .gitignore, y volver a entregar.',
  'submit.tu-entrega-es-demasiado-grande-carpetas':
    'Tu entrega es demasiado grande (más de 500 archivos o 5 MiB), así que no se entregó nada. Las carpetas más grandes que se incluirían son {folders}. Hay que eliminar los archivos generados o innecesarios, o agregarlos al archivo .gitignore, y volver a entregar.',
  'submit.la-app-no-pudo-guardar':
    'La app no pudo guardar tus cambios en un commit antes de entregar, así que no se entregó nada. Conviene revisar que la carpeta de trabajo no tenga un repositorio dañado ni archivos ilegibles y volver a intentarlo.',
  'submit.una-carpeta-dentro-de-tu':
    'Una carpeta dentro de tu trabajo es un repositorio de Git independiente (tiene su propia carpeta .git), y sus archivos no se incluirían en la entrega, así que no se entregó nada. Conviene eliminar la carpeta .git de esa subcarpeta, o mover sus archivos a la carpeta principal, y volver a entregar.',
  'submit.el-servidor-no-pudo-recibir':
    'El servidor no pudo recibir tu entrega por ahora. No se entregó nada; probá de nuevo.',
  'submit.el-servidor-no-pudo-comprobar':
    'El servidor no pudo comprobar que esta computadora es la vinculada al intento. No se entregó nada. Revisá que la fecha y la hora de la computadora sean correctas; si sigue igual, abrí el intento en la página del desafío y vinculalo de nuevo.',
  'submit.la-app-no-pudo-enviar':
    'La app no pudo enviar al servidor la evidencia de tu evaluación. Tu trabajo no se entregó; reconectate y probá de nuevo.',
  'submit.la-app-no-pudo-subir':
    'La app no pudo subir tu trabajo al repositorio de la evaluación. Tu trabajo no se entregó; revisá tu conexión y probá de nuevo.',
  'submit.la-app-no-pudo-confirmar':
    'La app no pudo confirmar si tu entrega se hizo. Podés volver a intentar sin problema: entregar dos veces nunca entrega dos veces.',
  'submit.el-servidor-respondio-algo-que':
    'El servidor respondió algo que la app no entiende. Puede que la entrega se haya hecho: revisá el intento en la página del desafío antes de volver a probar.',
  'submit.el-servidor-rechazo-la-entrega': 'El servidor rechazó la entrega. No se entregó nada.',
  'supervisionMessages.tus-archivos-estan-a-salvo':
    'Tus archivos están a salvo en el espacio de trabajo.',
  'supervisionMessages.usa-reiniciar-el-entorno-para':
    'Usá "Reiniciar el entorno" para probar de nuevo.',
  'supervisionMessages.el-proxy-de-red-del': 'El proxy de red del editor',
  'supervisionMessages.el-proxy-de-red-de': 'El proxy de red de las herramientas',
  'supervisionMessages.safe-inicia-docker-el-entorno':
    '{safe} Iniciá Docker; el entorno vuelve solo cuando responda.',
  'supervisionMessages.subject-sigue-deteniendose': '{subject} sigue deteniéndose',
  'supervisionMessages.safe-pausamos-los-reinicios-automaticos':
    '{safe} Pausamos los reinicios automáticos. {manual}',
  'tutorTutorErrors.hace-falta-una-sesion-de': 'Hace falta una sesión de evaluación activa.',
  'tutorTutorErrors.llegaste-al-limite-de-consultas':
    'Llegaste al límite de consultas al tutor. Prueba de nuevo cuando se habilite.',
  'tutorTutorErrors.el-tutor-no-respondio-a':
    'El tutor no respondió a tiempo. Puedes repetir esta pregunta.',
  'tutorTutorErrors.no-estamos-seguros-de-que':
    'No estamos seguros de que el tutor haya respondido. Repite la misma pregunta antes de enviar otra.',
  'tutorTutorErrors.el-tutor-no-esta-disponible': 'El tutor no está disponible por el momento.',
  'tutorTutorErrors.el-tutor-no-esta-disponible-2':
    'El tutor no está disponible para este intento.',
  'tutorTutorErrors.este-desafio-no-tiene-tutor': 'Este desafío no tiene tutor habilitado.',
  'tutorTutorErrors.el-tutor-devolvio-una-respuesta': 'El tutor devolvió una respuesta inválida.',
  'tutorTutorErrors.no-se-pudo-enviar-la': 'No se pudo enviar la pregunta.',
  'adaptersBackendConnectivity.no-se-puede-llegar-a': 'No se puede llegar a {apiGatewayUrl}',
  'adaptersLocalDataStore.identificador-de-instalacion': 'Identificador de instalación',
  'adaptersLocalDataStore.token-de-la-sesion': 'Token de la sesión',
  'adaptersLocalDataStore.registro-de-la-sesion': 'Registro de la sesión',
  'adaptersLocalDataStore.estado-de-la-preparacion-del': 'Estado de la preparación del entorno',
  'adaptersLocalDataStore.evidencia-de-la-evaluacion-pendiente':
    'Evidencia de la evaluación pendiente de envío',
  'adaptersSafeSecureStorage.el-almacenamiento-seguro-del-sistema':
    'El almacenamiento seguro del sistema operativo no está disponible, así que la sesión no se puede guardar de forma segura. ',
  'adaptersSafeSecureStorage.en-linux-instala-y-desbloquea':
    'En Linux, instalá y desbloqueá un llavero (libsecret o kwallet) y reiniciá la app.',
  'cleanupCommand.no-se-pudo-quitar': 'No se pudo quitar.',
  'ideController.no-se-puede-llegar-a':
    'No se puede llegar a Docker. Iniciá Docker y probá de nuevo.',
  'ideController.docker-tardo-demasiado-en-responder':
    'Docker tardó demasiado en responder. Probá de nuevo.',
  'ideController.la-politica-de-seguridad-rechazo':
    'La política de seguridad rechazó la operación.',
  'ideController.docker-no-tiene-redes-libres':
    'Docker se quedó sin redes libres. Eliminá redes sin uso (docker network prune) o configurá default-address-pools más chicos y probá de nuevo.',
  'ideController.un-recurso-de-la-sesion':
    'Un recurso de la sesión todavía está en uso. Probá de nuevo.',
  'ideController.el-contenedor-del-editor-ya':
    'El contenedor del editor ya no está corriendo. Usá "Reanudar" para iniciarlo de nuevo.',
  'ideController.no-se-pudo-preparar-el': 'No se pudo preparar el espacio de trabajo',
  'ideController.no-se-pudo-iniciar-el': 'No se pudo iniciar el editor',
  'ideController.no-se-pudo-detener-el': 'No se pudo detener el editor',
  'ideController.no-se-pudo-reanudar-el': 'No se pudo reanudar el editor',
  'ideController.no-se-pudieron-quitar-algunos':
    'No se pudieron quitar algunos recursos de la sesión ({names}).',
  'ideController.no-se-pudo-cerrar-la': 'No se pudo cerrar la sesión',
  'ideController.no-se-pudo-abrir-el': 'No se pudo abrir el editor',
  'repositoryProvider.version-de-desarrollo-el-repositorio':
    'Versión de desarrollo: el repositorio es de prueba (local), no el repositorio del desafío.',
  'sessionController.tu-sesion-anterior-ya-habia':
    'Tu sesión anterior ya había terminado, así que se borró. Escribí un código de vinculación nuevo de la página del desafío.',
  'sessionController.tu-intento-anterior-ya-fue':
    'Tu intento anterior ya fue entregado, así que se desvinculó. Escribí un código de vinculación nuevo de la página del desafío.',
  'startupGuard.la-app-no-pudo-iniciar':
    'La app no pudo iniciar ({code}). Cerrala y abrila de nuevo. Si vuelve a pasar, contactá a soporte e indicales este código.',
  'webConfig.abri-este-enlace-en-tu': 'Abrí este enlace en tu navegador para continuar: {url}',
  'frontendPreviewController.no-se-pudo-mostrar-la':
    'No se pudo mostrar la vista previa. Vuelve a iniciar el frontend desde la terminal.',
  'frontendPreviewController.el-frontend-se-detuvo-vuelve':
    'El frontend se detuvo. Vuelve a iniciarlo desde la terminal.',
  'frontendPreviewController.no-se-pudo-completar-el':
    'No se pudo completar el cierre de la vista previa. Cierra la sesión para liberar sus recursos.',
  'frontendPreviewController.no-se-pudo-liberar-la':
    'No se pudo liberar la vista previa. Cierra la sesión para liberar sus recursos.',
  'frontendPreviewController.no-se-pudo-mostrar-la-vista-de-component':
    'No se pudo mostrar la vista previa de {component}. Los demás componentes siguen disponibles.',
  'frontendPreviewController.no-se-pudo-cerrar-la-vista-de-component':
    'No se pudo completar el cierre de la vista previa de {component}. Cierra la sesión para liberar sus recursos.',
  'adaptersSqlEnvironment.no-hay-espacio-en-disco': 'No hay espacio en disco para la imagen.',
  'adaptersSqlEnvironment.no-hay-fuente-de-imagen': 'No hay fuente de imagen.',
  'adaptersSqlEnvironment.empezando': 'Empezando',
  'adaptersSqlEnvironment.descargando': 'Descargando',
  'adaptersSqlEnvironment.descargando-capas': 'Descargando capas ({done}/{total})',
  'adaptersSqlLocalRunner.la-consulta-tardo-mas-que':
    'La consulta tardó más que el plazo de la prueba.',
  'adaptersSqlLocalRunner.la-consulta-agoto-la-memoria':
    'La consulta agotó la memoria de la prueba.',
  'adaptersSqlLocalRunner.la-consulta-produjo-mas-salida':
    'La consulta produjo más salida que el límite de la prueba.',
  'adaptersDockerIdeProvider.el-entorno-de-la-evaluacion':
    'El entorno de la evaluación no está bien instalado. Reinstalá la app o contactá a soporte.',
  'requirements.unknown-version': 'una versión desconocida',
  'engineCompat.docker-engine-dentro-de-wsl-2': 'Docker Engine dentro de WSL 2',
  'engineCompat.un-motor-de-docker-remoto': 'un motor de Docker remoto',
  'engineCompat.rancher-desktop-modo-dockerd-colima':
    'Rancher Desktop (modo dockerd), Colima y Docker Engine dentro de WSL 2.',
  'engineCompat.label-no-compatible': '{label} (no compatible)',
  'engineCompat.label-compatible': '{label} (compatible)',
  'engineCompat.el-contexto-contextname': 'el contexto "{contextName}"',
  'engineCompat.tipo-de-sistema': 'Tipo de sistema: {osType}',
  'engineCompat.desconocido': 'desconocido',
  'engineCompat.contenedores-linux': 'Contenedores Linux',
  'requirements.gb-libres': '{gb} GB libres',
  'requirements.motor-version': 'Motor {version}',
  'runRequirementChecks.volumen-del-espacio-de-trabajo': 'volumen del espacio de trabajo',
  'runRequirementChecks.datos-de-docker': 'datos de Docker',
  'runRequirementChecks.el-estado-de-wsl-2': 'el estado de WSL 2',
  'runRequirementChecks.la-ram-instalada': 'la RAM instalada',
  'runRequirementChecks.el-espacio-libre-en-disco': 'el espacio libre en disco',
  'runRequirementChecks.label-gb-libres': '{label}: {gb} GB libres',
  'supervisionMessages.el-entorno-del-editor': 'El entorno del editor',
  'supervisionMessages.el-editor': 'El editor',
  'supervisionMessages.la-puerta-del-editor': 'La puerta del editor',
  'supervisionMessages.docker-no-responde': 'Docker no responde',
  'supervisionMessages.docker-se-detuvo': 'Docker se detuvo',
  'supervisionMessages.subject-se-detuvo': '{subject} se detuvo',
  'supervisionMessages.safe-lo-estamos-iniciando-de-nuevo': '{safe} Lo estamos iniciando de nuevo.',
  'tutorTutorErrors.escribe-una-pregunta-de-hasta':
    'Escribe una pregunta de hasta 2000 caracteres.',
  'tutorTutorErrors.la-seleccion-de-material-no':
    'La selección de material no es válida. Revísala y vuelve a enviar tu pregunta.',
  'tutorTutorErrors.vuelve-a-conectarte-antes-de':
    'Vuelve a conectarte antes de consultar al tutor.',
  'runnerService.tpi-run-serveralias-publicado-en':
    '[tpi-run] {serverAlias} publicado en 127.0.0.1:{port}\n',
  'adaptersBackendConnectivity.sin-respuesta-de': 'Sin respuesta de {apiGatewayUrl} en {seconds} s',
  'adaptersSqlEnvironment.construyendo-la-imagen':
    'Construyendo la imagen (paso {current} de {total})',
  'startupGuard.tpi-assessment-no-pudo-iniciar': 'TPI Assessment no pudo iniciar',
  'adaptersLocalDataStore.clave-del-dispositivo': 'Clave del dispositivo',
  'adaptersLocalDataStore.archivos-de-registro': 'Archivos de registro',
  'adaptersLocalDataStore.conversaciones-del-asistente':
    'Conversaciones guardadas del asistente de IA',
  'adaptersLocalDataStore.informes-de-fallos': 'Informes de fallos',
  'integratedEditorWindow.la-vista-previa-se-detuvo':
    'La vista previa se detuvo. Inicia nuevamente el frontend desde la terminal.',
  'integratedEditorWindow.no-se-pudo-cargar-la':
    'No se pudo cargar la vista previa. Vuelve a iniciar el frontend desde la terminal.',
  'mainIndex.guardar-diagnostico': 'Guardar diagnóstico',
  'mainIndex.archivo-zip': 'Archivo zip',
  'appMenu.file': 'Archivo',
  'appMenu.edit': 'Edición',
  'appMenu.view': 'Ver',
  'appMenu.window': 'Ventana',
  'appMenu.close': 'Cerrar',
  'appMenu.quit': 'Salir',
  'appMenu.undo': 'Deshacer',
  'appMenu.redo': 'Rehacer',
  'appMenu.cut': 'Cortar',
  'appMenu.copy': 'Copiar',
  'appMenu.paste': 'Pegar',
  'appMenu.delete': 'Eliminar',
  'appMenu.selectAll': 'Seleccionar todo',
  'appMenu.reload': 'Recargar',
  'appMenu.forceReload': 'Forzar recarga',
  'appMenu.devTools': 'Herramientas para desarrolladores',
  'appMenu.actualSize': 'Tamaño real',
  'appMenu.zoomIn': 'Acercar',
  'appMenu.zoomOut': 'Alejar',
  'appMenu.fullScreen': 'Pantalla completa',
  'appMenu.minimize': 'Minimizar',
  'appMenu.zoom': 'Zoom',
} as const;

export type CoreMessageKey = keyof typeof es;
