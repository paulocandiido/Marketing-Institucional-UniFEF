# UniFEF Comunica

**Gestão de publicações**

Política atual: **sem aprovação obrigatória da Direção**, inclusive para o
institucional. Solicitações da Coordenação exigem aprovação apenas para outros
cursos, pelo coordenador de cada destino. O Marketing habilitado executa os envios.
[Regras e possibilidade de retorno futuro](docs/publication-approvals.md).

Para abrir, conferir e manter a versão neste computador:
[guia de conclusão da etapa local](docs/local-completion.md).
Diagnóstico sem alterar dados: `scripts/check-local-demo.ps1`.
Escopo consolidado e condições para a próxima fase:
[fechamento técnico](docs/delivery-status.md).

Nome público da aplicação. A pasta, o artefato Maven, os pacotes Java e as variáveis de ambiente continuam como `mkoperation`/`MKOP_*`. Referência visual e arquivos oficiais: [identidade da UniFEF Comunica](docs/visual-identity.md).

Recebimento móvel e uso de Fotos/Arquivos: [guia para Android e iPhone](docs/mobile-sharing.md).

Cadastro de pessoas: a Direção gera um [link de ativação](docs/user-onboarding.md), e cada pessoa define a própria senha.

Recuperação de senha: [links gerados e entregues somente pela Direção](docs/password-recovery.md). O envio fica desativado até configurar um remetente/SMTP autorizado; links continuam de uso único e a troca encerra sessões antigas.

Melhorias de [Minha conta, chave de emergência, avisos internos e backups automáticos](docs/account-and-operations.md).

Correções de segurança e manutenção da VPS: [implementação e atualização protegida](docs/security-fixes.md).
Senha mínima de oito caracteres; segundo fator opcional.
Revisão do PostgreSQL, armazenamento e acesso direto ao banco:
[diagnóstico e manutenção protegida](docs/database-security.md).

Aperfeiçoamento aprovado: [agenda, biblioteca, revisão e busca](docs/product-improvements.md),
[segundo fator e confirmação de identidade](docs/security-and-mfa.md),
[recuperação de desastre](docs/disaster-recovery.md), [monitoramento](docs/monitoring.md)
e [roteiro de validação](docs/acceptance-and-accessibility.md).
Modelos sem credenciais: [cursos, integrantes e resultados](docs/templates/README.md).
Lista dos 32 cursos enviada em 11/11: [cadastro na VPS e vínculo com Instagram](docs/course-catalog.md).
Direção e Marketing podem [cadastrar perfis Instagram](docs/instagram-account-registry.md); gestão de conexões permanece com a Direção.
O acesso técnico fica separado da equipe, com [gestão pela Direção e auditoria preservadas](docs/technical-accounts.md).

Estado dos testes reais e encaminhamento da primeira versão:
[teste Instagram](docs/instagram-live-test.md) e
[pendências para o piloto](docs/release-readiness.md).
Preparação existente: [servidor Windows](docs/windows-self-hosting.md).
Apresentação online na VPS Linux; próximos passos para 10/11 no
[ensaio Instagram Linux](docs/linux-instagram-test.md). Modo de integração dos dois
perfis ativado após backup verificado; OAuth e envios nessa VPS ainda pendentes.
Na Direção, a aba [Atividade](docs/audit-activity.md) permite consultar a auditoria.
Limpeza única autorizada para a apresentação, preservando o acesso pessoal:
[preparação e conferência da base](docs/presentation-reset.md).
Vídeos MP4 agora podem ser preparados como **Reel**: [requisitos e configuração](docs/video-reels.md).
Fotos e vídeos são ajustados antes da revisão: [preparação de mídia e atualização da VPS](docs/media-preparation.md).

## Primeira versão navegável (local)

Na raiz do projeto, execute no PowerShell:

```powershell
.\scripts\start-local-demo.ps1
```

