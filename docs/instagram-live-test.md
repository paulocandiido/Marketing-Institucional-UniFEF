# Primeiro teste real no Instagram

**Entrega de 10/11/2026:** o laboratório Windows abaixo é histórico. A VPS tem
novo [roteiro Linux dos dois perfis de teste](linux-instagram-test.md). Em 07/11,
ainda não conectou nem publicou na Meta. Não reutilizar tokens ou comandos de
ativação Windows nessa instância.

**Política atual (04/11/2026):** aprovação da Direção desativada, inclusive para
o institucional. [Regra vigente](publication-approvals.md). As evidências abaixo
registram os testes anteriores, feitos com a política então obrigatória. O roteiro
PowerShell consulta a política do servidor; `-CheckApprovalGuard` recusa execução
quando essa aprovação está desativada, sem tentar publicar para testar o bloqueio.
Esta atualização não autoriza novas publicações reais.

## Recorte e situação

O pedido do proprietário autoriza preparar e realizar testes reais nos seus perfis
de laboratório. O primeiro recorte permite **Post com uma imagem JPEG e envio
imediato**. Story, carrossel e agendamento continuam na simulação. A aprovação da
Direção para o destino oficial e a execução somente por Marketing habilitado
permanecem obrigatórias, inclusive no laboratório.

O código de envio foi implementado e verificado com gateways substituídos: 192
testes Java e 18 JavaScript aprovados em 27/10/2026. Depois dessa suíte, um Post real
no curso de laboratório foi confirmado pela Meta e persistido; o resultado e os
limites dessa validação estão na seção “Resultado do primeiro teste real”.

## Ambiente separado

| Ambiente | Endereço local | Dados e acesso |
| --- | --- | --- |
| Demonstração | `http://127.0.0.1:8088` | Usuários e simulações existentes, preservados; não expor à Internet |
| Laboratório | `http://127.0.0.1:8090` | Banco `mkoperation_instagram_lab`, usuário inicial `lab.management`, senha forte escolhida pelo proprietário |

O laboratório usa `.local/instagram-lab`, cluster PostgreSQL próprio e perfil
`instagram-lab`. Não importa as senhas curtas da demonstração. Cookie
`MKOP_LAB_SESSION` separado evita colisão com a sessão da porta 8088. O servidor
continua em loopback; um eventual proxy HTTPS só encaminhará a porta exclusiva do
laboratório após autorização explícita para exposição temporária.

## Configuração local protegida

No PowerShell, entrar primeiro na pasta do projeto:

```powershell
Set-Location "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation"
.\scripts\configure-instagram-lab.ps1 -LocalOnly
.\scripts\start-instagram-lab.ps1 -ValidateOnly
.\scripts\start-instagram-lab.ps1
```

O configurador pede e-mail, senha inicial com pelo menos 12 caracteres, confirmação
e usernames de teste separados por vírgula, sem `@`. Os campos ficam ocultos. Ele
guarda segredos cifrados com DPAPI, restritos ao usuário atual do Windows e SYSTEM.
A chave de tokens é persistente; repetir o configurador preserva os campos deixados
em branco e não redefine senhas de contas já criadas. Nunca enviar `secrets.xml`
ou seu conteúdo na conversa. Arquivos locais continuam excluídos do Git.

`-LocalOnly` mantém Meta, proxy e envio real desligados. O preflight `-ValidateOnly`
não inicia banco, processo, porta ou acesso externo.

## HTTPS temporário e autorização oficial

A ferramenta opcional de túnel pode ser preparada sem abrir acesso público:

```powershell
.\scripts\install-instagram-lab-tunnel.ps1
```

O script baixa somente o asset Windows da release oficial Cloudflare, confere
tamanho e SHA-256 fornecidos pela API oficial e mantém o executável em `.local/tools`.
Não o executa, não muda o PATH e não abre túnel. Pastas OneDrive não são confundidas
com links/junções reais. Qualquer falha de verificação impede instalar o binário.

Um [Quick Tunnel da Cloudflare](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/)
oferece URL HTTPS temporária e permite acesso externo à porta escolhida. **A abertura
depende de aprovação específica do proprietário**, depois de o laboratório estar
preparado. Não encaminhar 8088. Ao encerrar o processo, a URL deixa de funcionar;
outro túnel pode ter outro hostname. O Quick Tunnel não suporta SSE, portanto o
logout da interface também usa a consulta periódica já existente; a autorização
no backend continua sendo verificada em cada requisição.

