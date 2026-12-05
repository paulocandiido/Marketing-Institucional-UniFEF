# Base de acesso do MKOperation

Decisão de 25/10/2026: autenticação local por usuário e senha. SSO institucional
foi adiado. A identificação local não depende do RA ou da senha do portal FEF.
Java 17, Spring Boot 4.1.2 e o pacote base permanecem os mesmos.

Evolução aprovada em 30/10/2026: a interface de Novo usuário usa [cadastro por link de ativação](user-onboarding.md). A Direção define a área, os cursos e as permissões; a pessoa escolhe a própria senha. O contrato administrativo anterior é preservado para compatibilidade, mas não é o formulário atual.

## Modelo e autorização

- `User`: nome, username único normalizado, e-mail único, hash BCrypt custo 12,
  papel, status ativo e revisão de acesso. Senhas e hashes não aparecem nos DTOs.
- `Role`: `MANAGEMENT` = Direção, `MARKETING` = Marketing,
  `COORDINATION` = Coordenação. Há um papel por usuário nesta base.
- `Course` e `UserCourse`: cursos e vínculos dos coordenadores, sem lista fixa.
- `AuditLog`: criação de usuários/cursos, mudança de status, vínculos e login.
  O banco rejeita UPDATE, DELETE e TRUNCATE da auditoria; o operador do banco
  continua responsável por administrar suas permissões e privilégios.

Somente Direção cadastra usuários/cursos e altera status/vínculos. Marketing
consulta cursos. Coordenação só consulta seus cursos ativos, inclusive quando
tenta acessar diretamente outro identificador. As decisões usam o usuário
autenticado e o banco; dados do cliente não atribuem poderes ao solicitante.

## Endpoints

| Método e caminho | Uso |
| --- | --- |
| `GET /api/auth/csrf` | Obter token CSRF e cookie de sessão |
| `POST /api/auth/login` | Formulário `application/x-www-form-urlencoded`: `username` e `password` |
| `POST /api/auth/logout` | Encerrar sessão |
| `GET /api/me` | Pessoa autenticada, papel e cursos vinculados |
| `GET /api/users` | Listagem paginada, exclusiva da Direção |
| `POST /api/users` | Direção cria usuário com `name`, `username`, `email`, `role`, `password` |
| `PATCH /api/users/{id}/status` | Direção envia `{"active": false}` ou `true` |
| `PUT /api/users/{id}/courses` | Direção substitui vínculos por `{"courseIds": [...]}` |
| `GET /api/courses` | Cursos visíveis para a pessoa, paginados |
| `GET /api/courses/{id}` | Curso dentro do escopo autorizado |
| `POST /api/courses` | Direção cadastra curso com `{"name": "..."}` |

Listagens aceitam `page`, `size` (máximo 100) e ordenação por campos permitidos.
Senhas novas devem ter ao menos **8 caracteres Unicode** e no máximo 72 bytes UTF-8
(decisão de Paulo em 09/11/2026, mantendo 2FA opcional);
entradas maiores são rejeitadas, sem truncamento. Por decisão de Paulo em
08/11/2026, username aceita também espaço entre nome e sobrenome, além de letras
ASCII, números, ponto, sublinhado e hífen (3 a 100 caracteres). Cadastro e login
convertem para minúsculas, removem espaços das extremidades e reduzem espaços
consecutivos a um. Assim, `Guilherme   Moraes` identifica `guilherme moraes`;
variantes de caixa/espaçamento não criam outra conta nem outra quota de tentativas.
Tabs, quebras de linha internas e outros caracteres continuam rejeitados no
cadastro. Os logins existentes, como `paulo.candido`, permanecem iguais. Essa regra
é dos usuários da Central; nomes de perfis Instagram mantêm a validação própria.

O cliente deve manter o cookie recebido, consultar `/api/auth/csrf` e enviar o
token no cabeçalho indicado por `headerName` em cada operação de escrita,
inclusive login e logout. Após login, consultar um token novo. Login válido e
logout retornam 204; ausência de autenticação retorna 401, falta de permissão
ou CSRF retorna 403, duplicidade retorna 409 e excesso de tentativas retorna 429.
São permitidas 10 tentativas por conta e por endereço em uma janela de 5 minutos,
contando inclusive tentativas bem-sucedidas. O controle é local a cada instância;
limitação distribuída e política institucional de bloqueio são etapas futuras.