Abra [UniFEF Comunica local](http://127.0.0.1:8088). Em um banco vazio, defina seu nome,
e-mail, usuário e senha para criar a conta inicial da Direção. Não há senhas padrão
embutidas. Os acessos solicitados para a demonstração estão no guia abaixo.
Cada integrante entra com seu login pessoal e acessa sua central: Marketing,
Direção ou Coordenação.

A demonstração usa um PostgreSQL separado, apenas em loopback, com dados locais
preservados entre reinícios. O serviço PostgreSQL e o banco real `mkoperation`
não são usados. Todos os envios são identificados como simulações; nenhum
conteúdo é publicado no Instagram.

Para encerrar:

```powershell
.\scripts\stop-local-demo.ps1
```

Consulte [Primeira versão navegável](docs/local-workspace.md) para explorar usuários,
permissões, rascunhos, aprovações por destino, agendamento e falhas simuladas.
A interface HTML/CSS/JavaScript é servida pelo próprio Spring Boot.

## IntelliJ IDEA

### Classes com imports vermelhos no IntelliJ

No IntelliJ IDEA 2025.2, a importacao pelo wrapper Maven 3.10.0 apresentou
`Guice/MissingImplementation`, embora a compilacao pelo terminal funcionasse.
O ajuste local verificado em 26/10/2026 foi selecionar **Bundled (Maven 3)**
(3.9.9 nesta instalacao) em **Settings > Build, Execution, Deployment >
Build Tools > Maven > Maven home path** e recarregar o projeto Maven.
O Java permanece 17 e o wrapper do projeto continua inalterado para o terminal.

## Conexao com PostgreSQL

Requer Java 17, PostgreSQL em execucao e banco `mkoperation` ja criado.
JPA e o driver PostgreSQL ja estao declarados no `pom.xml`.

Configure as variaveis no ambiente do processo Java ou na execucao da IDE:

| Variavel | Uso |
| --- | --- |
| `MKOP_DB_URL` | Opcional. Padrao: `jdbc:postgresql://localhost:5432/mkoperation` |
| `MKOP_DB_USERNAME` | Obrigatoria. Usuario dedicado da aplicacao |
| `MKOP_DB_PASSWORD` | Obrigatoria. Senha do usuario do banco |

Use um usuario dedicado existente com somente as permissoes necessarias no banco.
Evite o superusuario `postgres`; nao conceda privilegios de superusuario ou de
criacao de bancos e usuarios. A configuracao padrao mantem migracoes desativadas
e nao altera o esquema automaticamente (`ddl-auto=none`). O perfil `local-demo`
aplica as migracoes somente no cluster separado da demonstracao.

Para conexoes remotas, use TLS com verificacao do certificado e do servidor:
`jdbc:postgresql://servidor:5432/mkoperation?sslmode=verify-full`.
Configure uma autoridade certificadora confiavel, usando `sslrootcert` na URL
quando necessario. O padrao local nao exige TLS.

### Executar no PowerShell

Leia a senha sem coloca-la no historico do terminal:

```powershell
$env:MKOP_DB_USERNAME = 'mkoperation_app'
$dbCredential = Get-Credential -UserName $env:MKOP_DB_USERNAME -Message 'Credenciais do PostgreSQL'
$env:MKOP_DB_PASSWORD = $dbCredential.GetNetworkCredential().Password
try {
    .\mvnw.cmd spring-boot:run
} finally {
    Remove-Item Env:MKOP_DB_PASSWORD -ErrorAction SilentlyContinue
    Remove-Variable dbCredential -ErrorAction SilentlyContinue
}
```

Substitua `mkoperation_app` pelo usuario autorizado no seu banco. Em producao,
injete as credenciais pelo gerenciador de segredos do ambiente. Nao versione
credenciais.

### Configuração pelo arquivo local

Em uma cópia nova, copie `.env.example` para `.env` na raiz e preencha as
variáveis da instância. Para usar esse arquivo ao iniciar a aplicação pelo
PowerShell, execute na raiz do projeto:

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.arguments=--spring.config.import=file:./.env[.properties]'
```

O arquivo usa o formato Java properties. Escreva os valores sem aspas, use
`/` em caminhos do Windows e duplique barras invertidas literais. O modelo
mantém o provisionamento inicial e o envio de e-mail desativados.

O `.env` preparado na máquina de origem também guarda cópias dos registros
locais do laboratório, da chave MFA da demonstração e do perfil SSH. Os campos
secretos dos registros CLIXML mantêm a criptografia DPAPI do Windows. Para
recriar os arquivos esperados pelos scripts usando a mesma conta do Windows,
execute `.\scripts\restore-local-credentials.ps1`. O perfil SSH aponta para a
chave privada existente. As senhas dos usuários cadastrados ficam como hashes
no banco. As credenciais de produção são administradas na própria instalação.

### Validar

Execute `.\mvnw.cmd test` para os testes unitarios. Os testes de integracao,
incluindo `contextLoads`, exigem explicitamente um PostgreSQL de teste isolado,
conforme instrucoes abaixo. A conexao autenticada com o banco real `mkoperation`
ainda precisa ser validada localmente com as variaveis de credenciais.

## Base de usuarios e cursos

A base agora inclui autenticacao local por usuario/senha, tres papeis, gestao
de usuarios pela Direcao, vinculos de coordenadores com cursos e auditoria.
Consulte [o contrato da base de acesso](docs/access-foundation.md) para endpoints,
CSRF, criacao do primeiro usuario e limites desta etapa.

Os testes de integracao exigem explicitamente `MKOP_TEST_DB_URL` e o perfil `test`;
nao usam as credenciais nem o banco `mkoperation`. Sem essas variaveis, os testes
de integracao sao ignorados e os testes unitarios continuam executando.

Para validar tudo no Windows com PostgreSQL 17 instalado no caminho padrao:

```powershell
.\scripts\test-with-local-postgres.ps1
```

O script inicia um cluster temporario apenas em loopback/porta livre, cria o
banco `mkoperation_test`, executa `mvnw verify` e encerra/remove o cluster.
Ele nao usa nem modifica o servico PostgreSQL e o banco existentes. O parametro
`-PostgresBin` permite selecionar outra pasta de binarios do PostgreSQL 17.

As migracoes ficam desativadas por padrao. Para aplicar a migracao no banco
escolhido pelo operador, e necessario definir `MKOP_DB_MIGRATIONS_ENABLED=true`.
`ddl-auto=none` e as variaveis de credenciais existentes foram preservados.

## Cadastro de perfis Instagram

O cadastro interno de perfis inclui vinculo com curso, distincao do oficial FEF,
consulta e alteracoes conforme o papel, auditoria e controle de versao.
Perfis sem autorização permanecem `NOT_CONNECTED`. OAuth está implementado e
desativado por padrão; a conexão real foi validada somente no laboratório autorizado.
O contrato esta em [Cadastro de perfis Instagram](docs/instagram-account-registry.md).
Consulte [Conexão oficial com Instagram](docs/instagram-connection.md) para o novo
fluxo, variáveis de ambiente, retorno HTTPS e limites antes do teste real.
O [laboratório de publicação real](docs/instagram-live-test.md) usa outra instância,
banco e senha forte; não expõe nem reutiliza as credenciais da demonstração 8088.
As migracoes sao verificadas no banco de testes isolado e aplicadas pelo perfil
local somente ao banco proprio da demonstracao. O banco real permanece preservado.

## Publicacoes e simulacao local

A interface inclui Post, Story e carrossel com imagens, legenda por perfil,
aprovacoes vinculadas a destino/versao e confirmacao antes de enviar ou agendar.
O agendador local revalida as condicoes no momento da execucao. Falhas sao
mostradas por destino; resultados desconhecidos exigem reconciliacao e sucessos
nao sao reenviados.

"Pode publicar" e separado do acesso a conta. Somente a Direcao
pode definir essa permissao; a Direcao continua responsavel pela revogacao global
de acesso. A aprovacao institucional permanece desativada na politica atual.

A Coordenacao solicita publicacoes com imagens ao Marketing, responde somente
as aprovacoes encaminhadas para seus cursos e consulta a aba Publicados do curso.
O historico local mostra somente simulacoes concluidas nesses cursos. O Marketing
encaminha as aprovacoes por destino e executa os envios autorizados.

A migracao V3 prepara esses fluxos; V6 prepara OAuth e V9 admite Reels MP4.
A demonstracao continua exclusivamente simulada, com resultados `SIMULATED` e
sem comprovante real. O laboratorio separado possui publicacao real controlada;
seus resultados estao no guia de teste Instagram. V10/V11/V12 acrescentam ativacao,
recuperacao e protecao da conta. MFA e opcional; WhatsApp continua pendente.

Verificacao adicional da interface, quando Node estiver disponivel:

```powershell
node --test scripts/ui.test.mjs
```


