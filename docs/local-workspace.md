# Primeira versão navegável

A interface inicial é servida pelo próprio Spring Boot, em HTML/CSS/JavaScript,
com sessão e APIs no mesmo endereço. Java 17, Maven e PostgreSQL 17 permanecem.
Não há troca de papel no navegador: a pessoa acessa a central correspondente ao
seu login. Somente a Direção gerencia as permissões do Marketing.

Em **Usuários e permissões**, a tabela separa **Pessoa**, **Área e atuação** e
**Acesso**. A atuação explica o que cada área pode fazer; na Coordenação também
mostra os nomes dos cursos vinculados. **Gerenciar** abre os controles de publicação,
vínculos e acesso conforme a área da pessoa. A opção de liderança foi retirada.

O visual foi refinado em 26/10/2026 com navegação azul-marinho, formulários e
diálogos consistentes e adaptação para celular. O menu móvel fecha por Escape
ou pelo fundo; tabelas largas têm rolagem interna. Post e Story conservam
prévias diferentes. Após atualizar os fontes ou o JAR, recarregue a página
com Ctrl+F5 para carregar a apresentação mais recente.

## Abrir no Windows

Na raiz do projeto, execute:

```powershell
.\scripts\start-local-demo.ps1
```

Abra `http://127.0.0.1:8088`. Em um banco vazio, informe seu nome, e-mail, usuário
e senha para criar a conta inicial da Direção. Não há senhas padrão embutidas.
O script mantém os dados locais entre reinícios em `.local/demo`, ignorado pelo
Git, com um cluster PostgreSQL separado e porta de banco escolhida automaticamente.
O serviço PostgreSQL e o banco real `mkoperation` não são usados.

O perfil `local-demo` valida a URL antes de criar a conexão: aceita somente
loopback e banco `mkoperation_demo*`. A aplicação também fica vinculada a loopback.
Os perfis de demonstração são exemplos e não uma lista oficial de cursos da FEF.
Nenhum Instagram fica conectado; os resultados são sempre identificados como
simulações locais, sem permalinks ou comprovantes reais.

Para encerrar, pressione Ctrl+C no inicializador ou execute:

```powershell
.\scripts\stop-local-demo.ps1
```

Os scripts encerram somente os processos daquela instância. Os dados locais são
preservados. `-PostgresBin` seleciona outro diretório de binários PostgreSQL 17;
`-HttpPort` seleciona outra porta HTTP. `-SkipBuild` reutiliza o JAR já compilado.
Instâncias `qa-*` destinam-se exclusivamente a testes visuais separados.

## Acessos da demonstração local

Em 25/10/2026, o usuário autorizou uma redefinição pontual somente do banco
`mkoperation_demo`, com estes acessos de teste:

| Usuário | Nome | Central |
| --- | --- | --- |
| `guilherme` | Guilherme | Coordenação |
| `joao` | Joao | Direção |
| `ana` | Ana | Marketing |

A senha é a definida pelo usuário para essa demonstração e não fica registrada
nos fontes ou nesta documentação. O banco armazena somente hashes. Ana recebe
“Pode publicar” para executar simulações; Guilherme fica vinculado a **Sistemas
de Informação — exemplo**. Esse vínculo é ilustrativo e pode ser ajustado pela
Direção em Usuários e permissões.

Somente no perfil `local-demo` são aceitas senhas a partir de quatro caracteres,
sem a orientação de senha mínima na tela. Fora desse perfil, o mínimo passou para
8 por decisão de Paulo em 09/11/2026, com 2FA opcional. Login, sessões, CSRF,
limitação de tentativas e permissões continuam ativos.

O reset autorizado é único: os próximos reinícios preservam dados e acessos,
sem apagar o banco ou cadastrar novamente esses usuários. O banco real
`mkoperation` permanece fora dessa redefinição.

## Explorar as três centrais

1. **Direção:** em Usuários e permissões, crie os integrantes do Marketing e da
   Coordenação. Vincule os coordenadores a seus cursos. Habilite “Pode publicar”
   para os integrantes autorizados do Marketing. Cada pessoa usa seu próprio login.
