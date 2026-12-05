# Aperfeiçoamento aprovado — 31/10/2026

Paulo aprovou integralmente os itens abaixo. Preservar as três centrais, escopos
por curso, versões, aprovações, dados e a separação entre demonstração e Meta real.
Não inclui exclusão, contratação de hospedagem ou novas publicações externas.

| Item | Entrega e critério |
| --- | --- |
| Editor | Aviso de alterações não salvas em navegação, logout e fechamento |
| Agenda | Consulta completa e paginada por período, perfil e situação |
| Biblioteca | Reutilizar mídia autorizada, com busca e prévia, sem expor outro curso |
| Duplicação | Novo rascunho independente, sem copiar aprovações ou confirmação |
| Pendências | Explicar próximo responsável e ação por destino |
| Conferência | Mídia, legenda de cada perfil, formato e horário antes de confirmar |
| Revisão | Comentários vinculados ao destino e à versão, auditados |
| Busca | Título/legenda/responsável/perfil/período/situação e paginação no servidor |
| Retorno | Preservar filtros e página durante a sessão, sem persistir segredos |
| Upload | Progresso acessível e limites/erros claros |
| Conexão | Aviso interno de autorização próxima do vencimento |
| Relatório | Resultados por destino, autor do envio e comprovante real/local distinto |
| Segurança | Segundo fator e reautenticação antes de ações sensíveis |
| Desastre | Exportação cifrada portável e restauração em base separada |
| Retenção | Proposta de política, inventário e controles sem apagar conteúdo |
| Monitoramento | Saúde do agendador e falhas, sem exposição pública de dados |
| Validação | Roteiro das três áreas, celular e acessibilidade |
| Cadastros | Modelo para lista oficial e conferência dos vínculos/permissões |

Paulo informou que ainda não dispõe de destino externo de backup nem de lista
oficial/pessoas para validação. Preparar exportação protegida, roteiro de
restauração, modelo de cadastro e testes. Não inventar responsáveis ou declarar
validação institucional concluída. Nenhuma credencial deve constar dos modelos.

## Entrega implementada

- **Editor:** proteção de alterações não salvas na navegação, logout e fechamento;
  durante upload/salvamento, o formulário aguarda o resultado. Progresso de envio
  separado da fase de validação, com mensagem de falha sem afirmar que houve sucesso.
- **Consultas:** agenda, biblioteca e relatório acessíveis dentro de Publicações
  para o Marketing; Direção tem atalhos de agenda/relatório. A Coordenação conserva
  somente suas três abas e usa a biblioteca no editor. Consulta completa percorre
  as páginas autorizadas antes de filtrar/ordenar/paginar, sem limitar a busca aos
  conteúdos carregados no navegador. Agenda reconhece apenas confirmações realmente
  agendadas, incluindo as suspensas/concluídas, sem misturar envios imediatos.
- **Busca e retorno:** título/legenda/responsável, curso/@perfil, situação, período
  e formato; filtros, página e posição da lista ficam somente em memória durante
  a sessão e são limpos ao sair. Relatório identifica simulação, responsável e
  resultado confirmado; comprovante é aberto no detalhe existente.
- **Biblioteca e cópia:** mídias de conteúdos autorizados, sem duplicar armazenamento
  antes do salvamento. O servidor revalida acesso e revisão da mídia ao reutilizar.
  Duplicação cria rascunho separado e não transfere aprovações, confirmação,
  agendamento ou recibos; Coordenação duplica somente as próprias solicitações.
- **Revisão:** comentários por destino/versão, autoria e data, com histórico das
  versões anteriores do mesmo destino, paginação e auditoria. Comentário não muda
  aprovação. A conferência de envio reúne ordem das mídias, legendas específicas,
  perfis, versão e horário, mantendo a confirmação e as regras do servidor.
- **Pendências e avisos:** orientação do próximo responsável por destino; aviso
  interno de conexão expirada/precisando renovar ou a menos de sete dias do prazo,
  somente aos papéis com consulta dos perfis. Não houve mensagem externa.
- **Segurança:** TOTP opcional por pessoa, chave cifrada e códigos de recuperação
  de uso único; reautenticação de cinco minutos, ligada à sessão e revisão de acesso,
  para operações sensíveis. Adesão ocorre pela própria pessoa em Minha conta;
  nenhuma conta existente foi inscrita automaticamente. [Guia](security-and-mfa.md).
- **Operação:** monitor do ciclo do agendador e filas atrasadas na proteção dos
  dados/avisos da Direção; verificador e tarefa local de disponibilidade. Exportação
  portável cifrada com senha própria e preparação de restauração sem sobrescrever
  bancos. [Monitoramento](monitoring.md), [desastre](disaster-recovery.md).
- **Privacidade e uso institucional:** inventário/proposta de retenção sem descarte
  automático, modelos de cadastro e roteiro das três áreas/celular/teclado.
  [Retenção](privacy-and-retention.md), [modelos](templates/README.md),
  [validação](acceptance-and-accessibility.md).

## Verificações

- Suíte completa: **291 testes Java**, sem falhas/erros/ignorados, com PostgreSQL 17
  temporário e Java 17. Após dois ajustes finais de agenda/reautenticação, **43 testes
  afetados** novamente aprovados, incluindo dois casos novos. Não somar essas
  execuções como testes distintos: a coleção atual tem **293 casos Java**.
