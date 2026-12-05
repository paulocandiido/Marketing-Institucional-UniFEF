# Backup protegido da VPS

## Estado em 07/11/2026

Primeiro backup real da apresentação **concluído e copiado para o PC**. O próprio
roteiro exportou o PostgreSQL, criou o pacote com a chave MFA, cifrou/decifrou para
conferência e restaurou o dump decifrado em um banco novo descartável na VPS.
Conferiu estrutura, migrações e presença de uma conta ativa da Direção. O banco
online não foi substituído e nenhuma aplicação foi iniciada sobre a restauração.

Comprovante local: `.local/vps-access/last-verified-vps-backup.json`. A cópia de
07/11 tem 134426 bytes; SHA-256 foi conferido novamente após o download. Somente
`.ufbackup` cifrado e recibo sem segredos foram baixados. A senha permanece com o
proprietário; não foi recebida ou gravada pelo agente. Ainda não existe timer
Linux de backup automático, nem cópia automática para fora da VPS.

Antes da ativação Instagram, uma segunda cópia com material MFA/Meta foi
restaurada e copiada: identificador `1cb46bad3d1c4a4eafc4e073ded8a7a7`, 134719 bytes,
tamanho e hash conferidos novamente no PC. O recibo local atual se refere a ela.
Ainda não contém conexões OAuth criadas depois dessa fotografia; repetir o backup
após autorizar contas e validar envios. Senhas continuam somente com o proprietário.

## Executar outra exportação

No PowerShell do PC:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\backup-linux-preview.ps1"
```

Três etapas: ferramentas, exportação/restauração e download. A senha root é
pedida nas conexões SSH/SCP; o download de dois arquivos pode pedi-la novamente.
A senha exclusiva de exportação é escolhida somente no prompt `Senha do backup`,
com pelo menos 16 caracteres e confirmação. Guardá-la separadamente; não enviar
na conversa. Não há senha armazenada para agendar a execução automaticamente.

O marcador final válido é **`UNIFEF_VPS_BACKUP_COPIED_OK`**. Antes dele, o servidor
deve ter confirmado **`UNIFEF_VPS_BACKUP_VERIFIED_OK`**. O cliente exige recibo,
hash, tamanho e cabeçalho da cifra antes de registrar a cópia como verificada.

Se somente o download falhar, preservar a senha e executar:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\backup-linux-preview.ps1" -DownloadOnly
```

Essa opção baixa novamente o identificador salvo sem exportar/restaurar de novo;
cria outro diretório para não substituir a cópia anterior. Arquivos cifrados
ficam em `.local/portable-exports/vps`. A localização no OneDrive não comprova
sincronização externa; conferir essa cópia separadamente antes de depender dela.

## Limites e proteção

- Escopo atual: banco `mkoperation_staging` da apresentação autenticada. Usuários,
  mídias, versões, comprovantes e auditoria estão no dump. Não exporta o cluster
  inteiro, contas PostgreSQL ou senha de bootstrap.
- Formato compatível com o leitor portátil Windows: ZIP interno com
  `database.dump`, `manifest.json` e `restore-secrets.json`, cifrado por
  `PortableBackup.java`. Não usa DPAPI no Linux.
- Temporários root 0700/0600. A limpeza não recursa e inclui os parciais conhecidos
  do Java em caso de interrupção. Arquivo inesperado não é apagado automaticamente.
- O ensaio cria banco de nome próprio, recusa conexões públicas e usa transação
  única/exit-on-error. Só remove o banco descartável depois de conferir nome,
  proprietário e OID. Não inicia Spring, scheduler ou Meta.
- O teste comprova recuperação da fotografia exportada, sem prometer equivalência
  linha a linha com uma origem que pode continuar recebendo alterações.
- Preparação local ampliada com TokenKey, ID/chave secreta do app, versão Graph
  e lista exata dos dois perfis autorizados. Esses campos são opcionais somente
  como grupo completo e ficam dentro da cifra. A integração exige exportação,
  restauração e cópia desse novo pacote **antes** de ativar Meta. O primeiro
  backup acima é MFA-only, pois não havia conexão. Ver [ensaio Linux](linux-instagram-test.md).

## Verificação de desenvolvimento

23 testes sintéticos do pacote privado, 9 do relay/download com rede fictícia,
3 da limpeza e interoperabilidade com leitor Windows/cifra Java passaram.
O teste de interoperabilidade usa payload fictício, não restaura PostgreSQL; a
restauração real foi comprovada separadamente na VPS pelo primeiro backup.
Java da aplicação, migrações e dados locais não foram alterados nessa etapa.

Para uma recuperação real, seguir [roteiro de recuperação](disaster-recovery.md),
escolher banco de destino novo e preservar o original até validar a restauração.

Referências: [pg_dump 17](https://www.postgresql.org/docs/17/app-pgdump.html),
[pg_restore 17](https://www.postgresql.org/docs/17/app-pgrestore.html).
