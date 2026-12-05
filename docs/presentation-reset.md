# Preparação da apresentação

**Operação concluída em 08/11/2026, às 22:03 de Brasília. Não executar novamente
para conferir o resultado.** O recibo de limpeza, o backup novo restaurado e seu
hash foram conferidos. A aplicação responde em HTTPS e exige login nas consultas
privadas. Paulo confirmou pessoalmente o login e os cadastros vazios. A preparação
solicitada está concluída; o procedimento abaixo fica como referência operacional.

Decisão de Paulo em 08/11/2026: **limpar a VPS online, preservando somente o
login `paulo.candido`**, e melhorar a visão geral e as telas vazias. Esta é uma
operação única autorizada; não cria exclusão automática nem altera a retenção
normal do produto.

O banco ativo fica sem outros usuários, cursos, perfis, conexões OAuth, mídias,
publicações, agendamentos, aprovações, comentários e links de ativação/recuperação.
São preservados o usuário da Direção, hash da senha, eventual TOTP/códigos de
recuperação e chave pessoal de emergência, além da estrutura e histórico Flyway.
Uma nova entrada de auditoria registra a preparação. A proteção de auditoria não
é desabilitada; o histórico anterior permanece no banco isolado e no backup.
Posts já publicados no Instagram não são apagados por esta operação.

## Executar

Após concluir ou suspender envios/agendamentos reais, no PowerShell do PC:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\reset-linux-presentation.ps1"
```

O roteiro:

1. Aplica somente o pacote de interface conferido, se ainda não estiver instalado.
2. Executa um **backup novo**, cifra/decifra para conferir, testa a restauração
   isolada e baixa a cópia cifrada para o PC. Escolha a senha no terminal e guarde-a.
3. Confere a identidade SSH, versão instalada, backup recente e ausência de
   envios/agendamentos reais ativos. Para o serviço durante a troca.
4. Prepara um banco novo a partir da estrutura vigente. Copia somente seu acesso
   e seus fatores de segurança; compara os bytes copiados e verifica as tabelas
   vazias. Não gera senha nova nem usa bootstrap para recriar o usuário.
5. Troca os nomes em uma transação PostgreSQL, mantendo a URL configurada. O banco
   anterior fica com conexões desativadas e proprietário `postgres`. Dados
   temporários de recebimento/fila de e-mail são isolados em pasta root privada.
6. Reinicia e confere a aplicação, bloqueio anônimo e contagens. Em falha, tenta
   retomar o banco e as pastas anteriores; se não conseguir, mantém o serviço
   parado e informa a necessidade de diagnóstico. Não apaga nenhum banco.

As senhas root/backup são informadas **somente nos respectivos prompts**. O
roteiro não as recebe como argumentos nem as grava. Não há pedido de senha Meta.
O pacote contém apenas o Bash, dois SQL e hashes; nenhuma credencial.

O resultado final esperado é **`UNIFEF_PRESENTATION_RESET_OK`**. Entre novamente
no site com seu usuário e senha atuais. A confirmação de login deve ser feita
pelo proprietário: resposta HTTP de saúde não comprova a senha pessoal.

Em falha apenas de transferência/autenticação, `-Resume` reutiliza a solicitação
e a cópia conferida, dentro da janela de uma hora. Uma operação já concluída é
reconhecida por ID/OID e não limpa novamente dados cadastrados depois. Uma
tentativa interrompida na troca exige diagnóstico, sem repetir o instalador.

Após a falha de permissão na leitura do SQL em `/root`, o roteiro foi corrigido
para o shell root abrir os arquivos e passar o SQL por stdin ao PostgreSQL.
Os processos `postgres` também passam a usar um diretório de trabalho acessível.
As permissões privadas de `/root` continuam preservadas.

Se a tentativa chegou a preparar o banco novo e **retomou o banco anterior**,
a correção pode ser aplicada com:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\reset-linux-presentation.ps1" -Retry
```

`-Retry` exige a cópia verificada de até uma hora e preserva o registro da falha.
Cria outro identificador de operação e confere na VPS que a tentativa anterior
não foi concluída e que o banco ativo ainda tem o OID original. Se não conseguir
confirmar isso, não repete a limpeza. Não atualiza o front nem solicita novamente
a senha do backup. Depois de uma falha apenas de transporte nesta nova tentativa,
usar `-Resume`, conservando o mesmo identificador.

A janela de uma hora é contada desde a **criação da cópia na VPS**, e não desde
o download. O cliente também confere essa data antes do SSH. Se a janela vencer,
executar o comando principal **sem `-Retry` e sem `-Resume`**, para exportar,
restaurar e copiar um backup novo antes de tentar a limpeza. O limite não é
removido; uma recusa por idade ocorre antes de parar o serviço ou trocar o banco.

## Depois da conferência

Não remover automaticamente o banco anterior nem o backup. O registro operacional
fica em `/var/lib/unifef-deployment/presentation-reset-<id>`; a cópia cifrada no PC
fica sob `.local/portable-exports/vps`. Esses arquivos não devem ser enviados na
conversa. O acesso do aplicativo ao banco isolado permanece bloqueado.

Para demonstrar publicação real após a limpeza, cadastrar uma pessoa do Marketing
habilitada, cursos/perfis e autorizar as conexões novamente. A Direção continua
responsável pelos cadastros e não executa o envio final.

## Validação local

- `scripts/test-presentation-reset.ps1`: PostgreSQL 17 novo e isolado, somente dados
  sintéticos; preservação binária de acesso/MFA, vazio, auditoria protegida, recusa
  de destino/OID e troca/retorno atômicos.
- `scripts/test-presentation-reset-relay.ps1`: SSH/SCP fictícios; identidade,
  backup restaurado/copiado/recente, hashes, versão e falhas antes da limpeza.
- Testes JavaScript existentes e regressões de telas vazias/paginação/escopo.

Referência do mecanismo: [ALTER DATABASE no PostgreSQL 17](https://www.postgresql.org/docs/17/sql-alterdatabase.html).
