# Implantação na VPS Linux

Estado em 07/11/2026: acesso root confirmado pelo proprietário no console e no
PowerShell. A identidade ED25519 da VPS foi comparada ao console autenticado;
o registro dedicado está em `.local/vps-access/known_hosts`.

O inventário inicial somente de leitura confirmou Ubuntu 24.04.4 LTS, 3,8 GiB de RAM,
67 GiB de disco (61 GiB livres), SSH na porta 22 e firewall UFW inativo. Java,
PostgreSQL, proxy web e ferramentas de vídeo não foram encontrados no PATH.
O hostname atribuído pela Locaweb resolve para o IP da VPS. Isso ainda não
comprova HTTPS, aplicação implantada ou publicação real.

A primeira execução instalou Temurin 17.0.21, PostgreSQL 17.11 e FFmpeg 6.1.1.
Ela falhou ao reiniciar o novo cluster: `pg_conftool` gravou o IPv4 sem aspas,
produzindo configuração inválida. O diagnóstico confirmou o cluster parado e
UFW ainda inativo. A retomada com o roteiro corrigido validou e iniciou o
PostgreSQL em loopback, mas encontrou outra falha do roteiro: `ufw insert 1`
não aceita essa posição quando não há regras. A retomada com `-Finish` após a
correção concluiu: `UNIFEF_VPS_PREPARED_OK`, UFW ativo/automático, entrada negada,
saída permitida, SSH liberado em IPv4/IPv6 e PostgreSQL somente em `127.0.0.1:5432`.
Uma nova conexão à porta SSH confirmou a mesma identidade depois da ativação.

O proprietário reiniciou a VPS em 06/11. A inspeção posterior confirmou kernel
`6.8.0-147-generic`, novo boot, PostgreSQL 17/main online em loopback, UFW ativo
com SSH permitido e marcador do preparo presente. Sem pendência de reinício no
relatório. As falhas PostgreSQL de 05/11 no journal eram históricas; o serviço
iniciou corretamente em 06/11 às 19:19. Não repetir correções antigas com base
nessas linhas. A inspeção agora limita o journal ao boot atual.