Sessões expiram após 30 minutos de inatividade. O cookie é HttpOnly e SameSite=Lax.
Em ambiente HTTPS, definir `MKOP_SESSION_COOKIE_SECURE=true`. O padrão permite
desenvolvimento local em HTTP. Não habilitar logging de corpos de login/usuários.

## Revogação

Cada requisição autenticada revalida usuário ativo e revisão de acesso no banco.
Desativação/reativação incrementam essa revisão e invalidam as sessões conhecidas
nesta instância após commit. Mesmo uma sessão de outra instância ou uma cópia
antiga perde acesso na requisição seguinte e não volta a funcionar após reativação.
O novo login consulta novamente o status. Alterações de vínculo de curso também
são lidas no servidor a cada operação.

O frontend ainda não foi implementado: deverá reagir ao 401 limpando a interface
e direcionando ao login. Não há envio de logout visual a páginas abertas nesta etapa.

## Migração e primeiro acesso

A migração `V1__create_access_foundation.sql` cria somente as quatro tabelas da
base e a proteção de auditoria, sem dados iniciais. Flyway está desativado por
padrão. Definir `MKOP_DB_MIGRATIONS_ENABLED=true` aplica a migração ao banco
apontado por `MKOP_DB_URL` no próximo início. Não há baseline automático de
esquemas preexistentes nem comando de limpeza habilitado. `ddl-auto=none` permanece.

O primeiro usuário deve ser provisionado explicitamente, somente com a tabela
de usuários vazia, usando estas variáveis no processo da aplicação:

- `MKOP_BOOTSTRAP_ENABLED=true`
- `MKOP_BOOTSTRAP_NAME`
- `MKOP_BOOTSTRAP_USERNAME`
- `MKOP_BOOTSTRAP_EMAIL`
- `MKOP_BOOTSTRAP_PASSWORD` (fornecida apenas localmente por prompt seguro ou secret manager)

Com as variáveis de banco já configuradas, use o PowerShell para ler a senha de
provisionamento sem registrá-la no histórico:

```powershell
$initialSecret = Read-Host 'Senha do primeiro usuario da Direcao' -AsSecureString
$initialCredential = [PSCredential]::new($env:MKOP_BOOTSTRAP_USERNAME, $initialSecret)
$env:MKOP_BOOTSTRAP_PASSWORD = $initialCredential.GetNetworkCredential().Password
try {
    .\mvnw.cmd spring-boot:run
} finally {
    Remove-Item Env:MKOP_BOOTSTRAP_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:MKOP_BOOTSTRAP_ENABLED -ErrorAction SilentlyContinue
    Remove-Variable initialSecret, initialCredential -ErrorAction SilentlyContinue
}
```

O provisionamento grava hash, papel MANAGEMENT e auditoria. Recusa execução se
já houver qualquer usuário, sem sobrescrever registros. Desative o bootstrap
nas próximas execuções. Não há senha padrão, cadastro público ou recuperação de
senha automática. A política para recuperar acesso caso todas as contas da
Direção sejam desativadas ainda precisa ser definida; o bootstrap não é um reset.

## Testes isolados

`scripts/test-with-local-postgres.ps1` usa binários do PostgreSQL 17 para criar um
cluster descartável em pasta temporária, disponível somente em loopback e porta
livre, com autenticação trust restrita a esse cluster sem dados institucionais.
O script executa `mvnw verify`, encerra o servidor e remove apenas a pasta que criou.
Não reinicia serviços existentes nem usa credenciais reais.

Também é possível configurar um PostgreSQL de teste próprio com `MKOP_TEST_DB_URL`,
`MKOP_TEST_DB_USERNAME` e `MKOP_TEST_DB_PASSWORD`. A URL deve apontar a loopback,
com porta explícita, banco com nome `mkoperation_test*` e sem parâmetros na URL.
Os testes Spring usam schema `access_test`; os testes JDBC de migração criam e
removem schemas aleatórios. Todos esses dados são exclusivamente de teste.
Sem a URL explícita, testes de integração são ignorados; testes unitários rodam.

Esta etapa não publica conteúdo, não conecta contas Instagram e não implementa
as permissões granulares do Marketing, alteração de papéis pela API, MFA ou frontend.
