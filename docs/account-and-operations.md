# Conta, avisos e proteção dos dados — 30/10/2026

Estas melhorias foram aprovadas por Paulo. Preservam as três centrais, a conexão por Instagram Login, o PostgreSQL e os conteúdos anteriores. A exclusão de publicações continua adiada.

## Minha conta e recuperação da Direção

Clique no seu nome no cabeçalho para abrir **Minha conta**. A pessoa consulta nome, usuário, e-mail, área e seus cursos; a troca de senha exige a senha atual e confirmação de uma nova senha diferente. Não permite alterar papel, publicar ou escolher outros cursos. Depois da troca todas as sessões anteriores, links e chaves ligados à revisão antiga são invalidados; é necessário entrar novamente. Há limitação de tentativas de verificação da senha atual.

A Direção pode gerar uma **Chave de emergência** para a própria conta, confirmando a senha atual. É um link aleatório pessoal, válido por até 365 dias e uso único, para guardar fora da Central em um local privado. Gerar outro substitui o anterior. A chave permite usar a mesma página de recuperação mesmo sem outro gestor conectado; não permite recuperar terceiros ou reativar acesso revogado. Trocar a senha ou revogar o acesso invalida a chave, inclusive após posterior reativação. Sem uma chave previamente guardada nem outra Direção disponível, continua sendo necessária recuperação administrativa controlada; não há senha mestra.

Nova migração V12 cria somente `management_recovery_keys` e `notification_reads`. Banco guarda SHA-256 da chave, nunca o segredo. Emissão e uso não mudam papéis ou vínculos. Não envie chaves, senhas ou links ativos na conversa.

## Avisos internos

O botão **Avisos** no cabeçalho mostra solicitações recebidas, aprovações pendentes/concluídas, reprovações e falhas/resultados desconhecidos. O coordenador recebe somente pedidos encaminhados a seus cursos e atualizações das próprias solicitações conforme vínculo ativo. Marketing e Direção conservam seus escopos existentes. A API reavalia tudo no servidor; o cliente não escolhe destinatários.

Cada pessoa pode marcar seus avisos como lidos. Uma nova tentativa ou decisão gera outra chave de evento. A lista é limitada e informa quando há mais itens; não apresenta um total global calculado de uma página. Avisos são derivados da situação atual e não substituem a auditoria. Não há envio externo de mensagens. A Direção também recebe avisos de armazenamento perto do limite ou backup configurado falho/atrasado.

## Resultado real desconhecido

O Marketing habilitado pode usar **Conferir no Instagram**. A consulta apresenta até 25 publicações recentes candidatas e permite informar um ID Meta conhecido. Isso é uma busca auxiliar: lista vazia não prova falha, e Stories expirados podem deixar de ser consultáveis.

Antes de vincular, o servidor verifica usuário, conta, versão, tentativa desconhecida, conexão, identidade Meta, container publicado, ID de mídia, perfil, formato, legenda quando aplicável, data compatível e permalink seguro. Um ID já usado como comprovante não pode ser vinculado a outro destino. O operador abre o permalink, confere a mídia e confirma a vinculação. O servidor repete as verificações e mantém o horário retornado pela Meta. O histórico distingue a conferência humana da confirmação original.

A Meta não fornece nessa consulta uma prova direta de igualdade entre o ID do container e o ID de mídia escolhido; a seleção exige conferência humana. Nenhum sucesso é inventado, nenhum novo envio é feito e nenhum resultado desconhecido é transformado em falha reenviável apenas porque a busca não encontrou nada. Sem evidências suficientes, o destino permanece bloqueado. As demais contas da campanha não são alteradas.

## Armazenamento e retenção

`MKOP_MEDIA_STORAGE_LIMIT_BYTES` define a quota de mídia no banco (padrão: 5 GiB). Todas as versões retidas contam; uploads concorrentes são serializados na conferência da quota e o salvamento inteiro é revertido se o limite for ultrapassado. A Direção consulta a utilização em **Minha conta → Proteção dos dados**; recebe atenção a partir de 90%. Essa quota de mídia não representa o espaço livre total do disco/PostgreSQL.

Mídias, versões, decisões e comprovantes continuam preservados, sem limpeza automática de conteúdo. Uma futura política de exclusão exige definir retenção institucional e respeitar auditoria/necessidade de revisão.

## Backups locais automáticos

Scripts `run-maintenance-backup.ps1` e `install-local-backup-task.ps1` atendem separadamente `demo` e `instagram-lab`. Não usam o banco principal `mkoperation` nem a porta 5432. Validam diretório/processo/porta do cluster; se estiver encerrado, abrem somente PostgreSQL em leitura, sem iniciar Spring, workers ou Meta.

O dump temporário fica em pasta privada no diretório temporário do Windows, fora do OneDrive. Só o arquivo criptografado em blocos autenticados por DPAPI é persistido em `.local/maintenance/<instância>/backup-*/database.dump.dpapi`. Manifesto traz SHA-256, data e resultado da conferência. Quando existe `secrets.xml`, sua cópia protegida por DPAPI também é preservada. **Essa proteção depende do usuário/máquina Windows; não é um backup portável entre servidores.** Uma estratégia externa de desastre/exportação segura continua necessária para produção.

Com `-VerifyRestore`, o script restaura numa base nova descartável, sem aplicativo, e compara as tabelas duráveis quando não há envios agendados/em andamento. A tabela operacional `worker_heartbeats` é incluída no dump/restauração, mas excluída da comparação com a fonte em movimento; essa exceção fica explícita em `volatileTables` no manifesto. Também confere o ciclo completo de criptografia. Se dados duráveis mudarem durante a comparação, o backup é preservado e a conferência deve ser repetida sem atividade. Não alegar que houve comparação integral quando a fila impediu esse passo.

Retenção inicial: 30 dias, mantendo ao menos os dois backups mais recentes. Só pastas com manifesto desse script, hash válido e caminhos comprovadamente contidos no projeto são elegíveis; backups antigos de outros roteiros não são removidos. Nenhuma mídia do sistema é apagada.

As tarefas diárias usam o usuário Windows atual, sem senha persistida e sem elevação: demonstração às **09:00**, laboratório às **09:30**, no horário local do Windows. Precisam de computador ligado e usuário conectado; tarefas atrasadas podem executar depois. Falhas têm repetição limitada. O painel mostra a última tentativa/backup deste banco, sem caminhos ou credenciais.

Comandos manuais:

```powershell
.\scripts\run-maintenance-backup.ps1 -Instance demo -VerifyRestore
.\scripts\run-maintenance-backup.ps1 -Instance instagram-lab -VerifyRestore
.\scripts\install-local-backup-task.ps1 -Instance demo
.\scripts\install-local-backup-task.ps1 -Instance instagram-lab -At '09:30'
# Remover somente a tarefa deste projeto, preservando os backups:
.\scripts\install-local-backup-task.ps1 -Instance demo -Remove
```

A restauração operacional deve ocorrer em base separada e ser conferida antes de qualquer troca de ambiente. `maintenance-crypto.ps1` oferece `Unprotect-MaintenanceDump` para descriptografar em uma pasta temporária privada sob o mesmo usuário Windows. Nunca apontar um restore automaticamente para o banco existente.

## Atualizações de sessão

A continuação assíncrona do canal de eventos tem uma exceção de autorização estritamente para GET `/api/session/events`, dispatch ASYNC e marcador interno colocado após autenticação. A requisição inicial, outros caminhos e outros dispatches continuam protegidos. Completamentos repetidos/desconexões são tratados sem ampliar permissões gerais. Referência: [Spring Security — autorização de dispatches](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html).
