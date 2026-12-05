# Recuperação fora do computador original

Os backups DPAPI existentes dependem do usuário e do Windows original.
Foi preparada uma exportação portável autenticada: AES-256-GCM, senha própria,
PBKDF2-HMAC-SHA256 com 600.000 iterações e salt aleatório. Blocos de até 1 MiB
usam nonce próprio derivado de prefixo aleatório e contador; cabeçalho, tamanho
total e ordem dos blocos são autenticados. O processamento tem memória limitada.
Corrupção, truncamento ou senha incorreta impedem a entrega do arquivo
decifrado. A senha passa por entrada oculta e pipe local, nunca por argumentos,
histórico, variável de ambiente ou documentação. Use pelo menos 16 caracteres.
O pipe usa UTF-8 explícito, preservando senhas com acentos e outros caracteres
independentemente da codificação do terminal do Windows.

## Exportar

Na raiz do projeto, no PowerShell, gere/conferira o backup atual:

```powershell
.\scripts\run-maintenance-backup.ps1 -Instance demo -VerifyRestore
.\scripts\export-portable-backup.ps1 -Instance demo -OutputPath 'E:\Backups\unifef-demo.ufbackup'
```

O caminho acima é exemplo: o proprietário ainda não escolheu destino externo.
Pode selecionar `instagram-lab` para exportar somente o laboratório. O script
recusa backup não conferido, hash divergente e destino existente. Inclui dump,
manifesto e chaves/configuração de recuperação do mesmo backup, sem a senha
inicial de usuários. Os hashes de senha já fazem parte do banco. Não crie duas
exportações com o mesmo nome. Dados em claro existem apenas em pasta temporária
privada fora do OneDrive e são removidos ao terminar.

Guarde o arquivo cifrado em outro equipamento/mídia e a senha separadamente.
Sem realizar essa cópia não existe backup externo concluído. Sem a senha, o
arquivo não pode ser recuperado. Quando chaves são injetadas por gerenciador
externo, a custódia delas deve ser incluída no procedimento de desastre.

### Preparar a cópia enquanto há somente este PC

É possível criar o arquivo protegido localmente e escolher o destino externo
depois. Na raiz do projeto:

```powershell
New-Item -ItemType Directory -Path '.local/portable-exports' -Force | Out-Null
$portableFile = Join-Path $PWD ('.local/portable-exports/unifef-demo-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.ufbackup')
.\scripts\export-portable-backup.ps1 -Instance demo -OutputPath $portableFile
```

A pessoa escolhe e confirma a senha no PowerShell; não a envia ao suporte.
O arquivo continua neste disco até ser efetivamente copiado para outro destino.
Não tratar sua criação local ou a pasta OneDrive como confirmação de backup externo.

## Preparar recuperação

Em outro Windows com **JDK 17** (o utilitário `.java` usa o compilador do JDK),
com pasta de destino nova e privada:

```powershell
New-Item -ItemType Directory -Path 'C:\RecuperacaoPrivada' -Force | Out-Null
.\scripts\prepare-portable-restore.ps1 -InputPath 'E:\Backups\unifef-demo.ufbackup' -OutputDirectory 'C:\RecuperacaoPrivada\UniFEF-novo'
```

O script autentica o arquivo e verifica o dump; não inicia serviços e não restaura
automaticamente nenhum banco. A pasta produzida contém informação confidencial.
A pasta pai precisa existir. Links/junções e destino já existente são recusados.
Antes de criar o destino final, o conteúdo é extraído em temporário privado,
conferindo três arquivos únicos, limites, manifesto, JSON das chaves e hash do
dump. O destino recebe somente o pacote completo validado, por movimentação de
uma pasta privada no mesmo diretório pai. Falhas removem os temporários conhecidos
sem sobrescrever diretórios existentes. Não usar pasta compartilhada ou sincronizada
para guardar esses arquivos em claro.

1. Isolar a máquina e instalar PostgreSQL 17/Java 17 e a mesma versão do aplicativo.
2. Criar um banco **novo**, com usuário dedicado. Conferir nome, porta e diretório.
3. Usar `pg_restore --exit-on-error --no-owner --no-privileges` para esse banco novo.
4. Reproteger as chaves de `restore-secrets.json` sob o novo usuário/gerenciador de
   segredos; conferir MFA e Meta antes de iniciar o aplicativo. Não copiar esse JSON
   para Git, OneDrive aberto ou conversa de suporte.
5. Iniciar com publicação, workers e notificações externas desativados. Conferir
   usuários, papéis, cursos, mídia, versões, aprovações, IDs Meta e resultados
   desconhecidos. Não reemitir os sucessos preservados.
6. Testar login, recuperação, leitura de mídia e comparação de tabelas/recibos.
7. Documentar operador, duração, resultado e divergências antes de decidir a troca.
8. Só após validação autorizada configurar HTTPS, reconectar quando necessário e
   avaliar os agendamentos. Não repetir automaticamente horários passados.

O ensaio do algoritmo usa somente dados sintéticos:
`java scripts/PortableBackup.java --self-test`. Não substitui um ensaio integral
em outra máquina. A estratégia externa, frequência e responsáveis precisam ser
escolhidos quando o ambiente institucional estiver definido.

## Ensaio do pacote completo no mesmo PC

```powershell
.\scripts\test-portable-backup.ps1
```

O ensaio de 02/11/2026 passou em 14 verificações, usando apenas dados sintéticos:
exportação de dump DPAPI e snapshots de chaves, senha Unicode, recuperação privada,
recusa de senha Unicode diferente, arquivo alterado, destino existente, ZIP com
entradas repetidas/travessia de diretório, hash divergente, JSON/chave/manifesto
inválidos, metadados acima do limite e conteúdo autenticado que não é ZIP.
Falhas não deixam destino parcial ou ZIP temporário em claro. A senha inicial de
usuários não é exportada. O teste não inicia PostgreSQL, Spring, Meta ou rede.

Esse ensaio cobre o empacotamento e a preparação dos arquivos. A restauração do
banco real de demonstração em base descartável foi verificada separadamente; nem
um nem outro substitui a recuperação integral em outro computador.

Referência do custo PBKDF2: [OWASP Password Storage](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html).