2. **Marketing:** escolha **Post**, **Story** ou **Reels**. Em Post, uma foto
   gera Post simples; de duas a dez fotos geram Carrossel automaticamente. Envie
   imagens PNG/JPEG ou o MP4 do Reel, escolha destinos e personalize legendas quando
   necessário. O rascunho permanece salvo. Remover slides até restar uma foto volta
   a Post simples; a ordem dos slides restantes é preservada.
3. **Coordenação:** em **Minhas solicitações**, prepare o conteúdo do seu curso,
   suba imagens e envie o pedido ao Marketing. A solicitação fica aguardando
   Marketing (`REQUESTED`); o coordenador não publica nem encaminha aprovações.
4. **Marketing:** revise as solicitações recebidas e encaminhe os pedidos de
   aprovação. Em divulgações para outros cursos, cada coordenador de destino
   aprova somente o destino do seu curso. Próprio curso e institucional dispensam aprovação.
5. **Coordenação de destino:** revise o conteúdo encaminhado pelo Marketing e
   aprove/reprove somente os destinos de sua competência. Recusa exige justificativa.
6. **Marketing habilitado:** digite `CONFIRMAR` para simular os destinos elegíveis
   ou agendá-los. A confirmação antecipada permite execução automática sem alguém
   online, desde que as condições continuem válidas.

Na visualização do conteúdo aparecem Situação, Conteúdo e prévia. Post/carrossel
exibem legenda abaixo da mídia; Story tem enquadramento vertical e texto de revisão
separado. Problemas e resultado da simulação abrem em painéis secundários.

## Central da Coordenação

O coordenador usa somente estas três abas:

- **Minhas solicitações:** cria e acompanha os pedidos de publicação, com as
  imagens e legendas do conteúdo. Pode pedir divulgação em outros cursos; o
  Marketing encaminha as aprovações necessárias antes do envio.
- **Para aprovar:** responde aos pedidos encaminhados pelo Marketing para os
  seus cursos. Incluir um curso em um rascunho não o torna uma aprovação pendente.
- **Publicados do curso:** consulta os destinos concluídos somente dos cursos
  aos quais está vinculado. Nesta versão, aparecem apenas **simulações concluídas**
  com recibo local correspondente, sem afirmar publicação real no Instagram.
  A coluna **Perfil e envio** mostra o @, quem realizou a simulação e o horário
  registrado no recibo. O autor do conteúdo aparece separado como **Criado por**;
  ele pode ser uma pessoa diferente de quem realizou o envio. Quando houver envio
  real confirmado no laboratório, o rótulo correspondente é **Publicado por**.

A consulta do histórico aplica o vínculo e o resultado no servidor antes de
paginar. Uma campanha com vários cursos mostra ali somente os destinos
concluídos do coordenador; falhas, agendamentos e pendências ficam fora dessa aba.
Abrir um item mantém Situação, Conteúdo e prévia, sem ações de envio ou edição.

O coordenador não cadastra, edita nem desativa perfis Instagram nesta etapa,
e não publica, agenda, suspende ou reconcilia envios. A Direção administra os
cadastros; o fluxo futuro de conexão oficial continua pendente.

## Regras implementadas no servidor

- Marketing pode enviar seu próprio conteúdo aos cursos sem aprovação obrigatória.
  Pode solicitá-la voluntariamente.
- O oficial FEF dispensa aprovação da Direção na política atual; só Marketing habilitado envia.
- Solicitações da Coordenação exigem aprovação apenas para outro curso, pelo
  coordenador do destino, após encaminhamento do Marketing. Próprio curso e
  institucional dispensam aprovação. Veja [a política atual](publication-approvals.md).
- Enviar a solicitação como coordenador resulta em `REQUESTED` (aguardando
  Marketing). Somente Marketing encaminha as aprovações, vinculadas à revisão e
  ao destino. A leitura de conteúdo e mídia também respeita esse escopo no servidor.
- Destinos são independentes. Cada um tem aprovação, legenda e resultado próprios.
- Alterar um conteúdo sem tentativas cria nova revisão, invalida aprovações e
  cancela confirmações/agendamentos anteriores. As versões anteriores são preservadas.
- Um conteúdo que já teve tentativas exige novo rascunho para alterações. Reenvio
  mantém a versão e executa somente destinos falhos e novamente elegíveis.
