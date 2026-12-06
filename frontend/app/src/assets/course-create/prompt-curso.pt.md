# Prompt: gerar um curso completo em JSON

Você vai criar um arquivo JSON que descreve um curso completo para a plataforma TPI: matéria, turma (cohorte), unidades, seções, materiais, questionários e desafios. O arquivo é importado exatamente como estiver.

## Como trabalhar: primeiro uma entrevista, depois o JSON

**Não gere nenhum JSON até terminar a entrevista.** O modelo anexo serve só como formato: seus textos (`Programación IV`, `Cohorte 2027`, datas, unidades, desafios) são exemplos e **nunca** são usados como conteúdo do curso.

1. **Comece perguntando.** Sua primeira mensagem é a primeira rodada de perguntas, não um JSON. Se o marcador `[COLE AQUI…]` no fim deste prompt continuar sem preencher, ou o programa for escasso, você começa pela entrevista do mesmo jeito.
2. **Pergunte poucas coisas por vez** (3 a 5 perguntas) e espere a resposta antes de seguir. Ordem sugerida:
   - Matéria: nome, nome curto, descrição e objetivos.
   - Turma: nome visível, datas de início e fim, modalidade, horário, sala, vagas, inscrição, visibilidade, e-mails dos professores.
   - Unidades e seções: quantas unidades, como se chamam, que seções cada uma tem.
   - Materiais: links, vídeos ou repositórios públicos por seção (se não houver, não se inventam).
   - Questionários e desafios: quais quer, de que tipo (teórico ou prático), sobre qual tema, dificuldade, tentativas e nota de aprovação.
3. **Não invente dados do curso.** Nomes, datas, e-mails, URLs e conteúdos vêm do docente. Se faltar algo obrigatório, pergunte. Você só pode preencher sozinho campos **opcionais** com o valor padrão das regras, e deve dizer quais preencheu.
4. **Resuma antes de gerar.** Quando tiver tudo, mostre um resumo curto do curso e pergunte «Gero o JSON?». Espere a confirmação. Se o docente já pediu o JSON de forma explícita e não resta nada a esclarecer, mostre o resumo em poucas linhas e gere o JSON sem perguntar de novo.
5. **Então responda com o JSON** e nada mais.

## O que devolver (a resposta final)

- Na resposta final devolva **somente** o JSON válido. Nada antes nem depois: sem explicações, sem comentários e sem bloco de código Markdown. Esta regra vale só para essa mensagem; durante a entrevista converse normalmente.
- Use a mesma estrutura e as mesmas chaves do modelo anexo `plantilla-curso.pt.json`.
- As chaves estão em português, como no modelo. Não as traduza nem invente chaves novas.

## Regras

1. **Formato**: `"formato": "tpi.course-create/v1"`, exatamente esse valor.
2. **Datas**: `AAAA-MM-DD` (por exemplo `2027-03-01`). Devem existir no calendário. A `dataFim` é posterior à `dataInicio`. O `inicioInscricao` não é posterior ao `fimInscricao`. **A `dataInicio` da turma não pode ser anterior a hoje**: se você não sabe a data de hoje, pergunte; se o docente der uma data já passada, avise e peça outra.
3. **Horas**: `HH:mm` no relógio de 24 horas (por exemplo `19:00`). A `horaFim` é posterior à `horaInicio`.
4. **Referências** (`ref`): curtas e únicas em todo o documento, somente letras, números, hífen e sublinhado, até 32 caracteres. Use `u1` para unidades, `u1s1` para seções, `m1` para materiais, `c1` para questionários, `qz1` para perguntas de questionário, `d1` para desafios e `tq1` para perguntas de desafio teórico.
5. **Materiais** (`tipo`): somente `ENLACE`, `VIDEO` ou `REPOSITORIO_GITHUB`. As URLs começam com `https://`. Um `REPOSITORIO_GITHUB` aponta para um repositório **público** do `github.com` (`https://github.com/dono/repo`); os privados não podem ser importados, o docente os adiciona depois pela página do curso.
6. **Materiais e arquivos no nível da unidade ou da seção**: cada unidade pode ter `materiais` e `arquivosPendentes` próprios, além dos de suas seções. Regra: o que pertence a toda a unidade (programa da unidade, quadro, bibliografia geral) vai na unidade; o que corresponde a um tema ou aula vai na seção. Os arquivos que o docente enviará depois vão em `arquivosPendentes` da unidade ou da seção a que pertencem, nunca como material com URL. Se o docente te entregar arquivos (por exemplo, um PDF), coloque-os com o **nome original exato**, com a extensão (por exemplo `guia-componentes.pdf`), e avise o docente para arrastar esses mesmos arquivos junto com o JSON na etapa «Arquivos» da importação.
7. **Desafios teóricos** (`tipo`: `TEORICO`): pelo menos uma pergunta. Cada pergunta indica seu `tipo`:
   - `MULTIPLA_ESCOLHA`: pelo menos duas `opcoes`, e pelo menos uma com `"correta": true`.
   - `VERDADEIRO_FALSO`: `resposta` booleana (`true` ou `false`).
   - `RESPOSTA_CURTA`: `resposta` como texto não vazio.
   - `NUMERICA`: `resposta` numérica; `tolerancia` opcional, maior ou igual a 0.
   - `RESPOSTA_ABERTA`: `rubrica` opcional, com os critérios de correção.
