# Banco de dados: proteção, armazenamento e manutenção

**Estado atual: concluído e conferido na VPS em 14/11/2026, às 15:56 UTC.**
PostgreSQL 17.12; serviço usando `unifef_runtime` sem poderes administrativos;
proprietário histórico sem LOGIN; banco acessível ao serviço somente em loopback,
com bloqueio de outros bancos. Seu usuário e os 32 cursos foram preservados.
HTTPS e aplicação responderam após a manutenção; consultas sem login de usuários,
auditoria e publicações retornaram 401, e a porta PostgreSQL não estabeleceu
conexão pela Internet. Comprovantes em `.local/vps-access/database-security-success.json`,
`database-public-check-final.json` e `database-security-local-check.json`.
As seções abaixo conservam o diagnóstico inicial e a retomada da primeira tentativa.

## Conferência real de 14/11/2026

O proprietário executou o diagnóstico de leitura na VPS. Relatório recebido em
14/11/2026 às 15:04 UTC, sem valores de senhas, tokens, nomes, e-mails ou mídias:
`.local/vps-access/database-read-report.json`.

- PostgreSQL **17.11**, ouvindo somente `127.0.0.1:5432`. Firewall ativo, entrada
  negada por padrão e liberação somente de SSH, HTTP e HTTPS.
- Credenciais e chaves em arquivos `0600`, dentro de diretórios `0700` de root;
  diretório do PostgreSQL e pasta de backups também `0700`.
- `fsync`, `full_page_writes` e `synchronous_commit` ativos. Nenhuma constraint
  não validada, trigger desabilitada ou migração marcada como falha na consulta.
- Uma conta ativa da Direção, 32 cursos, nenhum perfil Instagram, publicação ou
  mídia. Os hashes de senha persistidos têm formato BCrypt. Não foram consultados
  seus valores, nem feitas tentativas de login online.
- Nenhuma permissão de tabela concedida a `PUBLIC`. Bootstrap e migrações
  automáticas desativados. A auditoria possui trigger que proíbe mutações.

Às 15:37 UTC, três consultas externas sem login (`/api/users`, `/api/audit` e
`/api/publications`) retornaram 401. Uma conexão TCP externa a 5432 não foi
estabelecida. O teste foi pequeno, sem autenticação, força bruta ou carga;
evidência em `.local/vps-access/database-public-check.json`.