- A permissão “Pode publicar” é separada do acesso ao sistema, conforme decisão
  de Paulo. Somente a Direção pode concedê-la aos membros do Marketing. A opção
  de liderança foi retirada. A permissão permanece até revogação.
- Revogar acesso bloqueia todo o login e suas sessões; uma notificação do servidor
  encerra a interface aberta, com consulta periódica como alternativa de conexão.
- No horário real de execução, o servidor revalida usuário, revisão de acesso,
  revisão da permissão de publicar, versão do conteúdo, aprovação e disponibilidade
  do perfil/curso. Retirar e depois devolver permissão não reativa confirmações antigas.
- Suspensão bloqueia destinos ainda pendentes. Resultados concluídos são preservados.
- O adaptador local usa chave persistente por destino para impedir repetir sucesso.
  Resultado desconhecido exige reconciliação antes de qualquer reenvio.
- Repetição de conteúdo no mesmo perfil gera alerta e exige ciência explícita.
- Um resultado desconhecido de outra campanha com o mesmo conteúdo/perfil bloqueia
  novo envio até reconciliação, mesmo que alguém reconheça o alerta de duplicidade.
- O destino preserva o username revisado. Trocar o username do cadastro bloqueia
  trabalhos antigos até nova revisão/aprovação; alterar só o nome de exibição não
  modifica a identidade revisada. A migração V4 preserva resultados concluídos e
  desconhecidos ao suspender pendências legadas.
- Cadastro, revisão, decisões, confirmação, agendamento, suspensão e tentativas
  são auditados sem senhas, tokens ou corpos de requisição.

## Testar falhas

Na confirmação, abra “Testar falhas na simulação”. É possível simular sucesso,
falha ou resultado desconhecido separadamente por perfil. Após falha parcial,
“Repetir somente as falhas” preserva os sucessos. O resultado desconhecido deve
ser reconciliado. A identificação exibida é local e nunca um identificador da Meta.

## Limites desta versão

A publicação real na Meta, vídeos, storage externo, MFA/reautenticação para
produção, recuperação de senha e WhatsApp continuam como etapas posteriores.
As imagens são normalizadas para PNG, limitadas a 8 MB de entrada e 12 milhões
de pixels por arquivo. Post/Story usam uma imagem e carrossel de 2 a 10; esses são
limites internos da simulação e precisam ser confrontados com a API vigente na
integração real.

O agendador processa simulações locais a cada cinco segundos. A execução real não
está implementada; `mkoperation.simulation.enabled` e `mkoperation.scheduler.enabled`
permanecem desativados na configuração padrão do projeto. As credenciais reais
continuam exclusivamente em `MKOP_DB_USERNAME` e `MKOP_DB_PASSWORD`; `ddl-auto=none`
e a habilitação explícita de migrações foram preservados.

Execute `scripts/test-with-local-postgres.ps1` para a suíte completa em outro banco
descartável, independente desta demonstração.

Verificação de 25/10/2026 após o recorte da Coordenação: 113 testes Java e 9 testes JavaScript aprovados, além da
conferência visual das três centrais, formatos de prévia e revogação de uma sessão
com página aberta. Os acessos definidos para a demonstração estão descritos acima
e são separados dos integrantes fictícios usados no QA. O ambiente é persistente:
novas limpezas de `.local/demo` exigem nova solicitação explícita do usuário.

## Preparação da conexão Instagram — 26/10/2026

A Direção agora consulta a ação **Conexão** na aba **Perfis Instagram**. O ambiente
HTTP local mostra que a Meta ainda não está configurada, sem pedir tokens ou senha
Instagram. O código de OAuth e armazenamento cifrado foi verificado com respostas
de teste; habilitar a conexão real ainda requer retorno HTTPS, segredos injetados
no servidor e validação controlada do protocolo. Consulte
[Conexão oficial com Instagram](instagram-connection.md).

Foram aprovados 152 testes Java e 13 testes JavaScript. A conferência da nova tela
usou `localhost:8089`, com outra base de QA e sem compartilhamento da sessão da
demonstração principal. Não houve reset do ambiente de uso. Os envios seguem simulados.
