# Implantação futura em servidor Windows próprio

Decisão do proprietário em 27/10/2026: servidor e domínio próprios, com Windows.
A máquina e o domínio ainda serão definidos. Este roteiro prepara a implantação;
não instala serviços, altera firewall/DNS ou expõe a demonstração atual.

## Estrutura prevista

```text
Navegador / Meta
      |
 HTTPS no domínio próprio
      |
 Proxy reverso com certificado válido
      |
 Spring Boot / Java 17 em 127.0.0.1
      |
 PostgreSQL 17 com usuário exclusivo
```

O servidor deve permanecer ligado e conectado nos horários programados. Fechar
o navegador não impede o agendador; desligar o servidor impede sua execução.
O modo real atual continua restrito ao laboratório. Preparar o ambiente definitivo
inclui configuração de produção própria e validação dessa configuração; copiar o
inicializador de laboratório não conclui a implantação.

## Informações necessárias quando a máquina estiver disponível

| Informação | Finalidade |
| --- | --- |
| Edição/versão do Windows e máquina que ficará dedicada | Definir inicialização automática e manutenção |
| Nome do domínio/subdomínio | Configurar HTTPS, origem pública e retorno OAuth Meta |
| Caminho de acesso externo à rede | Validar se o domínio alcança o servidor e como será publicado |
| Disco e local de backup | Separar aplicação, dados PostgreSQL, mídia e cópias |
| Conta Windows que executará o serviço | Definir permissões e proteção dos segredos |

Não enviar senhas, chaves ou tokens para preencher essa tabela.

## Pacote de preparação

O perfil `windows-server` foi acrescentado para validar a preparação sem liberar
efeitos externos. Ele exige backend em loopback, porta interna exclusiva, sessão
Secure/HttpOnly, proxy confiável somente em loopback e banco local autenticado.
Recusa os bancos de demonstração/laboratório/teste, usuário `postgres` ou `codex_*`,
senha de banco vazia/curta, alteração automática do esquema e mistura com os perfis
locais. A verificação acontece antes de inicializar o datasource. O acesso real à
Meta continua recusado por esse perfil nesta etapa.

Atualização de 02/11/2026: a preparação também exige chave MFA de 32 bytes em
Base64 e reautenticação ativa. A validação rejeita configuração incompleta antes
de criar o datasource, sem imprimir valores. Isso não inscreve usuários no segundo
fator; a adesão continua pessoal. Para uma base restaurada, preservar a chave MFA
original e sua custódia, conforme [segurança e MFA](security-and-mfa.md).
Todos os formatos reais, inclusive Reels, permanecem bloqueados neste perfil.

No projeto de desenvolvimento, após executar a suíte de verificação:

```powershell
.\scripts\test-with-local-postgres.ps1
.\scripts\build-windows-server-package.ps1
```

O pacote fica em `.local/windows-packages/`, com JAR, documentação, exemplo de
variáveis vazio e verificador local. Uma lista explícita controla os arquivos;
bancos, arquivos DPAPI, backups, dados `.local` e credenciais reais não são copiados.
O manifesto registra SHA-256 dos arquivos e o número de testes Java verificados.
Ele confere integridade, não substitui verificar a procedência do pacote.
O ZIP final também recebe conferência dos hashes internos e um arquivo `.sha256`
ao lado. Inclui os guias atuais, modelos vazios e preparação de recuperação
portável; nenhuma exportação de dados real acompanha o aplicativo.

Entrega verificada em 27/10/2026: 216 testes Java aprovados. O verificador passou
em testes sintéticos no PowerShell atual e Windows PowerShell 5.1, sem rede.
O ZIP dessa etapa foi conferido também por dentro, comparando os sete arquivos com o manifesto.
Nenhum serviço ou banco do ambiente atual foi modificado.
Esse é um registro histórico; o pacote atual é gerado novamente com a lista
ampliada de documentação e os resultados atuais. Consulte [fechamento](delivery-status.md).

Na futura máquina, extrair o ZIP e executar na pasta do pacote:

```powershell
.\scripts\test-windows-server-environment.ps1 -PackageRoot (Get-Location).Path
```