**Achado:** o serviço ainda usa o proprietário `unifef_preview`. Mesmo sem ser
superusuário, o proprietário pode alterar e destruir estruturas, inclusive retirar
a proteção da auditoria. Seu privilégio CONNECT também alcança uma base antiga
preservada pela limpeza. A [documentação do PostgreSQL sobre privilégios](https://www.postgresql.org/docs/17/ddl-priv.html)
explica que poderes de proprietário não são eliminados por um simples REVOKE.

**Atualização necessária:** a série 17 recebeu a versão **17.12 em 12/11/2026**,
com correções de segurança. A atualização permanece na série 17, sem troca de
versão principal. [Notas oficiais](https://www.postgresql.org/docs/17/release-17-12.html).

## Correção preparada

`scripts/secure-linux-database.ps1` realiza backup novo cifrado, confere restauração
em banco descartável e a cópia no PC; depois inicia a manutenção. Não execute
publicações nem envie arquivos enquanto ela estiver em andamento.

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\secure-linux-database.ps1"
```

Informe a frase da chave SSH somente nos prompts. Para o backup, escolha uma senha
exclusiva com pelo menos 16 caracteres e guarde-a. Isso não altera a senha do site,
cujo mínimo continua oito caracteres; o segundo fator continua opcional.

A manutenção:

1. Verifica identidade da VPS, JAR instalado, cluster, configuração, backup de até
   duas horas e ausência de envios/agendamentos reais. Usa a mesma trava das
   outras operações administrativas.
2. Para a aplicação e atualiza `postgresql-17`, `postgresql-client-17`, `libpq5` e
   dependências necessárias; exige candidato 17.12 ou posterior da série 17 e verifica a versão
   efetiva. Não faz `pg_upgrade`, troca de Java, limpeza ou restauração da base ativa.
3. Conserva `unifef_preview` como proprietário **sem LOGIN**. Cria o usuário de
   serviço `unifef_runtime`, sem superusuário, criação de bancos/papéis, bypass de
   RLS ou associação a outro papel. A credencial existente é reaproveitada por
   verificador SCRAM dentro do PostgreSQL; não é exportada.
4. Concede ao serviço as operações necessárias nas tabelas conhecidas. Auditoria
   recebe somente SELECT/INSERT; histórico Flyway, somente SELECT. Retira CREATE,
   TEMP, TRUNCATE e poderes de proprietário. Não concede privilégios automáticos
   sobre tabelas futuras desconhecidas.
5. Restringe a autenticação do serviço ao banco ativo por TCP em loopback com
   SCRAM. As conexões desse usuário a outros bancos são rejeitadas. O administrador
   PostgreSQL por socket local é preservado. A [ordem de aplicação do HBA](https://www.postgresql.org/docs/17/auth-pg-hba-conf.html)
   usa a primeira regra correspondente; por isso o bloco é inserido no início.
6. Confere login novo do serviço, negação de outro banco, contagens antes/depois
   das permissões, integridade consultável, JAR preservado e retomada da aplicação.
   Salva relatório sanitizado local e comprovante privado na VPS.

Há uma pausa no site e reinício do serviço PostgreSQL. Se uma etapa falhar, o
roteiro tenta retomar os arquivos e o modo de autenticação anteriores e iniciar a
aplicação. Pacotes já atualizados não são rebaixados. Uma interrupção abrupta da
máquina ou falha do próprio PostgreSQL pode exigir o console administrativo e o
backup: não repetir o instalador inicial nem improvisar restauração na base ativa.

O resultado esperado é **`UNIFEF_DATABASE_SECURITY_APPLIED_OK`**. O relatório
fica em `.local/vps-access/database-security-success.json`. Até receber e conferir
esse comprovante, a correção deve ser tratada como **preparada, não implantada**.

### Retomada da primeira tentativa

A primeira aplicação atualizou o PostgreSQL para 17.12, mas a inicialização do
serviço falhou com indicação de tabelas não encontradas. O `search_path` explícito
`pg_catalog,public` fazia `current_schema()` apontar para `pg_catalog`, interferindo
na validação de esquema do Hibernate. Foi corrigido para `public`: `pg_catalog`
continua sendo consultado implicitamente pelo PostgreSQL. O retorno anterior
também passa a conceder explicitamente USAGE/CREATE ao proprietário histórico,
pois a propriedade das tabelas não garante a propriedade do esquema.

O proprietário executou `scripts/recover-linux-database.ps1` e a retomada foi
confirmada às **15:52 UTC**, com um usuário e os 32 cursos preservados e PostgreSQL
17.12. Essa retomada restaurou o modo anterior; não concluiu o privilégio mínimo.
O relatório está em `.local/vps-access/database-service-recovery.json`.

O teste foi ampliado para iniciar o **JAR real do Spring Boot com o usuário
restrito**, sem fixar artificialmente um esquema no Hikari/Hibernate, validar a
estrutura e consultar a aplicação. Esse cenário passou no PostgreSQL temporário.
A correção pode ser reaplicada após a retomada confirmada com
`scripts/secure-linux-database.ps1 -UseVerifiedBackup`: exige o comprovante de
recuperação correspondente e o mesmo backup cifrado/restaurado/copiado, com até
duas horas. Não dispara outro backup nem reduz sua validação na VPS. Enquanto não
receber o comprovante final, a separação deve continuar marcada como pendente.
**Comprovante posterior recebido e conferido às 15:56 UTC:** a reaplicação corrigida
terminou com `UNIFEF_DATABASE_SECURITY_APPLIED_OK`. As permissões estão restritas,
o bloqueio de outro banco foi confirmado e os indicadores consultados de
integridade permaneceram sem inconsistências. Não é necessário executar novamente
os roteiros de manutenção ou recuperação desta entrega.

## O que cada acesso significa

Marketing e Coordenação acessam os dados somente por meio da aplicação e de suas
regras de autorização. Ser usuário do site não cria usuário PostgreSQL nem entrega
a senha do banco. A Direção administra os cadastros pela Central; administração
direta do PostgreSQL exige acesso administrativo da VPS. O serviço também precisa
de acesso direto para ler e gravar, mas passa a operar sem poderes de proprietário.

Senhas do site são hashes BCrypt, não senhas recuperáveis. Tokens Meta e segredos
TOTP usam criptografia autenticada na aplicação, com chaves fora do banco. Convites,
links de recuperação e códigos de reserva persistem como hashes. As mídias ficam
em BYTEA, associadas a publicação/revisão/posição e com digest. As regras de acesso
ao download permanecem no backend. Esta manutenção não cria FTP, listagem pública
ou nova rota de arquivos.

Atualização normal do JAR e backup continuam usando os procedimentos anteriores.
A configuração Instagram passa a preservar o usuário de banco já selecionado. O
roteiro de limpeza para apresentação reaplica as permissões no banco candidato
restaurado, antes da troca; **isso não autoriza executar uma nova limpeza**.

## Limites da conferência

O diagnóstico verifica metadados, permissões e indicadores de integridade. Não é
uma prova de ausência de vulnerabilidades nem uma verificação física completa de
todos os índices/páginas. Checksums de página estavam desativados; não foram
habilitados automaticamente nesta manutenção de acesso. A base ativa não tinha
mídias ou conexões Meta, portanto o armazenamento delas foi exercitado com dados
sintéticos nos testes locais, sem publicar no Instagram.

Os backups precisam continuar periódicos, protegidos e com restauração testada.
Um administrador da VPS controla o processo, arquivos e banco; esses controles
não impedem ações de um administrador comprometido. Não houve teste de invasão,
força bruta ou carga contra a VPS.

## Verificações reproduzíveis

```powershell
# Somente testes isolados, sem rede/VPS.
& "C:\Users\prcan\AppData\Local\Python\pythoncore-3.14-64\python.exe" scripts/test-database-security.py
powershell.exe -NoProfile -File scripts/test-database-diagnostic-relay.ps1
powershell.exe -NoProfile -File scripts/test-database-diagnostic-relay.ps1 -Mode security
```

O teste Linux da manutenção roda no WSL em diretórios temporários, com todos os
comandos de APT, PostgreSQL, rede e serviços substituídos por simulações:
`scripts/test-database-maintenance.py`. Não execute o executor de manutenção real
diretamente em um computador de desenvolvimento.