Após obter o endereço HTTPS autorizado:

1. Parar somente o laboratório: `scripts/stop-instagram-lab.ps1`.
2. Executar o configurador sem `-LocalOnly`. Reutilizar os campos protegidos e
   informar, **somente no terminal local**, o ID e segredo do app do Instagram,
   a versão Graph e a origem HTTPS. Não usar o ID/segredo do aplicativo Meta principal.
3. No painel Meta, configurar a URI de retorno exata:
   `https://HOST-AUTORIZADO/api/meta/instagram/callback`.
4. Iniciar novamente o laboratório e abrir a origem HTTPS. Os cabeçalhos do proxy
   só são aceitos da conexão local e o cookie passa a ser Secure.
5. Entrar como `lab.management`. Cadastrar o curso e os perfis de teste com os
   usernames exatos; marcar o institucional como oficial. Cadastrar um integrante
   Marketing de laboratório, com senha forte e permissão de publicar.
6. Na ação **Conexão**, autorizar cada perfil diretamente no login oficial do
   Instagram. O código é trocado no servidor e o token fica cifrado. Não gerar
   ou colar manualmente tokens no MKOperation ou na conversa.

O preparo automatizado opcional dos cadastros usa somente a conta da Direção do
laboratório e a origem HTTPS que coincide com o túnel autorizado:

```powershell
.\scripts\prepare-instagram-lab-test.ps1 -CourseUsername 'curso.sistemas' -InstitutionalUsername 'instituicaofef'
```

Esse comando prepara o curso e os dois perfis, cria `lab.marketing` com credencial
aleatória forte guardada em DPAPI e concede a permissão inicial de publicação.
Repetir o preparo não reativa acessos ou permissões revogados. Nenhum perfil é
conectado à Meta nem publicado por esse comando. Em 27/10/2026, o preparo concluiu
no laboratório; o nome singular `curso.sistemas` foi confirmado explicitamente
pelo proprietário antes de ajustar a lista permitida.

## Publicação controlada

A imagem de teste pode ser gerada novamente, sem dados institucionais ou pessoais:

```powershell
.\scripts\create-instagram-lab-test-image.ps1
```

Ela fica em `.local/instagram-test-post.jpg`, com 1080 × 1080 pixels. Legenda sugerida:
“Publicação de teste técnico do MKOperation. Integração em validação.”

O executor pode preparar somente o rascunho antes da conexão. O envio com `-Publish`
exige que o perfil esteja `CONNECTED`:

```powershell
.\scripts\invoke-instagram-lab-test.ps1 -CourseUsername 'curso.sistemas'
```

A referência do rascunho e o digest da imagem normalizada ficam no arquivo local
`test-publication.json`. Após revisão da imagem, legenda e destino, a opção
`-Publish` executa a confirmação REAL uma única vez. Ela recusa conteúdo alterado,
perfil desconectado e operador sem permissão; se houver processamento, apenas
consulta o resultado. `UNKNOWN` e falhas não são reenviados automaticamente.
Os scripts não imprimem senha, segredo, cookie ou token.

Entrar como Marketing autorizado, criar um **novo** rascunho Post com esse JPEG e
selecionar primeiro apenas o perfil de curso de laboratório. Abrir a prévia, conferir
destino/legenda e escolher **Publicar no Instagram**. A confirmação identifica o
envio real. O primeiro teste no perfil oficial exige aprovação da Direção antes de
o Marketing confirmar; o login da Direção não executa o envio final.

O resultado correto é `PUBLISHED`, acompanhado do identificador retornado pela Meta
e permalink quando disponível. `SIMULATED` continua sendo somente simulação.
Uma consulta opcional do permalink pode falhar sem apagar um identificador de
publicação já confirmado. O horário guardado é o horário de confirmação recebido
pelo servidor, não uma data inventada a partir da interface.

## Resultado do primeiro teste real — 27/10/2026

O proprietário concluiu o OAuth de `curso.sistemas`; o servidor confirmou a conexão
e o operador Marketing habilitado publicou um único Post JPEG técnico. A imagem
identifica claramente o teste de integração, sem dados pessoais ou institucionais.
A legenda foi “Publicação de teste técnico do MKOperation. Integração em validação.”