- **82 testes JavaScript** aprovados. Ferramenta de backup portável: **seis testes
  sintéticos** (restauração, corrupção, truncamento, senha incorreta, ordem dos
  blocos e cabeçalho). Scripts PowerShell conferidos sintaticamente.
- QA separado `qa-workspace32`: agenda, biblioteca no editor, cópia como rascunho,
  proteção ao sair/continuar editando, confirmação com reautenticação e resultado
  simulado, comentário da Direção sem aprovar automaticamente, MFA disponível para
  adesão e saúde dos workers. Coordenação com três abas, somente destinos do seu
  curso, filtro preservado após abrir/voltar e celular de 390 px sem alargar a página.
  Corrigidos conflito de modais sucessivos e contenção da tabela no layout móvel.
- Capturas locais em `.local/audit-review/workspace-agenda.png`,
  `workspace-review-comments.png` e `workspace-coordination-mobile.png`. Contas e
  conteúdos eram fictícios; QA encerrado e sua credencial temporária removida.

## Atualização local conferida

Demonstração em `http://127.0.0.1:8088/` atualizada com o pacote validado. Antes da
troca, novo backup cifrado e restauração descartável; após a troca, **19 tabelas
anteriores sem alterações** e hash do JAR em execução igual ao validado. As três
migrações aditivas foram aplicadas somente à base isolada local. Usuários, senhas,
vínculos, conteúdos e comprovantes anteriores preservados; banco principal e
laboratório Meta não foram alterados.

Novo backup posterior restaurou **23 tabelas**, com **22 duráveis comparadas** e
`worker_heartbeats` incluída no dump/restauração, explicitamente fora da comparação
contra a fonte em movimento. Chave MFA protegida também incluída. Nenhuma conta
existente foi inscrita no segundo fator automaticamente. APIs de workspace,
segurança pessoal e saúde continuam negando requisições anônimas (401).

Tarefa **UniFEF Comunica - Disponibilidade demo** instalada a cada cinco minutos,
conferida por execução manual da tarefa: Ready, último resultado 0 e estado
AVAILABLE atualizado. Usa usuário atual, janela oculta, execução não interativa e
permite a verificação leve também na bateria, sem alterar políticas de segurança.

## Limites e dependências externas

Hospedagem/piloto e exclusão seguem adiados. TOTP exige adesão e guarda dos códigos
pela própria pessoa; a política institucional de obrigatoriedade/recuperação ainda
deve ser validada. A exportação está preparada e seu algoritmo foi testado, mas
não foi escolhida mídia externa nem realizado ensaio integral em outra máquina.
Lista real, aceite pelos funcionários e períodos institucionais de retenção
dependem dos responsáveis. Esses passos não foram declarados concluídos.

Consultas secundárias priorizam reutilização do controle de acesso existente e
fazem varredura paginada autorizada; para volume histórico grande, medir e otimizar
com consulta SQL indexada sem perder o recorte por curso. O monitor local depende
de computador ligado/usuário conectado e não substitui monitoramento externo.
Heartbeat é restaurado no backup, mas sua comparação com a fonte em movimento é
excluída explicitamente no manifesto; dados duráveis continuam comparados.

## Fechamento local — 02/11/2026

Guia resumido: [operação neste computador](local-completion.md). Demonstração
reiniciada com os dados preservados; novo backup restaurado antes da inicialização
e outro pela tarefa diária. As 22 tabelas duráveis conferiram sem alterações.
Backup e monitor terminaram Ready/resultado 0. A tarefa de backup passou a permitir
execução na bateria, mantendo horário, usuário e menor privilégio.

Novo diagnóstico `scripts/check-local-demo.ps1`, somente de leitura, conferiu oito
itens com resultado OK em PowerShell 5 e 7. Casos sintéticos detectaram aplicação
ausente, arquivo cifrado alterado, snapshot ausente e backup atrasado. O monitor
também rejeita respostas de outro serviço/modo e tipos inválidos, em quatro
cenários sintéticos sem rede. Logs e resultados em `.local/finalization-20261102-*`.

Os 82 testes JavaScript passaram novamente e 28 scripts PowerShell foram
conferidos sintaticamente. Sem alteração Java/SQL, os relatórios Java existentes
permanecem com 293 casos aprovados; essa suíte não foi repetida. Nenhuma cópia
externa, cadastro oficial, adesão MFA ou publicação real foi realizada.

## Destinos no editor — 04/11/2026

No editor de publicação/solicitação, **Todos** e **Selecionados** permitem escolher
os perfis e depois revisar somente os destinos marcados. Busca aceita nomes sem
acentos, múltiplas palavras e @. Buscar ou alternar a visualização não altera o
rascunho nem marca alterações não salvas.

Com uma busca, **Selecionar resultados** marca somente os perfis encontrados;
**Desmarcar resultados** também se limita à seleção visível. Destinos fora da
busca conservam seleção, legenda personalizada e pedido de aprovação. Sem busca,
em Todos, as ações continuam abrangendo todos os destinos autorizados retornados
pelo servidor. A contagem informa quantos perfis estão selecionados no total.

**Personalizar legenda** fica recolhido quando não há texto específico; legendas
já personalizadas aparecem abertas ao carregar. O campo vazio mantém a legenda
principal. Aprovação da Direção para o oficial e encaminhamento do Marketing para
solicitações da Coordenação continuam explícitos. Nenhuma regra, permissão,
contrato de salvamento ou dado existente foi alterado.