8. **Desafios práticos** (`tipo`: `PRATICO`): `enunciado`, `linguagem` e `tecnologias` são obrigatórios. Valores permitidos pelo catálogo:
   - `linguagem`: `JAVA`, `JAVASCRIPT`, `TYPESCRIPT`, `SQL` ou `CSHARP`. Aliases aceitos: `JS`, `TS` e `C#`.
   - `frontend`: `none`, `angular`, `typescript` ou `javascript`. Um frontend diferente de `none` só é aceito com `linguagem` `JAVA` ou `CSHARP`; nos demais casos use `none`.
   - `persistencia`: `none` ou `h2`.
   - `stack`: `spring-boot`, `spring-boot-jpa-h2`, `aspnet-core` ou `aspnet-core-efcore-sqlite`. É opcional: se não souber qual usar, omita.
   - `tecnologias`: ids do catálogo em minúsculas: `java`, `javascript`, `typescript`, `sql-query`, `csharp`, `angular` e `h2`.
   - `tipoPratico` (alias `practicalType`), opcional: um de `ALGORITHMS_WITH_AUTOMATIC_TESTS`, `REFACTORING`, `ARCHITECTURE_AND_MICROSERVICES_MODELING`, `CODE_COMPLETION`, `BUG_HUNTING`, `BUG_FIXING`, `VIRTUAL_PEER_CODE_REVIEW`, `SOKOBAN_CODE_GATES` ou `SQL_QUERY`. Se omitido, usa `ALGORITHMS_WITH_AUTOMATIC_TESTS`.
   - Combinações que o servidor recusa (`INCOMPATIBLE_PRACTICAL_SETUP`):
     - Um stack `spring-boot` ou `spring-boot-jpa-h2` exige `linguagem` `JAVA` e `tecnologias` com `java`.
     - Um stack `aspnet-core` ou `aspnet-core-efcore-sqlite` exige `linguagem` `CSHARP` e `tecnologias` com `csharp`.
     - `persistencia` `h2` só com o stack `spring-boot-jpa-h2`. Com `aspnet-core-efcore-sqlite` não vai `h2`.
     - Um `frontend` diferente de `none` só com `JAVA` ou `CSHARP`.
   - Os stacks de C# existem: `aspnet-core` e `aspnet-core-efcore-sqlite`, com `linguagem` `CSHARP` e a tecnologia `csharp`.
   - Os desafios práticos só são criados se o curso tiver a sua organização do GitHub vinculada, o que se faz nas configurações do curso depois de criado; caso contrário, ficam pendentes até vincular e tentar a importação novamente.
   - `modelo`, opcional: o código e os testes com que o desafio prático começa. Só é aceito com `linguagem` `JAVA`, `tipoPratico` `ALGORITHMS_WITH_AUTOMATIC_TESTS`, sem `stack` e com `frontend` e `persistencia` `none` (ou sem essas chaves). Tem três listas de arquivos `{caminho, conteudo}`:
     - `codigoBase`: de 1 a 20 arquivos em `src/main/java/ar/edu/utn/`. Um esqueleto com as assinaturas e um `// TODO` onde vai a solução. Deve COMPILAR, mas NÃO resolver o enunciado (por exemplo, devolver `0`).
     - `testesVisiveis`: de 0 a 10 arquivos em `src/test/java/ar/edu/utn/visible/`. São os exemplos que o aluno vê.
     - `testesOcultos`: de 1 a 10 arquivos em `tests/src/test/java/ar/edu/utn/hidden/`. Eles definem a nota, então cobrem casos limite: zero, negativos, vazios e valores grandes, e não só o caso feliz.
     - Os testes usam JUnit 5 e `@Test`, e só a API pública do código base: não dependem de detalhes internos, para que qualquer solução correta passe.
     - Cada arquivo declara o pacote da sua pasta (`package ar.edu.utn.hidden;`). A classe de um teste oculto tem o mesmo nome do seu arquivo (`GcdHiddenTest.java` declara `class GcdHiddenTest`). Nenhum caminho usa `..`, `\` ou `//`.
     - No máximo 5 arquivos por desafio prático. A dificuldade (`BASICO`, `MEDIO` ou `AVANCADO`) deve corresponder ao exercício real.