O relatório não mostra valores de variáveis e não modifica serviços, portas, banco,
DNS ou firewall. Verifica Java/PostgreSQL locais, integridade e presença de variáveis.
Não valida conectividade de banco, DNS, certificado ou proxy. A inicialização Java
faz a validação definitiva dos parâmetros; esses testes de infraestrutura só podem
ser concluídos depois de preparar a máquina e o domínio.

## Ordem de implantação

1. Instalar Java 17 e PostgreSQL 17 no servidor escolhido, preservando o projeto.
2. Criar banco e usuário exclusivos para produção, com autenticação e privilégios
   apropriados. Não copiar a autenticação `trust` dos clusters locais de teste.
   Não recriar o banco `mkoperation` existente sem uma decisão de migração e backup.
3. Preparar conta de execução e pastas de aplicação, dados, logs e backups com
   permissões específicas. O projeto no OneDrive do computador de desenvolvimento
   não será a pasta operacional do serviço definitivo.
4. Configurar os segredos localmente, sob a identidade Windows do serviço. Os
   arquivos DPAPI atuais pertencem ao usuário desta máquina: não presumir que
   possam ser descriptografados por outra conta ou por outro servidor. Preservar
   separadamente a chave do cofre durante a migração, ou reconectar os perfis.
   A chave MFA também precisa ser preservada para fatores já cadastrados.
5. Implantar o JAR verificado, aplicar migrações versionadas após backup e configurar
   inicialização e reinício automáticos. Banco, worker e aplicação precisam iniciar
   sem depender de uma sessão interativa do proprietário.
6. Preparar proxy HTTPS e o domínio. O backend continuará em loopback; PostgreSQL
   e a demonstração 8088 não serão endpoints públicos. IIS/ARR é uma opção a avaliar
   conforme a edição Windows; não foi instalado nem selecionado automaticamente.
7. Atualizar a URI OAuth e a origem de mídia assinada no app Meta para o hostname
   definitivo. Conferir certificado, cookie Secure, proxy confiável e permissões
   do app antes de conectar perfis reais autorizados.
8. Restaurar um backup em ambiente separado e conferir os dados antes da liberação.
   Programar depois retenção e cópias fora da máquina, conforme a política escolhida.
9. Validar login, revogação, aprovação institucional, suspensão e envio agendado
   após reiniciar o servidor. Ampliar o piloto somente para contas aprovadas.

As condições para produção e as políticas de acesso pendentes
estão em [release-readiness.md](release-readiness.md). A reconciliação assistida
está implementada, com evidência suficiente e revisão humana antes de reenviar.
Escolha de registrador,
compra de domínio, configuração de roteador e abertura de portas exigem os dados
do ambiente e autorização específica; nenhuma dessas ações foi feita nesta etapa.

## Backup de laboratório já disponível

O registro abaixo descreve o ensaio inicial. As rotinas atuais de backup cifrado,
custódia das chaves MFA/Meta e exportação portável estão em
[conta e operações](account-and-operations.md) e [recuperação](disaster-recovery.md).
Os seis comprovantes técnicos posteriores continuam preservados no laboratório.

```powershell
.\scripts\backup-instagram-lab.ps1 -VerifyRestore
```

O comando exige o cluster exclusivo em loopback e a configuração privada do
usuário atual. Gera backup na subpasta privada `backups`, restaura em banco
descartável de nome gerado, compara contagens e digests de 11 tabelas e remove
somente a cópia. Não inicia aplicação Meta na restauração. O laboratório original
e o arquivo de backup são preservados. Essa verificação foi concluída com cinco
comprovantes reais; não é um plano de backup de produção já automatizado.

## Referências

- [Microsoft: contas de serviço no Windows Server](https://learn.microsoft.com/en-us/windows-server/identity/ad-ds/manage/understand-service-accounts).
- [Microsoft: proxy reverso com IIS, URL Rewrite e ARR](https://learn.microsoft.com/en-us/iis/extensions/url-rewrite-module/reverse-proxy-with-url-rewrite-v2-and-application-request-routing).
