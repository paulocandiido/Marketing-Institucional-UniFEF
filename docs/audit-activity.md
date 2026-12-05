# Consulta de atividade

Entre com seu acesso da **Direção** e abra **Atividade** no menu lateral.
A tela organiza as ações **por dia**, das mais recentes para as mais antigas.
Cada registro mostra **Horário**, a **Atividade** em destaque e **Quem fez**.
A referência fica logo abaixo da ação, mantendo conteúdo e contexto juntos,
sem acrescentar uma nova central ou coluna separada de Referência.
Referências identificam o tipo: `Usuário: Joao`, `Curso: Sistemas de Informação`,
`Instagram: @curso.sistemas` ou `Publicação: Volta às aulas`.
Nos registros de envio por destino, a publicação também mostra o @ do perfil
revisado para aquele destino. Entradas no sistema mostram somente a ação
**Entrou no sistema**, evitando repetir o contexto de acesso. Quando o evento abrange a publicação inteira,
nenhum perfil individual é atribuído a ele.
Selecione **Hoje**, **Últimos 7 dias**, **Últimos 30 dias** ou **Personalizado**.
Os atalhos e o filtro **Mostrar** atualizam a consulta automaticamente. Em
Personalizado, informe **De** e **Até** e use **Aplicar**. Mostrar permite consultar
todas as atividades, acessos e usuários, publicações, perfis Instagram ou cursos.
O filtro **Pessoa** permite escolher quem realizou as ações ou **Todas as pessoas**.
Combina com período e Mostrar e atualiza automaticamente, voltando à primeira
página. Nome e usuário distinguem homônimos; contas com acesso revogado continuam
selecionáveis, identificadas no seletor. A lista percorre todas as páginas do
cadastro, não apenas os primeiros 100 usuários. Atualizar renova também essa lista.
Contas técnicas, incluindo `paulo.candido`, não aparecem na tela nem no seletor.
Também ficam fora da consulta da equipe os eventos cujo usuário afetado seja uma
conta técnica. Esse filtro é aplicado no servidor, antes de paginar; os registros
originais permanecem íntegros no banco.
O filtro se refere ao **autor da ação**: se a Direção alterar o acesso de Ana,
essa ação pertence à Direção que a executou, mesmo que Ana seja a referência.
Eventos do sistema continuam na opção Todas as pessoas. Não há alteração de acessos
ou de registros ao filtrar; a API aplica `actorId` junto aos demais filtros.
Use **Atualizar**, **Anterior** e **Próxima** quando necessário. A quantidade no
rodapé é somente a desta página, não o total do período. Dentro do resultado
filtrado, cada evento tem sua linha: apenas a data é compartilhada visualmente
pelos registros daquele dia.

O período inicial abrange os últimos 30 dias. Datas e horários seguem Brasília
(`America/Sao_Paulo`), incluindo o dia inicial e o final. A consulta aceita até
366 dias por vez; períodos antigos continuam disponíveis por filtros sucessivos.

Esta consulta é somente leitura. Os registros existentes continuam protegidos
contra alteração e exclusão pelo PostgreSQL. Não há botão de apagar ou editar.
Marketing e Coordenação não têm acesso ao endpoint,
mesmo digitando a URL. A revogação de acesso também bloqueia consultas com sessão
anteriormente autenticada.

`GET /api/audit` aceita `from`, `to`, `category`, `actorId`, `directory`, `page` e `size`.
Categorias da API: `ALL`, `ACCESS`, `COURSE`, `INSTAGRAM`, `PUBLICATION`.
Paginação começa em zero, com 20 itens por padrão e limite de 50. A ordenação é
data decrescente e identificador como desempate. `hasNext` indica continuação.
O filtro opcional `actorId` aplica o mesmo controle exclusivo da Direção.
`directory=TEAM` é o padrão e a opção usada pela tela. A consulta administrativa
explícita `directory=ALL` preserva a conferência completa da auditoria;
`directory=TECHNICAL` consulta somente eventos feitos por contas técnicas ou que
tenham uma delas como usuário afetado. Todas exigem Direção ativa, sem ampliar
acesso para Marketing ou Coordenação. Eventos do sistema continuam na equipe
quando não se referem ao cadastro de uma conta técnica.

A resposta contém apenas identificador do evento, horário e rótulos de exibição.
Não inclui detalhes brutos, e-mail, hash de senha, tokens ou informações da sessão.
Os nomes dos itens/pessoas são os cadastros atuais; itens indisponíveis recebem um
rótulo de indisponibilidade. Não se trata de uma cópia histórica dos nomes.

**Envio real autorizado** significa que houve confirmação de envio/agendamento.
**Destino publicado no Instagram** aparece somente para a confirmação recebida da
Meta. Eventos antigos de autorização que usavam o mesmo nome técnico da confirmação
são interpretados na consulta, sem reescrever o histórico imutável.

A tela principal de abertura das publicações permanece com Situação, Conteúdo e
prévia. A atividade geral fica nesta consulta separada.

## Verificação local

```powershell
.\scripts\test-with-local-postgres.ps1
node --test scripts/ui.test.mjs
```

Os testes de integração usam PostgreSQL temporário isolado. Não realizam envios
ao Instagram nem acessam o banco principal. O perfil de demonstração continua
com envios simulados.