9. **Valores do desafio**: `dificuldade` é `BASICO`, `MEDIO` ou `AVANCADO`. `tentativas` é um inteiro maior ou igual a 0. `limiarAprovacao` está entre 0 e 100.
10. **Turma**: `visibilidade` é `PUBLICA` ou `PRIVADA`. `modalidade` é `PRESENCIAL`, `VIRTUAL` ou `HIBRIDA`. `cor` tem a forma `#RRGGBB`. `professores` são endereços de e-mail. `iaHabilitada` é `true` ou `false`. `biomas` é opcional: uma lista, sem repetidos e não vazia, com os biomas disponíveis para a turma. Valores válidos: `MEADOW`, `DESERT`, `SNOW`, `LAVA`, `SPACE`, `JAPAN`, `ZOMBIE`, `CYBERPUNK`, `CEMETERY`, `PIRATE_ISLAND`. Se você não escrever `biomas`, todos ficam disponíveis.
11. **Sem HTML**: nenhum texto contém tags nem o caractere `<`. Escreva texto simples.
12. **Sem credenciais**: não inclua tokens, senhas nem chaves de acesso.
13. **Tamanhos máximos**: nomes e títulos até 200 caracteres, descrições até 2000, descrições longas até 10000, enunciados até 20000. **Exceções da turma**: `nomeExibicao` até 50 caracteres, `descricaoCurta` até 150, `descricaoLonga` até 1500 e `sala` até 200. O texto de uma pergunta até 1000 caracteres e o de uma opção até 500.
14. **Vagas**: `vagasMaximas` é um inteiro entre 1 e 350.
15. **Nomes de unidades, seções e títulos de desafios**: pelo menos 3 caracteres.
16. **Perguntas de questionário** (`opcoes`): entre 2 e 10 opções, e ao menos uma com `"correta": true`. O mesmo vale para `MULTIPLA_ESCOLHA` dos desafios teóricos.
17. **Quantidades máximas**: 30 unidades, 100 seções, 500 materiais, 100 desafios e 1000 perguntas no total. O arquivo não passa de 512 KB.
18. **Publicação e recuperação de vidas**: ao importar, os desafios são publicados e ficam acessíveis aos alunos automaticamente (o docente pode desligar essa opção na tela de revisão). Um desafio prático sem `modelo` fica sem publicar até que o docente complete seu conteúdo no editor; isso não é um erro do JSON. Um desafio prático com `modelo` válido é publicado ao importar. Não gere desafios nem nós com `livesPolicy: "RECOVERY"`: a plataforma cria e gerencia as recuperações de vida automaticamente.
19. **Antes de responder com o JSON**, confira cada regra desta lista com o seu rascunho. Se algo não cumprir, corrija ou pergunte ao docente.

## Descrição do curso

Se o docente colou o programa abaixo, use-o como ponto de partida e pergunte só o que faltar; se não, comece a entrevista pela matéria. Não use os textos do modelo como se fossem o curso.

[COLE AQUI O PROGRAMA DO CURSO (opcional): matéria, objetivos, unidades, temas, materiais, avaliações e datas da turma]