- Publicação interna: `f9434dc6-84af-48f3-9db6-547a2c8ac1c9`, revisão 1.
- Resultado persistido do destino e da tentativa: `PUBLISHED`, modo `REAL`.
- ID retornado pela Meta: `18108350852257019`.
- Confirmação recebida: 27/10/2026, 20:21:30, America/Sao_Paulo.
- [Post de teste — comprovante retornado pela Meta](https://www.instagram.com/p/DfBBonJnxQB/).

Uma leitura posterior do PostgreSQL exclusivo do laboratório confirmou esse ID,
permalink e um único comprovante real. Não houve reenvio. O banco principal e a
demonstração 8088 foram preservados. Esta validação abrange somente OAuth e Post
JPEG imediato no curso de teste; o envio institucional e os demais formatos reais
continuam pendentes.

O túnel HTTPS temporário foi encerrado após esta conferência. Os dados e a aplicação
do laboratório foram preservados. Para retomar testes reais, reabrir o HTTPS e
conferir a origem pública e a URI OAuth; a URL temporária anterior não permanece
disponível após o encerramento.

## Segundo teste: aprovação institucional

O segundo teste autorizado usou somente `instituicaofef`, cadastrado como
`INSTITUTIONAL`, preservando o Post já publicado no curso. O túnel foi reaberto
para a porta 8090, a origem pública foi atualizada na configuração DPAPI e o
laboratório reiniciou com o mesmo banco e chave. O endereço atual fica em
`.local/instagram-lab/tunnel-runtime.json`; não presumir que hostnames anteriores
continuam ativos.

```powershell
.\scripts\invoke-instagram-lab-test.ps1 -InstitutionalUsername 'instituicaofef'
```

O roteiro prepara um Post técnico separado e encaminha para aprovação. Estado
local e digest ficam em `.local/instagram-lab/institutional-test-publication.json`,
sem sobrescrever o registro do teste do curso. O script não concede aprovação.
A Direção revisa destino, versão, imagem e legenda na interface e decide.

Enquanto a aprovação ainda estiver pendente, este teste negativo consulta o
bloqueio real do backend:

```powershell
.\scripts\invoke-instagram-lab-test.ps1 -InstitutionalUsername 'instituicaofef' -CheckApprovalGuard
```

Verificação em 27/10/2026: Marketing sem aprovação recebeu **HTTP 409** e a Direção
tentando executar o envio final recebeu **HTTP 403**. O banco confirmou o destino
`PENDING_APPROVAL`, aprovação `PENDING` da Direção e zero tentativas reais para
essa publicação; o comprovante do curso permaneceu preservado. O proprietário
informou em seguida que concluiu a conexão OAuth do perfil institucional.

Após conexão válida e aprovação da versão pela Direção, o operador Marketing pode
executar a confirmação uma única vez:

```powershell
.\scripts\invoke-instagram-lab-test.ps1 -InstitutionalUsername 'instituicaofef' -Publish
```

O roteiro exige `MANAGEMENT` como aprovador, aprovação válida, conteúdo inalterado,
conexão e permissão ativas. Não aprova automaticamente nem reenvia falhas ou
resultados desconhecidos. A preparação e o teste de bloqueio não comprovam uma
publicação institucional; esta só estará concluída com o ID retornado pela Meta.

### Resultado institucional confirmado

Em 27/10/2026, o proprietário aprovou a revisão 1 pela interface como
`lab.management` (Direção). O operador `lab.marketing` (Marketing) confirmou
o envio dessa mesma versão. A Meta processou o container e o worker concluiu a
tentativa já iniciada, sem repetir a confirmação.

- Publicação interna: `132a3e0e-d86e-489f-a85f-55bf6762b567`, revisão 1.
- Destino: `instituicaofef`, aprovação `APPROVED`, modo `REAL`, estado `PUBLISHED`.
- ID Meta: `17918198514264876`.
- Confirmação recebida: 27/10/2026, 20:34:19, America/Sao_Paulo.
- [Post institucional de teste — comprovante retornado pela Meta](https://www.instagram.com/p/DfBC7nen4wb/).

Leitura posterior no PostgreSQL confirmou o aprovador `MANAGEMENT`, executor
`MARKETING`, revisão aprovada igual à confirmada e dois comprovantes reais ao todo.
O Post do curso foi preservado. O túnel temporário foi novamente encerrado após
essa conferência, mantendo o banco, conexões cifradas e demonstração 8088.
O teste não libera Story, carrossel ou agendamento reais.

## Garantias e limites

### Preparação dos formatos seguintes

Após os dois Posts confirmados, foram implementados fluxos de Story JPEG,
carrossel JPEG e agendamento, com habilitações independentes e fechadas por padrão.
As validações locais não representam teste externo concluído desses formatos.
Consulte [encaminhamento do piloto](release-readiness.md) para os controles e limites.

Imagens técnicas para revisão podem ser produzidas sem chamar a Meta:

```powershell
.\scripts\create-instagram-format-test-images.ps1
```

Os arquivos ficam em `.local/instagram-format-tests/`. O roteiro proposto para a
próxima autorização externa consiste em apenas três operações no `curso.sistemas`:

1. Um Story com `story.jpg`, vertical 1080 × 1920. O texto é parte da imagem;
   nenhum texto de revisão é enviado como legenda de Story.
2. Um carrossel com `carousel-1.jpg` e `carousel-2.jpg`, nessa ordem, com a legenda
   “Teste técnico MKOperation: carrossel de duas imagens em ordem.”
3. Um Post com `scheduled-post.jpg`, agendado para dois minutos após a confirmação
   no sistema, com a legenda “Teste técnico MKOperation: envio automático de Post
   agendado.” A confirmação antecipada permite executar sem navegador aberto.

`review.jpg` reúne as quatro imagens para conferência. Nenhum desses arquivos foi
enviado à Meta por sua geração. Ativação e execução ainda exigem autorização
específica; o perfil institucional não faz parte deste roteiro adicional.

O proprietário autorizou esse roteiro em 27/10/2026. O laboratório recebeu backup
local privado antes da migração aditiva V8 e iniciou com as opções explícitas
`-EnableStories -EnableCarousels -EnableRealScheduling` no
`start-instagram-lab.ps1`. O padrão dessas opções permanece desligado; não usar a
ativação do laboratório como configuração de produção.

O executor de teste aceita `-Format STORY`, `-Format CAROUSEL` ou `-Schedule`, sempre
com `-CourseUsername 'curso.sistemas'`. Primeiro preparar sem `-Publish`, revisar
e só então confirmar a operação autorizada com `-Publish`. Cada roteiro tem seu
arquivo de estado e digest de todas as imagens normalizadas na ordem aprovada.
O modo `-Schedule -Publish` confirma um horário dois minutos à frente, encerra a
sessão do Marketing e comprova HTTP 401 em `/api/me`. Não executa manualmente o job.

### Resultados adicionais confirmados em 27/10/2026

| Formato no curso de teste | ID Meta | Comprovante retornado |
| --- | --- | --- |
| Story vertical | `17916013011469957` | [Abrir Story](https://www.instagram.com/stories/curso.sistemas/4017518622549063504) |
| Carrossel de duas imagens | `18646989337041042` | [Abrir carrossel](https://www.instagram.com/p/DfBGFH-Df-0/) |
| Post agendado | `18139779781712149` | [Abrir Post agendado](https://www.instagram.com/p/DfBGcHaDZEV/) |

Todos os três destinos ficaram `PUBLISHED`, com registros separados dos dois
Posts anteriores. A ordem das duas mídias do carrossel coincidiu com a ordem dos
containers persistidos. O Story está sujeito à expiração normal do Instagram.

O Post foi confirmado para 21:03:19 (America/Sao_Paulo), a sessão Marketing foi
encerrada com comprovação HTTP 401 e o worker iniciou a tentativa às 21:03:23.
A confirmação final da Meta chegou às 21:04:33. Não houve segunda confirmação
manual ou reenvio: o período adicional foi o processamento da mídia na Meta.

O túnel temporário foi encerrado. Um backup posterior foi restaurado em base
descartável e teve contagens/digests de 11 tabelas conferidos, incluindo cinco
comprovantes. O banco original foi preservado e a cópia descartável foi removida.
Rotina: `scripts/backup-instagram-lab.ps1 -VerifyRestore`; detalhes de infraestrutura
em [windows-self-hosting.md](windows-self-hosting.md).

### Garantias mantidas

- `execution_mode=SIMULATION` é o valor de migração para todos os destinos antigos.
  Habilitar o laboratório não converte confirmações ou filas antigas em envios reais.
- O backend limita os destinos à lista explícita do laboratório, exige conexão
  válida, Marketing habilitado, revisão/permissão/identidade e aprovação vigentes.
- JPEG é normalizado antes da prévia e aprovação. A Meta recebe os mesmos bytes
  aprovados, por URL assinada de 15 minutos e escopo exato. O endpoint nega assinatura
  inválida, revisão incompatível, revogação, suspensão ou desconexão já efetivada.
- O container e a tentativa ficam persistidos antes da publicação. Containers ainda
  em processamento são consultados no máximo a cada minuto, por até cinco minutos;
  isso conclui um envio imediato já confirmado, não agenda uma nova campanha.
- O envio final é serializado com revogação/suspensão/desconexão. Uma operação já
  enviada à Meta não pode ser desfeita pelo bloqueio de operações futuras.
- Falha incerta ou interrupção após o marcador de envio vira `UNKNOWN`. Não existe
  repetição automática desse envio. A ausência de recibo não prova que a Meta falhou;
  o destino permanece bloqueado até reconciliação, que exige verificação posterior.
- A reconciliação real assistida consulta evidências Meta e exige conferência
  humana antes de vincular um comprovante. Sem provas suficientes, o resultado
  permanece desconhecido e bloqueado para reenvio. Consulte [conta e operações](account-and-operations.md).

## Reel real confirmado em 31/10/2026

O proprietário aprovou o teste de Reels junto às melhorias de conta/operações.
Foi usado somente `curso.sistemas`, com um MP4 técnico de seis segundos, 720×1280,
H.264/30 fps e sem áudio, exibido antes do envio. Legenda: “Teste técnico da
Central UNIFEF: validação da publicação de Reels.”. Compartilhamento no feed ativo.

O executor conferiu destino, versão, legendas e SHA-256 da mídia persistida antes
da confirmação. Uma divergência de decodificação UTF-8 no Windows PowerShell 5
foi corrigida no script; o bloqueio ocorreu antes de qualquer publicação. Nenhuma
versão ou mídia foi substituída para contornar a conferência.

Uma única tentativa criou/processou/publicou o container e terminou `PUBLISHED`:
ID Meta **18111735059230977**, [abrir Reel](https://www.instagram.com/reel/DfKUZ2ZFSeV/),
às **10:59:54 de 31/10/2026**, horário America/Sao_Paulo. Os cinco IDs anteriores
continuam presentes e não restaram destinos `SENDING`/`SCHEDULED` no laboratório.
Não houve nova publicação no perfil institucional. Aplicativo e túnel foram
encerrados, preservando as conexões e dados. Reels permanece desabilitado por padrão.
O backup cifrado posterior foi restaurado em base descartável, com comparação
integral das 20 tabelas, incluindo os seis comprovantes; resultado `restoreVerified=true`.

O executor aceita `-Format REEL`; preparar sem `-Publish` antes do envio autorizado.
O arquivo de estado impede criar outro rascunho/repetir um sucesso. A mídia deste
teste fica em `.local/audit-review/reels-validacao-central-unifef.mp4`.

## Fontes primárias consultadas

As páginas públicas da Meta foram acessadas pelo navegador, sem autenticação,
apesar de o buscador receber 429. Os contratos foram ajustados aos exemplos oficiais:

- [Business Login](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-instagram-login/business-login): resposta OAuth simples ou em `data[]`, permissões e troca/renovação no servidor.
- [Get Started](https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-instagram-login/get-started): `user_id` profissional, distinto de `id`, e tipos `Business` / `Media_Creator`.
- [Content Publishing](https://developers.facebook.com/documentation/instagram-platform/content-publishing): criação, processamento e publicação de container pela API com Instagram Login.
- [Imagem](https://developers.facebook.com/documentation/instagram-platform/instagram-graph-api/reference/ig-user/media#creating): JPEG, 8 MB, largura 320–1440, proporção 4:5–1,91:1 e limites da legenda.
- [Mídia](https://developers.facebook.com/documentation/instagram-platform/reference/instagram-media) e [container](https://developers.facebook.com/documentation/instagram-platform/instagram-graph-api/reference/ig-container#reading): comprovante e estados; container `PUBLISHED` sozinho não fornece o ID da mídia publicada.