**Aplicação e HTTPS implantados em 07/11/2026.** O proprietário confirmou
`UNIFEF_PREVIEW_DEPLOYED_OK` e conseguiu entrar na Central da Direção com sua
conta pessoal. Endereço temporário atribuído pela Locaweb:
[UniFEF Comunica](https://vps73354.publiccloud.com.br/).

Conferência externa salva em `.local/vps-access/public-preview-check.json`:
HTTPS válido sem ignorar certificado, página e runtime 200, `localDemo=false`,
`needsSetup=false`, `simulationEnabled=true`, política institucional desativada;
consultas anônimas de publicações, usuários e conta atual retornaram 401. Cookie
`MKOP_PREVIEW_SESSION` com Secure, HttpOnly e SameSite=Lax; HTTP redireciona com
308. Nenhum valor de cookie, senha ou token foi gravado no relatório.
O primeiro [backup Linux](linux-backup.md) já foi restaurado em base descartável
e copiado, cifrado, para o PC. Persistência da aplicação após novo boot ainda
precisa de ensaio. Meta ainda não foi ativada nesta instância;
[roteiro dos dois perfis de teste](linux-instagram-test.md) preparado localmente.

Atualização posterior de 07/11: o proprietário ativou `linux-instagram-test`,
com novo backup MFA/Meta restaurado/copiado antes da mudança. HTTPS, modo real e
bloqueios anônimos conferidos; OAuth e envios nos dois perfis ainda pendentes.

Primeira execução em 07/11 (falha anterior, já corrigida): SCP transferiu os dois arquivos e as duas
autenticações root funcionaram. O instalador interrompeu na conferência DNS,
antes de criar marcador de instalação, banco ou primeiro usuário. Consultas
públicas no Windows e no Google Public DNS confirmaram o A correto da VPS e
ausência de AAAA. A checagem anterior usava `getent`, que consulta NSS e pode
considerar `/etc/hosts`; não era uma consulta exclusivamente ao DNS público.
A execução corrigida mostrou resolução NSS `127.0.1.1`, enquanto o DNS público
confirmou o IPv4 da VPS. Não foi necessário alterar `/etc/hosts` ou DNS.

O instalador corrigido mostra a resolução local somente como diagnóstico e
consulta A/AAAA via HTTPS verificado no Google Public DNS. O validador exige
sucesso, pergunta correspondente, resposta não truncada, somente o IPv4 conferido
e nenhum IPv6 não autorizado. Falhas de rede/TLS/DNS interrompem antes de criar
dados. Não altera `/etc/hosts`, DNS ou credenciais do servidor.
Onze testes offline do validador e seis testes sintéticos do relay passaram;
o mesmo validador aprovou as respostas públicas atuais. Nenhum Java/SQL/interface
foi alterado nessa correção. O pacote corrigido conservou o mesmo JAR verificado.

## Preparação da base

`deployment/linux/prepare-vps.sh` é exclusivo para esta VPS Ubuntu 24.04 amd64.
Exige root na conexão SSH conferida, recusa outros serviços TCP públicos e
clusters/regras de firewall anteriores no primeiro preparo. É enviado pelo
inicializador local `.local/vps-access/connect-vps.ps1 -Prepare`; a senha é
digitada pelo proprietário no prompt do SSH e não é armazenada pelo roteiro.

O roteiro instala Temurin Java 17, PostgreSQL 17, FFmpeg/FFprobe e UFW. Usa
repositórios oficiais com assinaturas e chaves limitadas por `Signed-By`; a chave
PostgreSQL é conferida pelo fingerprint publicado pelo projeto. Não substitui
arquivos de repositório divergentes. Restringe o cluster novo ao loopback com
SCRAM e permite SSH antes de ativar a política de entrada bloqueada. Guarda uma
cópia privada da configuração anterior, grava os literais de texto com aspas e
valida o candidato com `postgres -C` antes de substituir o arquivo e reiniciar.
Reexecuções
usam os marcadores root em `/var/lib/unifef-deployment`.

O preparo não cria usuários da aplicação, não provisiona o banco da aplicação,
não transfere dados locais, não instala o JAR e não abre as portas web. Também
não reinicia o Ubuntu. O resultado só é confirmado quando o SSH retorna zero e
o relatório contém `UNIFEF_VPS_PREPARED_OK`.

Quando os pacotes e o PostgreSQL já estiverem preparados, o inicializador aceita
`-Finish` (envia `--finish` ao Bash). Ele não instala pacotes, não reescreve a
configuração e não reinicia o banco. Exige o marcador do preparo anterior e
confere versão Java, serviço PostgreSQL, diretório do cluster, loopback e SCRAM
antes de retomar o firewall.

A regra SSH usa `ufw allow` quando a lista está vazia e `ufw prepend allow` quando
existem regras. Todas as operações planejadas passam por `--dry-run` antes da
primeira alteração. A regra SSH é aplicada antes das políticas/ativação. A
conclusão exige que `ufw status verbose` confirme estado ativo, políticas de
entrada/saída e permissão de entrada para SSH. Não há reset ou exclusão de regras.

Após falha, manter o relatório e executar novamente o mesmo comando somente após
conferir/corrigir a causa. O iniciador conserva o relatório anterior e captura
stdout/stderr e o código real do SSH, inclusive no Windows PowerShell 5. O roteiro
não recria o cluster durante a retomada. Mensagens de erro registram etapa/linha,
sem imprimir comandos que possam conter credenciais.

A correção foi conferida localmente usando a função real do roteiro e o parser
do PostgreSQL 17 (`-C`, sem iniciar banco): arquivo antigo inválido, configuração
correta/default, reexecução, preservação de parâmetro não relacionado e rejeição
de definições ativas duplicadas. O relay foi conferido no Windows PowerShell 5
com cliente SSH fictício, preservando as duas saídas e códigos 0 e 7. Essas
verificações locais não substituem o retorno de sucesso da VPS.

`scripts/test-linux-firewall.sh` confere o fluxo real dessa função com um UFW
fictício: lista vazia, regras existentes, falha do dry-run, falha ao permitir SSH,
estado inativo e ausência da permissão SSH. Os seis casos passaram sem acessar
rede ou firewall real. A sintaxe Bash e a do inicializador PowerShell também
foram conferidas.

## Configuração da aplicação implantada

Perfil `linux-preview`, separado de demo/laboratório, preservando a versão
Windows. Valida antes da inicialização: HTTPS, banco staging autenticado,
loopback, sessão segura, proxy local, MFA e reautenticação. Recusa misturar
perfis ou habilitar Meta/envios reais. Permite somente simulações e seu agendador.
Não usa o setup público da demonstração e não importa os usuários do PC.

`scripts/build-linux-preview-package.ps1` exige relatórios sem falhas/ignorados e
confere os bytes do JAR/classes/recursos. Gera tar.gz com lista explícita, manifesto
e SHA256SUMS em `.local/linux-packages`. Não contém banco ou segredos. O registro
local `.local/vps-access/deploy-package.json` seleciona o arquivo conferido.

`scripts/deploy-linux-preview.ps1` verifica pacote e identidade SSH, transfere
arquivo binário via SCP e executa um dispatcher LF pelo caminho fixo. Não envia
código shell multilinha como argumento do OpenSSH no Windows PowerShell 5, nem
passa bytes do JAR por pipeline de texto. A senha root é informada pelo proprietário
em cada uma das duas conexões; não é gravada pelo inicializador.

O instalador `deployment/linux/install-preview.sh` exige esta VPS preparada,
DNS correspondente e diretórios/banco de origem conhecida. Cria banco staging,
papel PostgreSQL sem poderes administrativos e usuário Linux sem shell. A pessoa
escolhe seu primeiro acesso da Direção no terminal, com senha de pelo menos 16
caracteres. Segredos novos são arquivos root 0600 entregues ao serviço por
`systemd LoadCredential`/Spring `configtree`; a senha inicial é removida após
confirmar o usuário. Bootstrap e migrações ficam desativados no runtime normal.

Serviço sem root, início automático, memória limitada e sistema de arquivos
protegido. Caddy do repositório Ubuntu recebe HTTP/HTTPS; a aplicação permanece
em 127.0.0.1:8080 e o banco em loopback. O instalador valida a configuração do
proxy antes de liberar 80/443, mantém SSH, exige certificado válido e bloqueio
anônimo e só então imprime `UNIFEF_PREVIEW_DEPLOYED_OK`. Não ignora erros TLS.
Retomadas exigem o mesmo JAR e não apagam dados. Atualizações de versão precisam
de procedimento próprio com backup.

Verificação local: 310 testes Java com PostgreSQL temporário isolado aprovados,
mais dois testes da importação real configtree sem banco/rede (312 no total).
Seis cenários de relay no Windows PowerShell 5 aprovados com SCP/SSH fictícios:
transferência, hash, identidade, falha SCP, falha SSH e caminho permitido.
Sintaxe Bash/PowerShell conferida. A execução real posterior concluiu o
instalador, e certificado/acesso público/login foram conferidos. Essa conclusão
não substitui a validação de backup/restauração e boot da aplicação.

O inicializador abaixo foi usado na primeira instalação. **Não o repetir como
verificação periódica**, pois ele reinicia a aplicação. No PowerShell local:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\deploy-linux-preview.ps1"
```

Digitar senha root nos prompts SSH. Depois, informar nome, usuário e e-mail e
escolher/confirmar uma senha nova da Direção. Não enviar senhas na conversa.
Depois do retorno, `connect-vps.ps1 -Inspect` salva estado dos serviços, hash do
JAR, runtime e respostas HTTPS/bloqueio anônimo, sem ler segredos.

## Próximas etapas

1. Executar a configuração privada do [ensaio Instagram Linux](linux-instagram-test.md),
   com backup do material de recuperação antes de ativar Meta.
2. Conectar os dois perfis por OAuth e validar envios pelo Marketing habilitado.
3. Conferir persistência após boot, configurar backup automático e validar os
   fluxos das três áreas. Cadastros oficiais continuam para depois.

## Backup Linux implementado

Implementado o formato `.ufbackup` com `PortableBackup.java`, preservando a
criptografia existente. `pg_dump` 17 em formato custom do banco staging inclui
mídias originais/preparadas, usuários, versões, recibos e auditoria; as mídias
estão no PostgreSQL, sem storage permanente separado a copiar.

O ZIP interno segue o contrato existente (`database.dump`, `manifest.json`,
`restore-secrets.json`), guardando a chave MFA necessária à recuperação; não
incluir senha inicial de bootstrap. Senha de exportação fica com o proprietário,
informada no terminal. Não aplicar DPAPI ou ACLs Windows no Linux.

O roteiro usa temporários root privados, copia somente o arquivo cifrado ao PC e valida
senha/formato/hash/restauração em banco novo descartável, sem Spring, scheduler
ou Meta. Nunca restaurar sobre staging para fazer o ensaio. Comparação com o
banco vivo exige ausência de atividade ou snapshot consistente. Só depois de
provar exportação, cópia e restauração preparar timer diário/retenção. Exportação,
restauração isolada e cópia manual já comprovadas; timer ainda pendente. Evidências
e comandos em [linux-backup.md](linux-backup.md).

## Referências consultadas

- [Adoptium: instalação oficial no Ubuntu](https://adoptium.net/installation/linux/).
- [PostgreSQL: repositório oficial para Ubuntu](https://www.postgresql.org/download/linux/ubuntu/).
- [Ubuntu: firewall UFW](https://ubuntu.com/server/docs/how-to/security/firewalls/).
- [Caddy: requisitos para HTTPS automático](https://caddyserver.com/docs/automatic-https).
- [systemd: credenciais de serviços](https://www.freedesktop.org/software/systemd/man/latest/systemd.exec.html).
- [Ubuntu: getent e resolução NSS](https://manpages.ubuntu.com/manpages/noble/en/man1/getent.1.html).
- [Google Public DNS: API JSON por HTTPS](https://developers.google.com/speed/public-dns/docs/doh/json).
