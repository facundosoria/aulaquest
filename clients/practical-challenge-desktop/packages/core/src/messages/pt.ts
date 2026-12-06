// Finished sentences that the core and the main process build for the student, in Portuguese.
import type { CoreMessageKey } from './es';

export const pt: Readonly<Record<CoreMessageKey, string>> = {
  'containerChecks.la-app-no-puede-llegar':
    'O app não consegue chegar ao servidor X da tela que recebeu. No macOS, instale o XQuartz, abra XQuartz > Settings > Security e ative "Allow connections from network clients", reinicie o XQuartz, execute "xhost +localhost" em um Terminal e execute o comando docker de novo.',
  'containerChecks.la-app-no-puede-llegar-2':
    'O app não consegue chegar à tela do Windows (WSLg). No PowerShell, execute "wsl --update" e depois "wsl --shutdown", reinicie o Docker Desktop e execute o comando docker de novo. O WSLg precisa do Windows 10 21H2 ou mais novo, ou do Windows 11, e o comando docker deve incluir as opções do WSLg (-e DISPLAY=:0 e as montagens /run/desktop/mnt/host/wslg).',
  'containerChecks.docker-desktop-tiene-que-usar':
    'O Docker Desktop precisa usar contêineres Linux. Clique com o botão direito no ícone do Docker na barra de tarefas, escolha "Switch to Linux containers..." e verifique de novo.',
  'containerChecks.la-app-no-pudo-leer':
    'O app não conseguiu ler a memória do motor do Docker. Reinicie o Docker Desktop e tente de novo.',
  'containerChecks.docker-tiene-memtotalbytes-gb-de':
    'O Docker tem {memTotalBytes} GB de memória e o app precisa de pelo menos {minBytes} GB para iniciar a avaliação. Feche o app e execute de novo o comando da página do curso: ele ajusta a memória do WSL ao seu computador e o reinicia com a sua confirmação. Para fazer à mão, coloque "memory={recommendedGb}GB" na seção [wsl2] de %UserProfile%\\.wslconfig, execute "wsl --shutdown", reinicie o Docker Desktop e tente de novo.',
  'containerChecks.docker-tiene-memtotalbytes-gb-podes-seguir':
    'O Docker tem {memTotalBytes} GB de memória, menos que os {recommendedGb} GB recomendados. Você pode seguir: a avaliação funciona, mas pode ficar mais lenta. Se notar lentidão, feche os programas que não estiver usando (navegadores com muitas abas, outros editores, jogos) e os contêineres do Docker que não sejam da avaliação para liberar memória.',
  'containerChecks.el-contenedor-de-la-app':
    'O contêiner do app precisa de uma rede normal do Docker para chegar ao editor e à plataforma. Remova a opção "--network" do comando docker (ou execute o comando exatamente como a página do curso o mostra) e inicie-o de novo.',
  'containerChecks.la-app-no-pudo-revisar':
    'O app não conseguiu verificar o seu volume de dados. Execute o comando docker de novo.',
  'containerChecks.la-app-necesita-un-volumen':
    'O app precisa de um volume do Docker para os seus dados; sem ele, você perde a sua sessão ao fechá-lo. Adicione "-v tpi-desktop-data:/data" ao comando docker e execute-o de novo.',
  'containerChecks.la-app-no-puede-escribir':
    'O app não consegue escrever no seu volume de dados. Remova o volume com "docker volume rm tpi-desktop-data" (você terá de vincular de novo) e execute o comando docker de novo.',
  'containerChecks.no-se-revisa-dentro-del':
    'Não é verificado dentro do contêiner: o Docker Desktop já o executa sobre o WSL 2.',
  'containerChecks.la-clasificacion-del-motor-no':
    'A classificação do motor não se aplica dentro do contêiner: ela descreveria o socket do Docker montado, não o seu motor.',
  'containerChecks.no-hace-falta-en-modo':
    'Não é necessário no modo navegador: o app é exibido no seu navegador, não em uma janela.',
  'containerChecks.el-contenedor-no-ve-la':
    'O contêiner não enxerga a memória deste computador; em vez disso, é verificada a memória do motor do Docker.',
  'dataRemovalExecutor.se-conservo-porque-no-se':
    'Foi mantido porque não foi possível remover outro volume do mesmo espaço de trabalho ({unit}).',
  'dataRemovalExecutor.no-se-confirmo-el-espacio': 'O espaço de trabalho não foi confirmado.',
  'dataRemovalInventory.no-se-pudo-leer-la': 'Não foi possível ler a lista de dados locais do app.',
  'dataRemovalInventory.docker-no-esta-corriendo-asi':
    'O Docker não está em execução, então os contêineres, as redes e os espaços de trabalho não foram listados.',
  'dataRemovalInventory.no-se-pudo-leer-docker':
    'Não foi possível ler o Docker, então os contêineres, as redes e os espaços de trabalho não foram listados.',
  'dataRemovalPolicy.este-espacio-de-trabajo-puede':
    'Este espaço de trabalho pode ter trabalho que nunca foi enviado com push. Apagá-lo não pode ser desfeito.',
  'dataRemovalPolicy.hay-una-sesion-de-evaluacion':
    'Há uma sessão de avaliação ativa. Primeiro desvincule este computador e depois apague os dados do app.',
  'egressPolicy.la-direccion-del-backend-api':
    'O endereço do backend (API_GATEWAY_URL) não pode ser permitido a partir do editor: precisa ser um nome de host, e um endereço localhost só funciona em desenvolvimento. O editor não consegue chegar à plataforma até que isso seja corrigido.',
  'egressProxy.ideDegraded':
    'As conexões bloqueadas pelo proxy de rede do editor podem deixar de ser informadas: não foi possível seguir o registro.',
  'egressProxy.toolchainDegraded':
    'As conexões bloqueadas para as execuções de ferramentas podem deixar de ser informadas: não foi possível seguir o registro do proxy de rede.',
  'engineCompat.un-motor-de-contenedores-no': 'um motor de contêineres não reconhecido',
  'engineCompat.compatibles-docker-desktop-y-docker':
    'Compatíveis: Docker Desktop e Docker Engine no Linux. Tolerados, sem garantia: ',
  'engineCompat.label-tolerado-sin-garantia-no':
    '{label} (tolerado, sem garantia: não faz parte dos motores validados)',
  'engineCompat.el-motor-de-contenedores-tiene':
    'O motor de contêineres tem {memTotalBytes} GB de memória e o ambiente da avaliação precisa de pelo menos {minBytes} GB. ',
  'engineCompat.el-motor-de-contenedores-tiene-podes-seguir':
    'O motor de contêineres tem {memTotalBytes} GB de memória, menos que os {recommendedGb} GB recomendados. Você pode seguir: a avaliação funciona, mas pode ficar mais lenta. Se notar lentidão, feche os programas que não estiver usando (navegadores com muitas abas, outros editores, jogos) e os contêineres que não sejam da avaliação para liberar memória.',
  'engineCompat.crea-o-edita-userprofile-wslconfig':
    'Crie ou edite "%UserProfile%\\.wslconfig" com as linhas "[wsl2]", "memory={recommendedGb}GB" e "swap=2GB", execute "wsl --shutdown" em um terminal e inicie o motor de novo.',
  'engineCompat.need-con-el-backend-wsl':
    '{need}Com o backend WSL 2: {wsl} Com o backend Hyper-V: Docker Desktop > Settings > Resources > Memory.',
  'engineCompat.need-abri-docker-desktop-settings':
    '{need}Abra o Docker Desktop > Settings > Resources, aumente Memory e escolha Apply & restart.',
  'engineCompat.need-abri-rancher-desktop-preferences':
    '{need}Abra o Rancher Desktop > Preferences > Virtual Machine > Hardware, aumente Memory e aplique.',
  'engineCompat.need-ejecuta-colima-stop-y':
    '{need}Execute "colima stop" e depois "colima start --memory {recommendedGb}" (mantenha as suas outras opções de inicialização).',
  'engineCompat.need-este-motor-usa-la':
    '{need}Este motor usa a memória deste computador: feche outros aplicativos ou use um computador com mais RAM.',
  'engineCompat.docker-desktop-esta-usando-contenedores':
    'O Docker Desktop está usando contêineres Windows, mas o ambiente da avaliação precisa de contêineres Linux. Clique com o botão direito no ícone do Docker Desktop na bandeja do sistema, escolha "Switch to Linux containers...", espere ele reiniciar e verifique de novo.',
  'engineCompat.el-motor-de-contenedores-informa':
    'O motor de contêineres informa o tipo de sistema "{osType}", mas o ambiente da avaliação precisa de contêineres Linux. Mude o motor para contêineres Linux (ou use o Docker Desktop com contêineres Linux) e verifique de novo.',
  'engineCompat.docker-rootless-no-es-compatible':
    'O Docker rootless não é compatível: o ambiente da avaliação precisa de um motor com permissões de root para isolar o editor do seu computador. Use o Docker Engine padrão ou o Docker Desktop. {supported}',
  'engineCompat.este-motor-de-contenedores-no':
    'Este motor de contêineres não é compatível (detectamos {detected}). O ambiente da avaliação é validado em motores específicos e se recusa a rodar com um isolamento mais fraco. {supported}',
  'engineCompat.no-se-revisa-hasta-que': 'Não é verificado até que o motor use contêineres Linux.',
  'pairingFlow.no-hay-ninguna-vinculacion-en': 'Não há nenhuma vinculação em andamento.',
  'pairingFlow.la-app-no-pudo-leer':
    'O app não conseguiu ler o texto do consentimento nem o seu armazenamento seguro. Reinicie o app e tente de novo.',
  'pairingFlow.la-app-no-pudo-crear':
    'O app não conseguiu criar as chaves de que precisa para uma sessão segura. Reinicie o app e tente de novo.',
  'pairingFlow.algo-salio-mal-al-conectar':
    'Algo deu errado ao conectar. Talvez o código de vinculação já tenha sido usado. Peça um código novo na página do desafio e tente de novo.',
  'pairingFlow.no-se-pudo-guardar-la':
    'Não foi possível guardar a sessão de forma segura neste computador, então ela não foi iniciada. Peça um código novo na página do desafio e tente de novo.',
  'pairingFlow.no-se-pudo-guardar-la-keychain':
    'Não foi possível guardar a sessão de forma segura neste computador, então ela não foi iniciada. Se o sistema pediu permissão para usar as Chaves e você escolheu “Negar”, peça um código novo na página do desafio e escolha “Permitir Sempre” quando perguntar novamente.',
  'requirements.tu-usuario-no-puede-usar':
    'O seu usuário não pode usar o Docker. Adicione-o ao grupo docker com "sudo usermod -aG docker $USER" e depois saia da sessão e entre de novo. Os membros do grupo docker têm acesso equivalente ao root neste computador.',
  'requirements.tu-usuario-no-puede-usar-2':
    'O seu usuário não pode usar o Docker Desktop. Peça a um administrador que o adicione ao grupo local docker-users (em Gerenciamento do Computador, ou com "net localgroup docker-users <seu usuário> /add" em um prompt de comando de administrador) e depois saia da sessão e entre de novo. Os membros do grupo docker-users têm acesso equivalente ao de administrador neste computador.',
  'requirements.tu-usuario-no-puede-usar-3':
    'O seu usuário não pode usar o Docker. Confira se o Docker Desktop está em execução e se este usuário pode usá-lo, e tente de novo.',
  'requirements.no-se-reviso-porque-este':
    'Não foi verificado porque este usuário não pode usar o Docker.',
  'requirements.no-se-reviso-porque-docker':
    'Não foi verificado porque o Docker não está em execução.',
  'requirements.hace-falta-al-menos-minrambytes':
    'São necessários pelo menos {minRamBytes} GB de RAM (detectamos {totalRamBytes} GB). Feche outros aplicativos ou use um computador com mais memória.',
  'requirements.hace-falta-al-menos-minfreediskbytes':
    'São necessários pelo menos {minFreeDiskBytes} GB de espaço livre no disco do sistema (detectamos {freeDiskBytes} GB). Libere espaço nesse disco e verifique de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'requirements.no-hay-espacio-para-preparar':
    'Não há espaço livre suficiente para preparar o ambiente: são necessários {requiredGb} GB e há {freeGb} GB livres. Libere espaço e verifique de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'requirements.no-hay-espacio-para-preparar-en':
    'Não há espaço livre suficiente para preparar o ambiente: são necessários {requiredGb} GB e há {freeGb} GB livres em {path}. Libere espaço nesse disco e verifique de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'requirements.poco-espacio-libre':
    'Restam {freeGb} GB livres. Isso basta para preparar o ambiente, mas recomendam-se pelo menos {minFreeDiskBytes} GB. Você pode continuar; se uma transferência falhar por falta de espaço, libere espaço. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'requirements.docker-no-esta-disponible-instala':
    'O Docker não está disponível. Instale ou inicie o Docker Desktop (ou o Docker Engine) e verifique de novo.',
  'requirements.hace-falta-docker-engine-mindockermajor':
    'É necessário o Docker Engine {minDockerMajor} ou mais novo (detectamos {version}). O ambiente da avaliação usa recursos de isolamento de rede dos motores recentes para que o editor não consiga chegar ao seu computador. Atualize o Docker e verifique de novo.',
  'requirements.en-windows-hace-falta-wsl':
    'No Windows é necessário o WSL 2. Ative-o com "wsl --install" e reinicie o computador.',
  'requirements.wsl-2-esta-instalado-pero':
    'O WSL 2 está instalado, mas a sua máquina virtual não consegue iniciar. Execute "wsl --shutdown" e reinicie o Docker Desktop. Se continuar igual, reinicie o PC, feche os aplicativos que usam muita memória e confirme que a virtualização está ativada na BIOS.',
  'runRequirementChecks.docker-todavia-esta-iniciando': 'O Docker ainda está iniciando.',
  'runRequirementChecks.docker-todavia-esta-iniciando-y':
    'O Docker ainda está iniciando e não respondeu a tempo. Espere o Docker dizer que está em execução e verifique de novo.',
  'runRequirementChecks.la-app-no-pudo-leer':
    'O app não conseguiu ler {what}. Reinicie o app e tente de novo.',
  'runRequirementChecks.los-datos-del-motor-de': 'os dados do motor de contêineres',
  'runRequirementChecks.el-espacio-libre-del-disco': 'o espaço livre do disco de dados do Docker',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes':
    'São necessários pelo menos {minFreeDiskBytes} GB de espaço livre no disco que o Docker Desktop usa (detectamos {dataFree} GB). Libere espaço nesse disco e verifique de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'runRequirementChecks.disco-de-datos-de-la-app':
    'Disco de {path} (os dados do app): {dataFree} GB livres',
  'runRequirementChecks.disco-de-la-unidad':
    'Disco {unit} (volume do espaço de trabalho): {gb} GB livres',
  'runRequirementChecks.datos-de-docker-en': 'Dados do Docker ({path}): {gb} GB livres',
  'runRequirementChecks.datos-de-docker-no-medidos':
    'Dados do Docker: não medidos (o motor os guarda dentro da sua máquina virtual)',
  'runRequirementChecks.se-necesitan-para-preparar':
    'São necessários {requiredGb} GB para preparar {count} imagens que faltam',
  'runRequirementChecks.hace-falta-al-menos-minfreediskbytes-en':
    'São necessários pelo menos {minFreeDiskBytes} GB de espaço livre no disco onde {path} está montado (detectamos {dataFree} GB). O Docker guarda imagens e volumes na sua própria pasta de dados, que pode estar em outro disco: se {path} é uma pasta do seu computador, monte uma de um disco com espaço. Caso contrário, libere espaço nesse disco e verifique de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema até compactar o disco virtual do Docker, e este app não o compacta.',
  'runRequirementChecks.la-app-no-puede-llegar':
    'O app não consegue chegar ao servidor da plataforma. Confira a sua conexão com a internet (e a VPN ou o proxy, se você usar) e tente de novo.',
  'runnerService.no-se-puede-llegar-a': 'Não é possível chegar ao Docker.',
  'runnerService.docker-tardo-demasiado-en-responder': 'O Docker demorou demais para responder.',
  'runnerService.la-politica-de-seguridad-rechazo': 'A política de segurança rejeitou o pedido.',
  'runnerService.un-recurso-de-la-sesion': 'Um recurso da sessão ainda está em uso.',
  'runnerService.falta-una-imagen-un-contenedor':
    'Falta uma imagem, um contêiner ou uma rede necessários.',
  'runnerService.la-imagen-no-coincide-con': 'A imagem não coincide com o seu digest fixado.',
  'runnerService.no-hay-espacio-libre-en-disco':
    'Não há espaço livre em disco. Libere espaço e execute novamente.',
  'runnerService.docker-respondio-algo-inesperado': 'O Docker respondeu algo inesperado.',
  'runnerService.la-pila-de-la-sesion': 'A pilha da sessão não é consistente.',
  'runnerService.un-servicio-declarado-de-la':
    'Um serviço declarado da sessão não está disponível.',
  'runnerService.docker-informo-un-error': 'O Docker informou um erro.',
  'runnerService.el-componente-componentid-no-esta':
    'o componente "{componentId}" não está em execução.',
  'runnerService.el-componente-componentid-no-llego':
    'o componente "{componentId}" não chegou a ficar pronto.',
  'runnerService.tpi-run-no-se-puede':
    '[tpi-run] não é possível verificar a disponibilidade: falta a porta publicada ou o verificador.\n',
  'runnerService.tpi-run-el-componente-esta': '[tpi-run] o componente está pronto.\n',
  'runnerService.tpi-run-el-componente-no':
    '[tpi-run] o componente não ficou pronto em {timeoutSec} s.\n',
  'runnerService.tpi-run-no-se-pudo': '[tpi-run] não foi possível iniciar: {blocker}\n',
  'runnerService.tpi-run-no-se-pudo-2': '[tpi-run] não foi possível iniciar:{error}\n',
  'runnerService.la-sesion-se-esta-cerrando':
    'A sessão está sendo encerrada: não são aceitas novas execuções.',
  'runnerService.ya-hay-un-servidor-activo':
    'Já há um servidor ativo para o alias "{serverAlias}"; cancele-o antes de iniciar outro.',
  'runnerService.como-maximo-maxconcurrent-corridas-pueden':
    'No máximo {maxConcurrent} execuções podem estar ativas ao mesmo tempo; espere uma terminar.',
  'runnerService.el-componente-alias-depende-de':
    'O componente "{alias}" depende de "{missing}", que não está em execução: inicie esse primeiro.',
  'sessionErrors.los-codigos-de-vinculacion-vencen':
    'Os códigos de vinculação vencem em 5 minutos, valem uma só vez e um código novo substitui o anterior.',
  'sessionErrors.el-servicio-de-la-evaluacion':
    'O serviço da avaliação não está disponível na plataforma por enquanto. Nada foi perdido: tente de novo mais tarde.',
  'sessionErrors.el-servidor-no-respondio-a':
    'O servidor não respondeu a tempo. Tente de novo em instantes. Talvez o código de vinculação já tenha sido usado: se ele for rejeitado, peça um novo na página do desafio.',
  'sessionErrors.no-hay-conexion-con-el':
    'Não há conexão com o servidor. Confira a sua conexão com a internet e tente de novo. Se a conexão caiu enquanto conectava, talvez o código de vinculação já tenha sido usado: se ele for rejeitado, peça um novo na página do desafio.',
  'sessionErrors.el-servidor-respondio-algo-que':
    'O servidor respondeu algo que este app não entende, e talvez o código de vinculação já tenha sido usado. Tente de novo; se o código for rejeitado, peça um novo na página do desafio e, se continuar acontecendo, atualize o app.',
  'sessionErrors.este-codigo-de-vinculacion-ya':
    'Este código de vinculação não vale mais. {guidance} Peça um código novo na página do desafio e digite-o abaixo: não é preciso reiniciar o app.',
  'sessionErrors.el-servidor-no-acepto-el':
    'O servidor não aceitou o consentimento. Confira se a data e a hora do seu computador estão corretas e tente de novo.',
  'sessionErrors.este-intento-ya-no-esta':
    'Esta tentativa não está mais em andamento: já foi entregue ou o tempo acabou. Abra a página do desafio para ver em que estado ficou.',
  'sessionErrors.este-desafio-no-se-puede':
    'Este desafio não pode ser iniciado com o app de avaliação. Abra a página do desafio para ver os detalhes.',
  'sessionErrors.este-intento-ya-tiene-una':
    'Esta tentativa já tem uma sessão ativa: em outro computador, ou restante de uma conexão que foi interrompida antes de este app recebê-la. Desvincule o outro computador, ou espere a sessão interrompida terminar, e tente de novo.',
  'sessionErrors.demasiados-intentos-espera-un-momento':
    'Tentativas demais. Espere um momento e tente de novo.',
  'sessionErrors.demasiados-intentos-espera-retryaftersec-seg':
    'Tentativas demais. Espere {retryAfterSec} segundos e tente de novo.',
  'sessionErrors.esta-version-de-la-app':
    'Esta versão do app não é mais compatível. Atualize-a para continuar.',
  'sessionErrors.el-servicio-de-la-evaluacion-2':
    'O serviço da avaliação não está disponível no momento. Tente de novo em alguns minutos.',
  'sessionErrors.el-servidor-rechazo-el-pedido':
    'O servidor rejeitou o pedido de vinculação. Peça um código novo na página do desafio e tente de novo; se continuar acontecendo, atualize o app.',
  'sessionErrors.el-servidor-tuvo-un-problema':
    'O servidor teve um problema (HTTP {status}). Tente de novo em alguns minutos.',
  'sessionErrors.respuesta-inesperada-del-servidor-http':
    'Resposta inesperada do servidor (HTTP {status}). Peça um código novo na página do desafio e tente de novo.',
  'sessionErrors.la-plataforma-no-esta-disponible':
    'A plataforma não está disponível no momento. Tente de novo em alguns minutos.',
  'sessionErrors.el-servidor-rechazo-el-pedido-2':
    'O servidor rejeitou o pedido por ser grande demais. Se continuar acontecendo, atualize o app ou fale com o suporte.',
  'sessionErrors.la-plataforma-rechazo-el-pedido':
    'A plataforma rejeitou o pedido de forma inesperada. Tente de novo em alguns minutos; se continuar acontecendo, fale com o suporte.',
  'sessionErrors.se-cerro-tu-sesion-puede':
    'A sua sessão foi encerrada. Talvez você a tenha substituído a partir de outro dispositivo, ou um administrador do curso a tenha encerrado. O seu espaço de trabalho local está intacto. Abra a página do desafio para começar de novo.',
  'sessionErrors.este-intento-se-vinculo-de':
    'Esta tentativa foi vinculada de novo, a partir deste ou de outro computador, então esta sessão foi encerrada. O seu espaço de trabalho local está intacto. Se não foi você, abra a página do desafio e peça um código novo: ao vincular aqui, a outra sessão é encerrada.',
  'sessionErrors.un-administrador-del-curso-cerro':
    'Um administrador do curso encerrou esta sessão. O seu espaço de trabalho local está intacto. Abra a página do desafio para ver como continuar.',
  'sessionErrors.tu-sesion-vencio-tu-espacio':
    'A sua sessão venceu. O seu espaço de trabalho local está intacto. Abra a página do desafio para começar de novo.',
  'sessionErrors.el-servidor-ya-no-reconoce':
    'O servidor não reconhece mais esta sessão. O seu espaço de trabalho local está intacto. Abra a página do desafio para começar de novo.',
  'sessionErrors.este-intento-ya-no-esta-2':
    'Esta tentativa não está mais em andamento. Abra a página do desafio para ver em que estado ficou.',
  'sessionErrors.ese-no-es-un-codigo':
    'Esse não é um código de vinculação válido. Tem 8 letras e números, como 7KQ2-M9XP: copie-o da página do desafio.',
  'sessionErrors.se-ignoro-un-enlace-de':
    'Um link de vinculação foi ignorado porque já há uma sessão ativa. Desvincule este computador primeiro para vincular de novo.',
  'sessionErrors.se-ignoro-un-enlace-de-2':
    'Um link de vinculação foi ignorado porque há outra vinculação em andamento.',
  'sessionErrors.se-ignoro-un-enlace-de-3':
    'Um novo link de vinculação foi ignorado porque há outra vinculação esperando por você. Termine ou cancele a atual e depois abra o novo link de novo.',
  'sessionErrors.se-ignoro-un-enlace-de-4':
    'Um link de vinculação foi ignorado porque primeiro é preciso atualizar esta versão do app.',
  'sessionErrors.el-enlace-que-abrio-la':
    'O link que o app abriu não é um link de vinculação válido. Peça um código novo na página do desafio.',
  'setupImagesStep.modo-desarrollo-no-existe-una':
    'Modo de desenvolvimento: não existe uma imagem do stack entregue, então roda o stack de exemplo.',
  'setupOrchestrator.se-conservo-un-espacio-de':
    'Um espaço de trabalho anterior foi mantido neste computador. Esta sessão abre um novo.',
  'setupReportStep.version-de-desarrollo-el-digest':
    'Versão de desenvolvimento: o digest do editor no relatório do ambiente é o id de uma imagem construída localmente, não um digest de registro.',
  'setupRepositoryStep.el-espacio-de-trabajo-estaba':
    'O espaço de trabalho estava vazio, então o repositório foi preparado de novo. O trabalho que você não enviou com push não está mais neste computador.',
  'setupView.no-pudimos-preparar-el-entorno':
    'Não conseguimos preparar o ambiente. Confira a sua conexão com a internet e tente de novo.',
  'setupView.la-plataforma-esta-ocupada-o':
    'A plataforma está ocupada ou ainda não está pronta. Espere um momento e tente de novo.',
  'setupView.docker-dejo-de-responder-inicia':
    'O Docker parou de responder. Inicie o Docker e tente de novo.',
  'setupView.no-hay-suficiente-espacio-libre':
    'Não há espaço livre suficiente em disco. Libere espaço no disco onde o Docker guarda os seus dados e tente de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema (por exemplo, C: no Windows) até compactar o disco virtual do Docker, e este app não o compacta.',
  'setupView.no-hay-suficiente-espacio-libre-en':
    'Faltam {requiredGb} GB para preparar o ambiente: há {freeGb} GB livres em {path}. Libere espaço nesse disco e tente de novo. Se você usa o Docker Desktop, apagar imagens por dentro não devolve espaço ao disco do sistema (por exemplo, C: no Windows) até compactar o disco virtual do Docker, e este app não o compacta.',
  'setupView.tu-sesion-termino-abri-la':
    'A sua sessão terminou. Abra a avaliação na web para começá-la de novo e vincular este app.',
  'setupView.este-intento-ya-no-esta':
    'Esta tentativa não está mais em andamento, então o ambiente não foi preparado.',
  'setupView.el-entorno-de-este-desafio':
    'O ambiente deste desafio não está bem configurado. Fale com o seu professor.',
  'setupView.no-se-pudo-armar-el':
    'Não foi possível montar o ambiente neste computador. Reinstale o app ou fale com o suporte.',
  'setupView.tu-espacio-de-trabajo-tiene':
    'O seu espaço de trabalho tem arquivos que este app não criou, então foi deixado como estava. Nada foi apagado. Fale com o suporte.',
  'setupView.tu-repositorio-todavia-se-esta':
    'O seu repositório ainda está sendo preparado e demorou mais do que o esperado. Espere um momento e tente de novo.',
  'setupView.no-pudimos-preparar-tu-repositorio':
    'Não conseguimos preparar o seu repositório. Volte à web e comece de novo.',
  'setupView.el-motor-de-contenedores-de':
    'O motor de contêineres deste computador não é compatível: ele não oferece o isolamento de rede de que este app precisa. Use o Docker Desktop, ou o Docker Engine no Linux, atualize-o para a última versão e tente de novo.',
  'setupView.la-descarga-de-las-imagenes':
    'O download das imagens está demorando demais. Tente de novo.',
  'submit.esta-sesion-no-conoce-su':
    'Esta sessão não conhece a sua tentativa, então o app não pode entregar. Abra a tentativa na página do desafio e vincule-a de novo.',
  'submit.tu-sesion-termino-asi-que':
    'A sua sessão terminou, então o app não pode entregar. Abra a tentativa na página do desafio para continuar.',
  'submit.todavia-no-hay-nada-para':
    'Ainda não há nada para entregar: a sua pasta de trabalho está vazia. Quando tiver o seu trabalho, poderá ser entregue.',
  'submit.tu-entrega-es-demasiado-grande':
    'A sua entrega é grande demais (mais de 500 arquivos ou 5 MiB), então nada foi entregue. É preciso apagar os arquivos gerados ou desnecessários (por exemplo node_modules, bin, obj ou target), ou adicioná-los ao arquivo .gitignore, e entregar de novo.',
  'submit.tu-entrega-es-demasiado-grande-carpetas':
    'A sua entrega é grande demais (mais de 500 arquivos ou 5 MiB), então nada foi entregue. As maiores pastas que seriam incluídas são {folders}. É preciso apagar os arquivos gerados ou desnecessários, ou adicioná-los ao arquivo .gitignore, e entregar de novo.',
  'submit.la-app-no-pudo-guardar':
    'O app não conseguiu salvar as suas alterações em um commit antes de entregar, então nada foi entregue. Convém conferir se a pasta de trabalho não tem um repositório danificado nem arquivos ilegíveis e tentar de novo.',
  'submit.una-carpeta-dentro-de-tu':
    'Uma pasta dentro do seu trabalho é um repositório Git independente (tem a sua própria pasta .git), e os seus arquivos não seriam incluídos na entrega, então nada foi entregue. Convém apagar a pasta .git dessa subpasta, ou mover os seus arquivos para a pasta principal, e entregar de novo.',
  'submit.el-servidor-no-pudo-recibir':
    'O servidor não conseguiu receber a sua entrega por enquanto. Nada foi entregue; tente de novo.',
  'submit.el-servidor-no-pudo-comprobar':
    'O servidor não conseguiu comprovar que este computador é o vinculado à tentativa. Nada foi entregue. Confira se a data e a hora do computador estão corretas; se continuar igual, abra a tentativa na página do desafio e vincule-a de novo.',
  'submit.la-app-no-pudo-enviar':
    'O app não conseguiu enviar ao servidor a evidência da sua avaliação. O seu trabalho não foi entregue; reconecte-se e tente de novo.',
  'submit.la-app-no-pudo-subir':
    'O app não conseguiu enviar o seu trabalho ao repositório da avaliação. O seu trabalho não foi entregue; confira a sua conexão e tente de novo.',
  'submit.la-app-no-pudo-confirmar':
    'O app não conseguiu confirmar se a sua entrega foi feita. Você pode tentar de novo sem problema: entregar duas vezes nunca entrega duas vezes.',
  'submit.el-servidor-respondio-algo-que':
    'O servidor respondeu algo que o app não entende. Talvez a entrega tenha sido feita: confira a tentativa na página do desafio antes de tentar de novo.',
  'submit.el-servidor-rechazo-la-entrega': 'O servidor rejeitou a entrega. Nada foi entregue.',
  'supervisionMessages.tus-archivos-estan-a-salvo':
    'Os seus arquivos estão a salvo no espaço de trabalho.',
  'supervisionMessages.usa-reiniciar-el-entorno-para':
    'Use "Reiniciar o ambiente" para tentar de novo.',
  'supervisionMessages.el-proxy-de-red-del': 'O proxy de rede do editor',
  'supervisionMessages.el-proxy-de-red-de': 'O proxy de rede das ferramentas',
  'supervisionMessages.safe-inicia-docker-el-entorno':
    '{safe} Inicie o Docker; o ambiente volta sozinho quando ele responder.',
  'supervisionMessages.subject-sigue-deteniendose': '{subject} continua parando',
  'supervisionMessages.safe-pausamos-los-reinicios-automaticos':
    '{safe} Pausamos as reinicializações automáticas. {manual}',
  'tutorTutorErrors.hace-falta-una-sesion-de': 'É preciso ter uma sessão de avaliação ativa.',
  'tutorTutorErrors.llegaste-al-limite-de-consultas':
    'Você chegou ao limite de consultas ao tutor. Tente de novo quando for liberado.',
  'tutorTutorErrors.el-tutor-no-respondio-a':
    'O tutor não respondeu a tempo. Você pode repetir esta pergunta.',
  'tutorTutorErrors.no-estamos-seguros-de-que':
    'Não temos certeza de que o tutor respondeu. Repita a mesma pergunta antes de enviar outra.',
  'tutorTutorErrors.el-tutor-no-esta-disponible': 'O tutor não está disponível no momento.',
  'tutorTutorErrors.el-tutor-no-esta-disponible-2':
    'O tutor não está disponível para esta tentativa.',
  'tutorTutorErrors.este-desafio-no-tiene-tutor': 'Este desafio não tem tutor habilitado.',
  'tutorTutorErrors.el-tutor-devolvio-una-respuesta': 'O tutor devolveu uma resposta inválida.',
  'tutorTutorErrors.no-se-pudo-enviar-la': 'Não foi possível enviar a pergunta.',
  'adaptersBackendConnectivity.no-se-puede-llegar-a': 'Não é possível chegar a {apiGatewayUrl}',
  'adaptersLocalDataStore.identificador-de-instalacion': 'Identificador da instalação',
  'adaptersLocalDataStore.token-de-la-sesion': 'Token da sessão',
  'adaptersLocalDataStore.registro-de-la-sesion': 'Registro da sessão',
  'adaptersLocalDataStore.estado-de-la-preparacion-del': 'Estado da preparação do ambiente',
  'adaptersLocalDataStore.evidencia-de-la-evaluacion-pendiente':
    'Evidência da avaliação pendente de envio',
  'adaptersSafeSecureStorage.el-almacenamiento-seguro-del-sistema':
    'O armazenamento seguro do sistema operacional não está disponível, então a sessão não pode ser guardada de forma segura. ',
  'adaptersSafeSecureStorage.en-linux-instala-y-desbloquea':
    'No Linux, instale e desbloqueie um chaveiro (libsecret ou kwallet) e reinicie o app.',
  'cleanupCommand.no-se-pudo-quitar': 'Não foi possível remover.',
  'ideController.no-se-puede-llegar-a':
    'Não é possível chegar ao Docker. Inicie o Docker e tente de novo.',
  'ideController.docker-tardo-demasiado-en-responder':
    'O Docker demorou demais para responder. Tente de novo.',
  'ideController.la-politica-de-seguridad-rechazo': 'A política de segurança rejeitou a operação.',
  'ideController.docker-no-tiene-redes-libres':
    'O Docker ficou sem redes livres. Remova redes sem uso (docker network prune) ou configure default-address-pools menores e tente de novo.',
  'ideController.un-recurso-de-la-sesion': 'Um recurso da sessão ainda está em uso. Tente de novo.',
  'ideController.el-contenedor-del-editor-ya':
    'O contêiner do editor não está mais em execução. Use "Retomar" para iniciá-lo de novo.',
  'ideController.no-se-pudo-preparar-el': 'Não foi possível preparar o espaço de trabalho',
  'ideController.no-se-pudo-iniciar-el': 'Não foi possível iniciar o editor',
  'ideController.no-se-pudo-detener-el': 'Não foi possível parar o editor',
  'ideController.no-se-pudo-reanudar-el': 'Não foi possível retomar o editor',
  'ideController.no-se-pudieron-quitar-algunos':
    'Não foi possível remover alguns recursos da sessão ({names}).',
  'ideController.no-se-pudo-cerrar-la': 'Não foi possível encerrar a sessão',
  'ideController.no-se-pudo-abrir-el': 'Não foi possível abrir o editor',
  'repositoryProvider.version-de-desarrollo-el-repositorio':
    'Versão de desenvolvimento: o repositório é de teste (local), não o repositório do desafio.',
  'sessionController.tu-sesion-anterior-ya-habia':
    'A sua sessão anterior já tinha terminado, então foi apagada. Digite um novo código de vinculação da página do desafio.',
  'sessionController.tu-intento-anterior-ya-fue':
    'A sua tentativa anterior já tinha sido entregue, então foi desvinculada. Digite um novo código de vinculação da página do desafio.',
  'startupGuard.la-app-no-pudo-iniciar':
    'O app não conseguiu iniciar ({code}). Feche-o e abra-o de novo. Se voltar a acontecer, fale com o suporte e informe este código.',
  'webConfig.abri-este-enlace-en-tu': 'Abra este link no seu navegador para continuar: {url}',
  'frontendPreviewController.no-se-pudo-mostrar-la':
    'Não foi possível mostrar a visualização. Inicie o frontend de novo a partir do terminal.',
  'frontendPreviewController.el-frontend-se-detuvo-vuelve':
    'O frontend parou. Inicie-o de novo a partir do terminal.',
  'frontendPreviewController.no-se-pudo-completar-el':
    'Não foi possível concluir o fechamento da visualização. Encerre a sessão para liberar os seus recursos.',
  'frontendPreviewController.no-se-pudo-liberar-la':
    'Não foi possível liberar a visualização. Encerre a sessão para liberar os seus recursos.',
  'frontendPreviewController.no-se-pudo-mostrar-la-vista-de-component':
    'Não foi possível mostrar a visualização de {component}. Os outros componentes continuam disponíveis.',
  'frontendPreviewController.no-se-pudo-cerrar-la-vista-de-component':
    'Não foi possível concluir o fechamento da visualização de {component}. Encerre a sessão para liberar os seus recursos.',
  'adaptersSqlEnvironment.no-hay-espacio-en-disco': 'Não há espaço em disco para a imagem.',
  'adaptersSqlEnvironment.no-hay-fuente-de-imagen': 'Não há fonte de imagem.',
  'adaptersSqlEnvironment.empezando': 'Iniciando',
  'adaptersSqlEnvironment.descargando': 'Baixando',
  'adaptersSqlEnvironment.descargando-capas': 'Baixando camadas ({done}/{total})',
  'adaptersSqlLocalRunner.la-consulta-tardo-mas-que':
    'A consulta demorou mais do que o prazo do teste.',
  'adaptersSqlLocalRunner.la-consulta-agoto-la-memoria': 'A consulta esgotou a memória do teste.',
  'adaptersSqlLocalRunner.la-consulta-produjo-mas-salida':
    'A consulta produziu mais saída do que o limite do teste.',
  'adaptersDockerIdeProvider.el-entorno-de-la-evaluacion':
    'O ambiente da avaliação não está bem instalado. Reinstale o app ou fale com o suporte.',
  'requirements.unknown-version': 'uma versão desconhecida',
  'engineCompat.docker-engine-dentro-de-wsl-2': 'Docker Engine dentro do WSL 2',
  'engineCompat.un-motor-de-docker-remoto': 'um motor do Docker remoto',
  'engineCompat.rancher-desktop-modo-dockerd-colima':
    'Rancher Desktop (modo dockerd), Colima e Docker Engine dentro do WSL 2.',
  'engineCompat.label-no-compatible': '{label} (não compatível)',
  'engineCompat.label-compatible': '{label} (compatível)',
  'engineCompat.el-contexto-contextname': 'o contexto "{contextName}"',
  'engineCompat.tipo-de-sistema': 'Tipo de sistema: {osType}',
  'engineCompat.desconocido': 'desconhecido',
  'engineCompat.contenedores-linux': 'Contêineres Linux',
  'requirements.gb-libres': '{gb} GB livres',
  'requirements.motor-version': 'Motor {version}',
  'runRequirementChecks.volumen-del-espacio-de-trabajo': 'volume do espaço de trabalho',
  'runRequirementChecks.datos-de-docker': 'dados do Docker',
  'runRequirementChecks.el-estado-de-wsl-2': 'o estado do WSL 2',
  'runRequirementChecks.la-ram-instalada': 'a RAM instalada',
  'runRequirementChecks.el-espacio-libre-en-disco': 'o espaço livre em disco',
  'runRequirementChecks.label-gb-libres': '{label}: {gb} GB livres',
  'supervisionMessages.el-entorno-del-editor': 'O ambiente do editor',
  'supervisionMessages.el-editor': 'O editor',
  'supervisionMessages.la-puerta-del-editor': 'A porta do editor',
  'supervisionMessages.docker-no-responde': 'O Docker não responde',
  'supervisionMessages.docker-se-detuvo': 'O Docker parou',
  'supervisionMessages.subject-se-detuvo': '{subject} parou',
  'supervisionMessages.safe-lo-estamos-iniciando-de-nuevo': '{safe} Estamos iniciando de novo.',
  'tutorTutorErrors.escribe-una-pregunta-de-hasta': 'Escreva uma pergunta de até 2000 caracteres.',
  'tutorTutorErrors.la-seleccion-de-material-no':
    'A seleção de material não é válida. Revise-a e envie sua pergunta de novo.',
  'tutorTutorErrors.vuelve-a-conectarte-antes-de': 'Conecte-se de novo antes de consultar o tutor.',
  'runnerService.tpi-run-serveralias-publicado-en':
    '[tpi-run] {serverAlias} publicado em 127.0.0.1:{port}\n',
  'adaptersBackendConnectivity.sin-respuesta-de': 'Sem resposta de {apiGatewayUrl} em {seconds} s',
  'adaptersSqlEnvironment.construyendo-la-imagen':
    'Construindo a imagem (passo {current} de {total})',
  'startupGuard.tpi-assessment-no-pudo-iniciar': 'O TPI Assessment não conseguiu iniciar',
  'adaptersLocalDataStore.clave-del-dispositivo': 'Chave do dispositivo',
  'adaptersLocalDataStore.archivos-de-registro': 'Arquivos de registro',
  'adaptersLocalDataStore.conversaciones-del-asistente': 'Conversas salvas do assistente de IA',
  'adaptersLocalDataStore.informes-de-fallos': 'Relatórios de falhas',
  'integratedEditorWindow.la-vista-previa-se-detuvo':
    'A visualização parou. Inicie o frontend de novo a partir do terminal.',
  'integratedEditorWindow.no-se-pudo-cargar-la':
    'Não foi possível carregar a visualização. Inicie o frontend de novo a partir do terminal.',
  'mainIndex.guardar-diagnostico': 'Salvar diagnóstico',
  'mainIndex.archivo-zip': 'Arquivo zip',
  'appMenu.file': 'Arquivo',
  'appMenu.edit': 'Editar',
  'appMenu.view': 'Exibir',
  'appMenu.window': 'Janela',
  'appMenu.close': 'Fechar',
  'appMenu.quit': 'Sair',
  'appMenu.undo': 'Desfazer',
  'appMenu.redo': 'Refazer',
  'appMenu.cut': 'Recortar',
  'appMenu.copy': 'Copiar',
  'appMenu.paste': 'Colar',
  'appMenu.delete': 'Excluir',
  'appMenu.selectAll': 'Selecionar tudo',
  'appMenu.reload': 'Recarregar',
  'appMenu.forceReload': 'Forçar recarregamento',
  'appMenu.devTools': 'Alternar ferramentas do desenvolvedor',
  'appMenu.actualSize': 'Tamanho real',
  'appMenu.zoomIn': 'Ampliar',
  'appMenu.zoomOut': 'Reduzir',
  'appMenu.fullScreen': 'Alternar tela cheia',
  'appMenu.minimize': 'Minimizar',
  'appMenu.zoom': 'Zoom',
};
