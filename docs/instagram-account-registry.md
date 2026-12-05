# Cadastro de perfis Instagram

Esta etapa adiciona o cadastro interno dos perfis que serão usados nas campanhas.
Ele guarda metadados e vínculo com curso. Perfis sem autorização retornam
`connectionStatus: "NOT_CONNECTED"`. A primeira etapa OAuth está descrita em
[Conexão oficial](instagram-connection.md), desativada por padrão até configuração
segura e validação real. O cadastro não recebe senha ou token; a autorização é separada.

## Modelo

`InstagramAccount` contém UUID, tipo, curso, username, nome de exibição, estado
ativo, responsável pelo cadastro, data de criação e versão para concorrência.

- `COURSE`: exige um curso existente e ativo no cadastro.
- `INSTITUTIONAL`: identifica o perfil oficial da FEF e não recebe curso.
- O username é único e convertido para minúsculas, informado sem `@` ou URL.
- O limite interno é 100 caracteres ASCII entre letras, números, ponto e
  sublinhado; a disponibilidade, a titularidade e as regras atuais da Meta serão
  verificadas na integração oficial.
- Existe no máximo um registro institucional, inclusive quando inativo. A troca
  de username pode ser feita pela Direção no próprio registro.
- O número de perfis de cursos é configurável. O cadastro permite mais de um
  registro por curso, com usernames distintos, e não fixa o total de contas.
- Tipo e curso são definidos na criação. Atualização de metadados recebe somente
  username, nome de exibição e versão; parâmetros adicionais não reclassificam a conta.

## Permissões

| Papel | Consulta | Cadastro | Alterações de perfis existentes e OAuth |
| --- | --- | --- | --- |
| Direção (`MANAGEMENT`) | Todos os registros | Perfis dos cursos e oficial | Permitido |
| Marketing (`MARKETING`) | Todos os registros | Perfis dos cursos e oficial | Não permitido |
| Coordenação (`COORDINATION`) | Consulta interna dos cursos ativos vinculados à pessoa | Não permitido | Não permitido |

Decisão de Paulo em **11/11/2026**: Marketing também pode cadastrar perfis.
O botão **Cadastrar perfil** aparece nas duas áreas. Informar o @ verdadeiro,
nome de exibição e, para perfil de curso, um curso ativo. Isso não autoriza
publicar, editar/desativar registros existentes ou conectar/desconectar OAuth;
as ações **Gerenciar** e **Conexão** continuam exclusivas da Direção.

A Coordenação não acessa o registro administrativo do perfil oficial nem perfis
de outros cursos. **Decisão aprovada em 25/10/2026:** o coordenador não cadastra,
edita ou desativa perfis, nem possui aba de gestão de perfis nesta etapa. Essa
restrição substitui a permissão inicial de alterar os registros dos seus cursos.
Direção e Marketing registram os perfis; somente a Direção altera os registros
existentes e administra a conexão OAuth. Isso não altera as atribuições atuais
da Coordenação.

Os controles consultam vínculos e status no servidor. Remover um vínculo de curso
ou desativar o usuário passa a impedir novas operações na sessão já existente.
Marketing visualizar um perfil cadastrado não constitui autorização para publicar;
as permissões de publicação e aprovações por destino são verificadas separadamente
no fluxo de publicações descrito em [Primeira versão navegável](local-workspace.md).

O coordenador pode solicitar divulgação com imagens, inclusive em outros cursos;
o Marketing encaminha cada pedido de aprovação e o coordenador de cada destino
decide somente por seu curso. Na política atual, o oficial dispensa aprovação
obrigatória da Direção e o envio é feito por Marketing habilitado. A aba **Publicados do curso** é uma consulta de
destinos concluídos do próprio curso, não uma autorização de administração do
cadastro nem uma conexão ao Instagram.

## Endpoints

Usam a sessão e o CSRF descritos em [Base de acesso](access-foundation.md).

| Método e caminho | Uso |
| --- | --- |
| `GET /api/instagram-accounts` | Listagem paginada dentro do escopo da pessoa |
| `GET /api/instagram-accounts/{id}` | Consultar um registro autorizado |
| `POST /api/instagram-accounts` | Direção ou Marketing: cadastrar perfil, com retorno 201 |
| `PUT /api/instagram-accounts/{id}` | Direção: atualizar username e nome de exibição |
| `PATCH /api/instagram-accounts/{id}/status` | Direção: ativar ou desativar o cadastro local |

Exemplo de corpo de cadastro, com identificador de curso fornecido pelo sistema:

```json
{
  "type": "COURSE",
  "courseId": "UUID do curso existente",
  "username": "perfil_do_curso",
  "displayName": "Nome do curso"
}
```

Para o oficial, usar `type: "INSTITUTIONAL"` e omitir `courseId`. O UUID ilustrativo
acima deve ser substituído por um valor real do ambiente escolhido pelo operador.

Atualização de metadados:

```json
{
  "username": "perfil_do_curso",
  "displayName": "Novo nome de exibicao",
  "version": 0
}
```

Ativação/desativação: `{"active": false, "version": 1}`. Deve-se usar sempre a versão
retornada pela última leitura/operação; se estiver desatualizada, a API retorna
409 e exige recarregar o perfil. Repetir uma mudança de status sem alterar o valor
mantém a versão e não cria auditoria duplicada.

A resposta contém `id`, `type`, `courseId`, `username`, `displayName`, `active`,
`connectionStatus` e `version`. O estado `active` representa a disponibilidade
local do cadastro. A conexão autorizada possui validação própria; ela não concede
permissão de publicação nem transforma o adaptador simulado em publicação real.
Alterar o username ou desativar o cadastro remove sua autorização local, se existir.

Listagens aceitam `page`, `size` (máximo 100) e `sort` para `id`, `username`,
`displayName`, `type`, `active` e `createdAt`. Outros campos de ordenação retornam
400. Ações sem autenticação retornam 401; falta de escopo/CSRF retorna 403;
perfil inexistente retorna 404; duplicidade ou versão desatualizada retorna 409.

## Migração, auditoria e validação

`V2__create_instagram_account_registry.sql` adiciona uma tabela com chaves
estrangeiras, username único, vínculo de curso coerente com o tipo e índice único
parcial para o institucional. A migração V1 e a configuração de conexão foram
preservadas. Flyway continua desativado por padrão; nenhuma migração foi aplicada
ao banco real `mkoperation` nesta etapa.

Cadastro, atualização de metadados e alteração efetiva de status gravam auditoria
com ator, perfil, momento e mudança, na mesma transação. Alterações simultâneas
são protegidas por versão e trava de escrita. A auditoria existente permanece
protegida contra alterações e remoção pelo fluxo da aplicação.

Execute `scripts/test-with-local-postgres.ps1` para validar as migrações, as rotas
e os testes existentes em um PostgreSQL 17 temporário. O script não usa o serviço
nem o banco institucional. Os testes de API usam contas e senhas locais geradas
em tempo de execução, sem publicar no Instagram.

Rascunhos com destinos e legendas, aprovações por versão, confirmação, agendamento
e adaptador simulado foram adicionados sobre esta base. A conexão oficial Meta e
o envio real continuam indisponíveis. O estado atual está em
[Primeira versão navegável](local-workspace.md) e nas seções 15/16 do `AGENTS.md`.
