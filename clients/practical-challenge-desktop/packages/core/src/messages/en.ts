// Finished sentences that the core and the main process build for the student, in English.
import type { CoreMessageKey } from './es';

export const en: Readonly<Record<CoreMessageKey, string>> = {
  'containerChecks.la-app-no-puede-llegar':
    'The app cannot reach the X server of the display it received. On macOS install XQuartz, open XQuartz > Settings > Security and turn on "Allow connections from network clients", restart XQuartz, run "xhost +localhost" in a Terminal and run the docker command again.',
  'containerChecks.la-app-no-puede-llegar-2':
    'The app cannot reach the Windows display (WSLg). In PowerShell run "wsl --update" and then "wsl --shutdown", restart Docker Desktop and run the docker command again. WSLg needs Windows 10 21H2 or newer, or Windows 11, and the docker command must include the WSLg options (-e DISPLAY=:0 and the /run/desktop/mnt/host/wslg mounts).',
  'containerChecks.docker-desktop-tiene-que-usar':
    'Docker Desktop has to use Linux containers. Right-click the Docker icon in the taskbar, choose "Switch to Linux containers..." and check again.',
  'containerChecks.la-app-no-pudo-leer':
    'The app could not read the memory of the Docker engine. Restart Docker Desktop and try again.',
  'containerChecks.docker-tiene-memtotalbytes-gb-de':
    'Docker has {memTotalBytes} GB of memory and the app needs at least {minBytes} GB to start the assessment. Close the app and run the course page command again: it fits the WSL memory to your computer and restarts it with your confirmation. To do it by hand, put "memory={recommendedGb}GB" in the [wsl2] section of %UserProfile%\\.wslconfig, run "wsl --shutdown", restart Docker Desktop and try again.',
  'containerChecks.docker-tiene-memtotalbytes-gb-podes-seguir':
    'Docker has {memTotalBytes} GB of memory, less than the recommended {recommendedGb} GB. You can go on: the assessment works, but it may be slower. If it feels slow, close the programs you are not using (browsers with many tabs, other editors, games) and the Docker containers that are not part of the assessment to free memory.',
  'containerChecks.el-contenedor-de-la-app':
    'The app container needs a normal Docker network to reach the editor and the platform. Remove the "--network" option from the docker command (or run the command exactly as the course page shows it) and start it again.',
  'containerChecks.la-app-no-pudo-revisar':
    'The app could not check its data volume. Run the docker command again.',
  'containerChecks.la-app-necesita-un-volumen':
    'The app needs a Docker volume for its data; without it you lose your session when you close it. Add "-v tpi-desktop-data:/data" to the docker command and run it again.',
  'containerChecks.la-app-no-puede-escribir':
    'The app cannot write to its data volume. Remove the volume with "docker volume rm tpi-desktop-data" (you will have to link again) and run the docker command again.',
  'containerChecks.no-se-revisa-dentro-del':
    'It is not checked inside the container: Docker Desktop already runs it on WSL 2.',
  'containerChecks.la-clasificacion-del-motor-no':
    'The engine classification does not apply inside the container: it would describe the mounted Docker socket, not your engine.',
  'containerChecks.no-hace-falta-en-modo':
    'It is not needed in browser mode: the app is shown in your browser, not in a window.',
  'containerChecks.el-contenedor-no-ve-la':
    'The container does not see the memory of this computer; the memory of the Docker engine is checked instead.',
  'dataRemovalExecutor.se-conservo-porque-no-se':
    'It was kept because another volume of the same workspace could not be removed ({unit}).',
  'dataRemovalExecutor.no-se-confirmo-el-espacio': 'The workspace was not confirmed.',
  'dataRemovalInventory.no-se-pudo-leer-la': 'The list of local app data could not be read.',
  'dataRemovalInventory.docker-no-esta-corriendo-asi':
    'Docker is not running, so the containers, networks and workspaces were not listed.',
  'dataRemovalInventory.no-se-pudo-leer-docker':
    'Docker could not be read, so the containers, networks and workspaces were not listed.',
  'dataRemovalPolicy.este-espacio-de-trabajo-puede':
    'This workspace may hold work that was never pushed. Deleting it cannot be undone.',
  'dataRemovalPolicy.hay-una-sesion-de-evaluacion':
    'There is an active assessment session. First unlink this computer and then delete the app data.',
  'egressPolicy.la-direccion-del-backend-api':
    'The backend address (API_GATEWAY_URL) cannot be allowed from the editor: it has to be a host name, and a localhost address only works in development. The editor cannot reach the platform until this is fixed.',
  'egressProxy.ideDegraded':
    'Connections blocked by the IDE network proxy may no longer be reported: its log could not be followed.',
  'egressProxy.toolchainDegraded':
    'Connections blocked for toolchain runs may no longer be reported: the log of their network proxy could not be followed.',
  'engineCompat.un-motor-de-contenedores-no': 'an unrecognised container engine',
  'engineCompat.compatibles-docker-desktop-y-docker':
    'Supported: Docker Desktop and Docker Engine on Linux. Tolerated, without guarantee: ',
  'engineCompat.label-tolerado-sin-garantia-no':
    '{label} (tolerated, without guarantee: not one of the validated engines)',
  'engineCompat.el-motor-de-contenedores-tiene':
    'The container engine has {memTotalBytes} GB of memory and the assessment environment needs at least {minBytes} GB. ',
  'engineCompat.el-motor-de-contenedores-tiene-podes-seguir':
    'The container engine has {memTotalBytes} GB of memory, less than the recommended {recommendedGb} GB. You can go on: the assessment works, but it may be slower. If it feels slow, close the programs you are not using (browsers with many tabs, other editors, games) and the containers that are not part of the assessment to free memory.',
  'engineCompat.crea-o-edita-userprofile-wslconfig':
    'Create or edit "%UserProfile%\\.wslconfig" with the lines "[wsl2]", "memory={recommendedGb}GB" and "swap=2GB", run "wsl --shutdown" in a terminal and start the engine again.',
  'engineCompat.need-con-el-backend-wsl':
    '{need}With the WSL 2 backend: {wsl} With the Hyper-V backend: Docker Desktop > Settings > Resources > Memory.',
  'engineCompat.need-abri-docker-desktop-settings':
    '{need}Open Docker Desktop > Settings > Resources, raise Memory and choose Apply & restart.',
  'engineCompat.need-abri-rancher-desktop-preferences':
    '{need}Open Rancher Desktop > Preferences > Virtual Machine > Hardware, raise Memory and apply.',
  'engineCompat.need-ejecuta-colima-stop-y':
    '{need}Run "colima stop" and then "colima start --memory {recommendedGb}" (keep your other start options).',
  'engineCompat.need-este-motor-usa-la':
    '{need}This engine uses the memory of this computer: close other applications or use a computer with more RAM.',
  'engineCompat.docker-desktop-esta-usando-contenedores':
    'Docker Desktop is using Windows containers, but the assessment environment needs Linux containers. Right-click the Docker Desktop icon in the system tray, choose "Switch to Linux containers...", wait for it to restart and check again.',
  'engineCompat.el-motor-de-contenedores-informa':
    'The container engine reports the system type "{osType}", but the assessment environment needs Linux containers. Switch the engine to Linux containers (or use Docker Desktop with Linux containers) and check again.',
  'engineCompat.docker-rootless-no-es-compatible':
    'Rootless Docker is not supported: the assessment environment needs an engine with root permissions to isolate the editor from your computer. Use standard Docker Engine or Docker Desktop. {supported}',
  'engineCompat.este-motor-de-contenedores-no':
    'This container engine is not supported (we detected {detected}). The assessment environment is validated on specific engines and refuses to run with weaker isolation. {supported}',
  'engineCompat.no-se-revisa-hasta-que':
    'It is not checked until the engine uses Linux containers.',
  'pairingFlow.no-hay-ninguna-vinculacion-en': 'There is no linking in progress.',
  'pairingFlow.la-app-no-pudo-leer':
    'The app could not read the consent text or its secure storage. Restart the app and try again.',
  'pairingFlow.la-app-no-pudo-crear':
    'The app could not create the keys it needs for a secure session. Restart the app and try again.',
  'pairingFlow.algo-salio-mal-al-conectar':
    'Something went wrong while connecting. The linking code may have been used already. Ask for a new code on the challenge page and try again.',
  'pairingFlow.no-se-pudo-guardar-la':
    'The session could not be stored securely on this computer, so it was not started. Ask for a new code on the challenge page and try again.',
  'pairingFlow.no-se-pudo-guardar-la-keychain':
    'The session could not be stored securely on this computer, so it was not started. If the system asked for permission to use the keychain and you chose “Deny”, ask for a new code on the challenge page and choose “Always Allow” when prompted again.',
  'requirements.tu-usuario-no-puede-usar':
    'Your user cannot use Docker. Add it to the docker group with "sudo usermod -aG docker $USER" and then sign out and sign back in. Members of the docker group have access equivalent to root on this computer.',
  'requirements.tu-usuario-no-puede-usar-2':
    'Your user cannot use Docker Desktop. Ask an administrator to add it to the local group docker-users (in Computer Management, or with "net localgroup docker-users <your user> /add" in an administrator command prompt) and then sign out and sign back in. Members of the docker-users group have access equivalent to administrator on this computer.',
  'requirements.tu-usuario-no-puede-usar-3':
    'Your user cannot use Docker. Make sure Docker Desktop is running and that this user can use it, and try again.',
  'requirements.no-se-reviso-porque-este':
    'It was not checked because this user cannot use Docker.',
  'requirements.no-se-reviso-porque-docker': 'It was not checked because Docker is not running.',
  'requirements.hace-falta-al-menos-minrambytes':
    'At least {minRamBytes} GB of RAM are needed (we detected {totalRamBytes} GB). Close other applications or use a computer with more memory.',
  'requirements.hace-falta-al-menos-minfreediskbytes':
    'At least {minFreeDiskBytes} GB of free space are needed on the system disk (we detected {freeDiskBytes} GB). Free space on that disk and check again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'requirements.no-hay-espacio-para-preparar':
    'There is not enough free space to prepare the environment: {requiredGb} GB are needed and {freeGb} GB are free. Free space and check again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'requirements.no-hay-espacio-para-preparar-en':
    'There is not enough free space to prepare the environment: {requiredGb} GB are needed and {freeGb} GB are free on {path}. Free space on that disk and check again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'requirements.poco-espacio-libre':
    '{freeGb} GB are free. That is enough to prepare the environment, but at least {minFreeDiskBytes} GB are recommended. You can continue; if a download fails for lack of space, free some up. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'requirements.docker-no-esta-disponible-instala':
    'Docker is not available. Install or start Docker Desktop (or Docker Engine) and check again.',
  'requirements.hace-falta-docker-engine-mindockermajor':
    'Docker Engine {minDockerMajor} or newer is needed (we detected {version}). The assessment environment uses the network isolation features of recent engines so that the editor cannot reach your computer. Update Docker and check again.',
  'requirements.en-windows-hace-falta-wsl':
    'WSL 2 is needed on Windows. Turn it on with "wsl --install" and restart the computer.',
  'requirements.wsl-2-esta-instalado-pero':
    'WSL 2 is installed but its virtual machine cannot start. Run "wsl --shutdown" and restart Docker Desktop. If it stays the same, restart the PC, close the applications that use a lot of memory and confirm that virtualization is turned on in the BIOS.',
  'runRequirementChecks.docker-todavia-esta-iniciando': 'Docker is still starting.',
  'runRequirementChecks.docker-todavia-esta-iniciando-y':
    'Docker is still starting and did not answer in time. Wait until Docker says it is running and check again.',
  'runRequirementChecks.la-app-no-pudo-leer':
    'The app could not read {what}. Restart the app and try again.',
  'runRequirementChecks.los-datos-del-motor-de': 'the data of the container engine',
  'runRequirementChecks.el-espacio-libre-del-disco': 'the free space of the Docker data disk',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes':
    'At least {minFreeDiskBytes} GB of free space are needed on the disk Docker Desktop uses (we detected {dataFree} GB). Free space on that disk and check again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'runRequirementChecks.disco-de-datos-de-la-app':
    'Disk of {path} (the app data): {dataFree} GB free',
  'runRequirementChecks.disco-de-la-unidad': 'Drive {unit} (workspace volume): {gb} GB free',
  'runRequirementChecks.datos-de-docker-en': 'Docker data ({path}): {gb} GB free',
  'runRequirementChecks.datos-de-docker-no-medidos':
    'Docker data: not measured (the engine keeps it inside its virtual machine)',
  'runRequirementChecks.se-necesitan-para-preparar':
    '{requiredGb} GB are needed to prepare {count} missing images',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes-en':
    'At least {minFreeDiskBytes} GB of free space are needed on the disk where {path} is mounted (we detected {dataFree} GB). Docker keeps images and volumes in its own data folder, which can be on another disk: if {path} is a folder of your computer, mount one from a disk with room. Otherwise free space on that disk and check again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk until its virtual disk is compacted, and this app never compacts it.',
  'runRequirementChecks.la-app-no-puede-llegar':
    'The app cannot reach the platform server. Check your internet connection (and the VPN or proxy, if you use one) and try again.',
  'runnerService.no-se-puede-llegar-a': 'Docker cannot be reached.',
  'runnerService.docker-tardo-demasiado-en-responder': 'Docker took too long to answer.',
  'runnerService.la-politica-de-seguridad-rechazo': 'The security policy rejected the request.',
  'runnerService.un-recurso-de-la-sesion': 'A resource of the session is still in use.',
  'runnerService.falta-una-imagen-un-contenedor':
    'An image, container or network that is needed is missing.',
  'runnerService.la-imagen-no-coincide-con': 'The image does not match its pinned digest.',
  'runnerService.no-hay-espacio-libre-en-disco':
    'There is not enough free disk space. Free up space and run it again.',
  'runnerService.docker-respondio-algo-inesperado': 'Docker answered something unexpected.',
  'runnerService.la-pila-de-la-sesion': 'The stack of the session is not consistent.',
  'runnerService.un-servicio-declarado-de-la':
    'A declared service of the session is not available.',
  'runnerService.docker-informo-un-error': 'Docker reported an error.',
  'runnerService.el-componente-componentid-no-esta': 'component "{componentId}" is not running.',
  'runnerService.el-componente-componentid-no-llego':
    'component "{componentId}" did not become ready.',
  'runnerService.tpi-run-no-se-puede':
    '[tpi-run] availability cannot be checked: the published port or the checker is missing.\n',
  'runnerService.tpi-run-el-componente-esta': '[tpi-run] the component is ready.\n',
  'runnerService.tpi-run-el-componente-no':
    '[tpi-run] the component was not ready within {timeoutSec} s.\n',
  'runnerService.tpi-run-no-se-pudo': '[tpi-run] it could not be started: {blocker}\n',
  'runnerService.tpi-run-no-se-pudo-2': '[tpi-run] it could not be started:{error}\n',
  'runnerService.la-sesion-se-esta-cerrando': 'The session is closing: no new runs are accepted.',
  'runnerService.ya-hay-un-servidor-activo':
    'There is already an active server for the alias "{serverAlias}"; cancel it before starting another one.',
  'runnerService.como-maximo-maxconcurrent-corridas-pueden':
    'At most {maxConcurrent} runs can be active at once; wait for one to finish.',
  'runnerService.el-componente-alias-depende-de':
    'Component "{alias}" depends on "{missing}", which is not running: start that one first.',
  'sessionErrors.los-codigos-de-vinculacion-vencen':
    'Linking codes expire after 5 minutes, work only once and a new code replaces the previous one.',
  'sessionErrors.el-servicio-de-la-evaluacion':
    'The assessment service is not available on the platform for now. Nothing was lost: try again later.',
  'sessionErrors.el-servidor-no-respondio-a':
    'The server did not answer in time. Try again in a moment. The linking code may have been used already: if it is rejected, ask for a new one on the challenge page.',
  'sessionErrors.no-hay-conexion-con-el':
    'There is no connection to the server. Check your internet connection and try again. If the connection dropped while connecting, the linking code may have been used already: if it is rejected, ask for a new one on the challenge page.',
  'sessionErrors.el-servidor-respondio-algo-que':
    'The server answered something this app does not understand, and the linking code may have been used already. Try again; if the code is rejected, ask for a new one on the challenge page and, if it keeps happening, update the app.',
  'sessionErrors.este-codigo-de-vinculacion-ya':
    'This linking code no longer works. {guidance} Ask for a new code on the challenge page and type it below: there is no need to restart the app.',
  'sessionErrors.el-servidor-no-acepto-el':
    'The server did not accept the consent. Check that the date and time of your computer are correct and try again.',
  'sessionErrors.este-intento-ya-no-esta':
    'This attempt is no longer in progress: it was already submitted or the time ran out. Open the challenge page to see how it ended.',
  'sessionErrors.este-desafio-no-se-puede':
    'This challenge cannot be started with the assessment app. Open the challenge page to see the details.',
  'sessionErrors.este-intento-ya-tiene-una':
    'This attempt already has an active session: on another computer, or left over from a connection that was interrupted before this app received it. Unlink the other computer, or wait for the interrupted session to end, and try again.',
  'sessionErrors.demasiados-intentos-espera-un-momento':
    'Too many attempts. Wait a moment and try again.',
  'sessionErrors.demasiados-intentos-espera-retryaftersec-seg':
    'Too many attempts. Wait {retryAfterSec} seconds and try again.',
  'sessionErrors.esta-version-de-la-app':
    'This version of the app is no longer supported. Update it to continue.',
  'sessionErrors.el-servicio-de-la-evaluacion-2':
    'The assessment service is not available right now. Try again in a few minutes.',
  'sessionErrors.el-servidor-rechazo-el-pedido':
    'The server rejected the linking request. Ask for a new code on the challenge page and try again; if it keeps happening, update the app.',
  'sessionErrors.el-servidor-tuvo-un-problema':
    'The server had a problem (HTTP {status}). Try again in a few minutes.',
  'sessionErrors.respuesta-inesperada-del-servidor-http':
    'Unexpected answer from the server (HTTP {status}). Ask for a new code on the challenge page and try again.',
  'sessionErrors.la-plataforma-no-esta-disponible':
    'The platform is not available right now. Try again in a few minutes.',
  'sessionErrors.el-servidor-rechazo-el-pedido-2':
    'The server rejected the request because it was too large. If it keeps happening, update the app or contact support.',
  'sessionErrors.la-plataforma-rechazo-el-pedido':
    'The platform rejected the request unexpectedly. Try again in a few minutes; if it keeps happening, contact support.',
  'sessionErrors.se-cerro-tu-sesion-puede':
    'Your session was closed. You may have replaced it from another device, or a course administrator may have ended it. Your local workspace is intact. Open the challenge page to start again.',
  'sessionErrors.este-intento-se-vinculo-de':
    'This attempt was linked again, from this or another computer, so this session was closed. Your local workspace is intact. If it was not you, open the challenge page and ask for a new code: linking here closes the other session.',
  'sessionErrors.un-administrador-del-curso-cerro':
    'A course administrator closed this session. Your local workspace is intact. Open the challenge page to see how to go on.',
  'sessionErrors.tu-sesion-vencio-tu-espacio':
    'Your session expired. Your local workspace is intact. Open the challenge page to start again.',
  'sessionErrors.el-servidor-ya-no-reconoce':
    'The server no longer recognises this session. Your local workspace is intact. Open the challenge page to start again.',
  'sessionErrors.este-intento-ya-no-esta-2':
    'This attempt is no longer in progress. Open the challenge page to see how it ended.',
  'sessionErrors.ese-no-es-un-codigo':
    'That is not a valid linking code. It has 8 letters and numbers, like 7KQ2-M9XP: copy it from the challenge page.',
  'sessionErrors.se-ignoro-un-enlace-de':
    'A linking link was ignored because there is already an active session. Unlink this computer first to link again.',
  'sessionErrors.se-ignoro-un-enlace-de-2':
    'A linking link was ignored because another linking is in progress.',
  'sessionErrors.se-ignoro-un-enlace-de-3':
    'A new linking link was ignored because another linking is waiting for you. Finish or cancel the current one and then open the new link again.',
  'sessionErrors.se-ignoro-un-enlace-de-4':
    'A linking link was ignored because this version of the app has to be updated first.',
  'sessionErrors.el-enlace-que-abrio-la':
    'The link the app opened is not a valid linking link. Ask for a new code on the challenge page.',
  'setupImagesStep.modo-desarrollo-no-existe-una':
    'Development mode: there is no image for the delivered stack, so the example stack runs.',
  'setupOrchestrator.se-conservo-un-espacio-de':
    'A previous workspace was kept on this computer. This session opens a new one.',
  'setupReportStep.version-de-desarrollo-el-digest':
    'Development version: the editor digest in the environment report is the id of a locally built image, not a registry digest.',
  'setupRepositoryStep.el-espacio-de-trabajo-estaba':
    'The workspace was empty, so the repository was prepared again. Work you did not push is no longer on this computer.',
  'setupView.no-pudimos-preparar-el-entorno':
    'We could not prepare the environment. Check your internet connection and try again.',
  'setupView.la-plataforma-esta-ocupada-o':
    'The platform is busy or not ready yet. Wait a moment and try again.',
  'setupView.docker-dejo-de-responder-inicia':
    'Docker stopped responding. Start Docker and try again.',
  'setupView.no-hay-suficiente-espacio-libre':
    'There is not enough free disk space. Free space on the disk where Docker keeps its data and try again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk (for example, C: on Windows) until its virtual disk is compacted, and this app never compacts it.',
  'setupView.no-hay-suficiente-espacio-libre-en':
    '{requiredGb} GB are missing to prepare the environment: there are {freeGb} GB free on {path}. Free space on that disk and try again. If you use Docker Desktop, deleting images inside it does not give the space back to the system disk (for example, C: on Windows) until its virtual disk is compacted, and this app never compacts it.',
  'setupView.tu-sesion-termino-abri-la':
    'Your session ended. Open the assessment on the web to start it again and link this app.',
  'setupView.este-intento-ya-no-esta':
    'This attempt is no longer in progress, so the environment was not prepared.',
  'setupView.el-entorno-de-este-desafio':
    'The environment of this challenge is not configured correctly. Check with your teacher.',
  'setupView.no-se-pudo-armar-el':
    'The environment could not be built on this computer. Reinstall the app or contact support.',
  'setupView.tu-espacio-de-trabajo-tiene':
    'Your workspace has files that this app did not create, so it was left as it was. Nothing was deleted. Contact support.',
  'setupView.tu-repositorio-todavia-se-esta':
    'Your repository is still being prepared and it took longer than expected. Wait a moment and try again.',
  'setupView.no-pudimos-preparar-tu-repositorio':
    'We could not prepare your repository. Go back to the web and start again.',
  'setupView.el-motor-de-contenedores-de':
    'The container engine of this computer is not supported: it does not offer the network isolation this app needs. Use Docker Desktop, or Docker Engine on Linux, update it to the latest version and try again.',
  'setupView.la-descarga-de-las-imagenes':
    'The download of the images is taking too long. Try again.',
  'submit.esta-sesion-no-conoce-su':
    'This session does not know its attempt, so the app cannot submit. Open the attempt on the challenge page and link it again.',
  'submit.tu-sesion-termino-asi-que':
    'Your session ended, so the app cannot submit. Open the attempt on the challenge page to continue.',
  'submit.todavia-no-hay-nada-para':
    'There is nothing to submit yet: your work folder is empty. When it has your work, it can be submitted.',
  'submit.tu-entrega-es-demasiado-grande':
    'Your submission is too large (more than 500 files or 5 MiB), so nothing was submitted. Delete the generated or unneeded files (for example node_modules, bin, obj or target), or add them to the .gitignore file, and submit again.',
  'submit.tu-entrega-es-demasiado-grande-carpetas':
    'Your submission is too large (more than 500 files or 5 MiB), so nothing was submitted. The largest folders it would include are {folders}. Delete the generated or unneeded files, or add them to the .gitignore file, and submit again.',
  'submit.la-app-no-pudo-guardar':
    'The app could not save your changes in a commit before submitting, so nothing was submitted. Check that the work folder has no damaged repository or unreadable files and try again.',
  'submit.una-carpeta-dentro-de-tu':
    'A folder inside your work is an independent Git repository (it has its own .git folder), and its files would not be included in the submission, so nothing was submitted. Delete the .git folder of that subfolder, or move its files to the main folder, and submit again.',
  'submit.el-servidor-no-pudo-recibir':
    'The server could not receive your submission for now. Nothing was submitted; try again.',
  'submit.el-servidor-no-pudo-comprobar':
    'The server could not check that this computer is the one linked to the attempt. Nothing was submitted. Check that the date and time of the computer are correct; if it stays the same, open the attempt on the challenge page and link it again.',
  'submit.la-app-no-pudo-enviar':
    'The app could not send the evidence of your assessment to the server. Your work was not submitted; reconnect and try again.',
  'submit.la-app-no-pudo-subir':
    'The app could not upload your work to the assessment repository. Your work was not submitted; check your connection and try again.',
  'submit.la-app-no-pudo-confirmar':
    'The app could not confirm whether your submission went through. You can try again without a problem: submitting twice never submits twice.',
  'submit.el-servidor-respondio-algo-que':
    'The server answered something the app does not understand. The submission may have gone through: check the attempt on the challenge page before trying again.',
  'submit.el-servidor-rechazo-la-entrega':
    'The server rejected the submission. Nothing was submitted.',
  'supervisionMessages.tus-archivos-estan-a-salvo': 'Your files are safe in the workspace.',
  'supervisionMessages.usa-reiniciar-el-entorno-para':
    'Use "Restart the environment" to try again.',
  'supervisionMessages.el-proxy-de-red-del': 'The network proxy of the editor',
  'supervisionMessages.el-proxy-de-red-de': 'The network proxy of the tools',
  'supervisionMessages.safe-inicia-docker-el-entorno':
    '{safe} Start Docker; the environment comes back by itself when it answers.',
  'supervisionMessages.subject-sigue-deteniendose': '{subject} keeps stopping',
  'supervisionMessages.safe-pausamos-los-reinicios-automaticos':
    '{safe} We paused the automatic restarts. {manual}',
  'tutorTutorErrors.hace-falta-una-sesion-de': 'An active assessment session is needed.',
  'tutorTutorErrors.llegaste-al-limite-de-consultas':
    'You reached the limit of questions to the tutor. Try again when it is enabled.',
  'tutorTutorErrors.el-tutor-no-respondio-a':
    'The tutor did not answer in time. You can repeat this question.',
  'tutorTutorErrors.no-estamos-seguros-de-que':
    'We are not sure the tutor answered. Repeat the same question before sending another one.',
  'tutorTutorErrors.el-tutor-no-esta-disponible': 'The tutor is not available right now.',
  'tutorTutorErrors.el-tutor-no-esta-disponible-2': 'The tutor is not available for this attempt.',
  'tutorTutorErrors.este-desafio-no-tiene-tutor': 'This challenge has no tutor enabled.',
  'tutorTutorErrors.el-tutor-devolvio-una-respuesta': 'The tutor returned an invalid answer.',
  'tutorTutorErrors.no-se-pudo-enviar-la': 'The question could not be sent.',
  'adaptersBackendConnectivity.no-se-puede-llegar-a': '{apiGatewayUrl} cannot be reached',
  'adaptersLocalDataStore.identificador-de-instalacion': 'Installation identifier',
  'adaptersLocalDataStore.token-de-la-sesion': 'Session token',
  'adaptersLocalDataStore.registro-de-la-sesion': 'Session record',
  'adaptersLocalDataStore.estado-de-la-preparacion-del': 'State of the environment preparation',
  'adaptersLocalDataStore.evidencia-de-la-evaluacion-pendiente':
    'Assessment evidence waiting to be sent',
  'adaptersSafeSecureStorage.el-almacenamiento-seguro-del-sistema':
    'The secure storage of the operating system is not available, so the session cannot be stored securely. ',
  'adaptersSafeSecureStorage.en-linux-instala-y-desbloquea':
    'On Linux, install and unlock a keyring (libsecret or kwallet) and restart the app.',
  'cleanupCommand.no-se-pudo-quitar': 'It could not be removed.',
  'ideController.no-se-puede-llegar-a': 'Docker cannot be reached. Start Docker and try again.',
  'ideController.docker-tardo-demasiado-en-responder': 'Docker took too long to answer. Try again.',
  'ideController.la-politica-de-seguridad-rechazo': 'The security policy rejected the operation.',
  'ideController.docker-no-tiene-redes-libres':
    'Docker has no free networks left. Remove unused networks (docker network prune) or configure smaller default-address-pools, then try again.',
  'ideController.un-recurso-de-la-sesion': 'A resource of the session is still in use. Try again.',
  'ideController.el-contenedor-del-editor-ya':
    'The editor container is no longer running. Use "Resume" to start it again.',
  'ideController.no-se-pudo-preparar-el': 'The workspace could not be prepared',
  'ideController.no-se-pudo-iniciar-el': 'The editor could not be started',
  'ideController.no-se-pudo-detener-el': 'The editor could not be stopped',
  'ideController.no-se-pudo-reanudar-el': 'The editor could not be resumed',
  'ideController.no-se-pudieron-quitar-algunos':
    'Some resources of the session could not be removed ({names}).',
  'ideController.no-se-pudo-cerrar-la': 'The session could not be closed',
  'ideController.no-se-pudo-abrir-el': 'The editor could not be opened',
  'repositoryProvider.version-de-desarrollo-el-repositorio':
    'Development version: the repository is a test (local) one, not the repository of the challenge.',
  'sessionController.tu-sesion-anterior-ya-habia':
    'Your previous session had already ended, so it was deleted. Type a new linking code from the challenge page.',
  'sessionController.tu-intento-anterior-ya-fue':
    'Your previous attempt had already been submitted, so it was unlinked. Type a new linking code from the challenge page.',
  'startupGuard.la-app-no-pudo-iniciar':
    'The app could not start ({code}). Close it and open it again. If it happens again, contact support and give them this code.',
  'webConfig.abri-este-enlace-en-tu': 'Open this link in your browser to continue: {url}',
  'frontendPreviewController.no-se-pudo-mostrar-la':
    'The preview could not be shown. Start the frontend again from the terminal.',
  'frontendPreviewController.el-frontend-se-detuvo-vuelve':
    'The frontend stopped. Start it again from the terminal.',
  'frontendPreviewController.no-se-pudo-completar-el':
    'The closing of the preview could not be completed. Close the session to free its resources.',
  'frontendPreviewController.no-se-pudo-liberar-la':
    'The preview could not be released. Close the session to free its resources.',
  'frontendPreviewController.no-se-pudo-mostrar-la-vista-de-component':
    'The preview of {component} could not be shown. The other components are still available.',
  'frontendPreviewController.no-se-pudo-cerrar-la-vista-de-component':
    'The closing of the preview of {component} could not be completed. Close the session to free its resources.',
  'adaptersSqlEnvironment.no-hay-espacio-en-disco': 'There is no disk space for the image.',
  'adaptersSqlEnvironment.no-hay-fuente-de-imagen': 'There is no image source.',
  'adaptersSqlEnvironment.empezando': 'Starting',
  'adaptersSqlEnvironment.descargando': 'Downloading',
  'adaptersSqlEnvironment.descargando-capas': 'Downloading layers ({done}/{total})',
  'adaptersSqlLocalRunner.la-consulta-tardo-mas-que':
    'The query took longer than the time limit of the test.',
  'adaptersSqlLocalRunner.la-consulta-agoto-la-memoria':
    'The query used up the memory of the test.',
  'adaptersSqlLocalRunner.la-consulta-produjo-mas-salida':
    'The query produced more output than the limit of the test.',
  'adaptersDockerIdeProvider.el-entorno-de-la-evaluacion':
    'The assessment environment is not installed correctly. Reinstall the app or contact support.',
  'requirements.unknown-version': 'an unknown version',
  'engineCompat.docker-engine-dentro-de-wsl-2': 'Docker Engine inside WSL 2',
  'engineCompat.un-motor-de-docker-remoto': 'a remote Docker engine',
  'engineCompat.rancher-desktop-modo-dockerd-colima':
    'Rancher Desktop (dockerd mode), Colima and Docker Engine inside WSL 2.',
  'engineCompat.label-no-compatible': '{label} (not supported)',
  'engineCompat.label-compatible': '{label} (supported)',
  'engineCompat.el-contexto-contextname': 'the context "{contextName}"',
  'engineCompat.tipo-de-sistema': 'System type: {osType}',
  'engineCompat.desconocido': 'unknown',
  'engineCompat.contenedores-linux': 'Linux containers',
  'requirements.gb-libres': '{gb} GB free',
  'requirements.motor-version': 'Engine {version}',
  'runRequirementChecks.volumen-del-espacio-de-trabajo': 'workspace volume',
  'runRequirementChecks.datos-de-docker': 'Docker data',
  'runRequirementChecks.el-estado-de-wsl-2': 'the state of WSL 2',
  'runRequirementChecks.la-ram-instalada': 'the installed RAM',
  'runRequirementChecks.el-espacio-libre-en-disco': 'the free disk space',
  'runRequirementChecks.label-gb-libres': '{label}: {gb} GB free',
  'supervisionMessages.el-entorno-del-editor': 'The editor environment',
  'supervisionMessages.el-editor': 'The editor',
  'supervisionMessages.la-puerta-del-editor': 'The editor gate',
  'supervisionMessages.docker-no-responde': 'Docker is not responding',
  'supervisionMessages.docker-se-detuvo': 'Docker stopped',
  'supervisionMessages.subject-se-detuvo': '{subject} stopped',
  'supervisionMessages.safe-lo-estamos-iniciando-de-nuevo': '{safe} We are starting it again.',
  'tutorTutorErrors.escribe-una-pregunta-de-hasta': 'Write a question of up to 2000 characters.',
  'tutorTutorErrors.la-seleccion-de-material-no':
    'The material selection is not valid. Review it and send your question again.',
  'tutorTutorErrors.vuelve-a-conectarte-antes-de': 'Reconnect before asking the tutor.',
  'runnerService.tpi-run-serveralias-publicado-en':
    '[tpi-run] {serverAlias} published at 127.0.0.1:{port}\n',
  'adaptersBackendConnectivity.sin-respuesta-de':
    'No answer from {apiGatewayUrl} within {seconds} s',
  'adaptersSqlEnvironment.construyendo-la-imagen': 'Building the image (step {current} of {total})',
  'startupGuard.tpi-assessment-no-pudo-iniciar': 'TPI Assessment could not start',
  'adaptersLocalDataStore.clave-del-dispositivo': 'Device key',
  'adaptersLocalDataStore.archivos-de-registro': 'Log files',
  'adaptersLocalDataStore.conversaciones-del-asistente': 'Saved AI assistant chats',
  'adaptersLocalDataStore.informes-de-fallos': 'Crash reports',
  'integratedEditorWindow.la-vista-previa-se-detuvo':
    'The preview stopped. Start the frontend again from the terminal.',
  'integratedEditorWindow.no-se-pudo-cargar-la':
    'The preview could not be loaded. Start the frontend again from the terminal.',
  'mainIndex.guardar-diagnostico': 'Save diagnostics',
  'mainIndex.archivo-zip': 'Zip file',
  'appMenu.file': 'File',
  'appMenu.edit': 'Edit',
  'appMenu.view': 'View',
  'appMenu.window': 'Window',
  'appMenu.close': 'Close',
  'appMenu.quit': 'Exit',
  'appMenu.undo': 'Undo',
  'appMenu.redo': 'Redo',
  'appMenu.cut': 'Cut',
  'appMenu.copy': 'Copy',
  'appMenu.paste': 'Paste',
  'appMenu.delete': 'Delete',
  'appMenu.selectAll': 'Select All',
  'appMenu.reload': 'Reload',
  'appMenu.forceReload': 'Force Reload',
  'appMenu.devTools': 'Toggle Developer Tools',
  'appMenu.actualSize': 'Actual Size',
  'appMenu.zoomIn': 'Zoom In',
  'appMenu.zoomOut': 'Zoom Out',
  'appMenu.fullScreen': 'Toggle Full Screen',
  'appMenu.minimize': 'Minimize',
  'appMenu.zoom': 'Zoom',
};
