# Correções da revisão de segurança

Implementação autorizada por Paulo após a [revisão de 09/11/2026](security-review-2026-11-09.md). **Senha mínima de oito caracteres e 2FA opcional permanecem.** Senhas existentes não são trocadas. Quem já ativou 2FA continua precisando do código ao entrar; recuperação de senha não remove o segundo fator.

## Situação da entrega

**Implantação concluída e conferida em 10/11/2026.** Aplicação atualizada às 12:25, configuração de segurança confirmada às 15:48 e retorno após reinício conferido às 15:51, horários de Brasília. Os recibos de aplicação, chave, backup e configuração correspondem; quatro consultas HTTPS posteriores passaram. O inventário anterior de root/senha é histórico e não descreve mais a configuração confirmada.

SSH agora exige a chave `unifef-comunica-admin-v2`; senha root permanece para o console da Locaweb. Ubuntu atualizado, Fail2ban e serviços confirmados pelo instalador; reinício verificado sem pendência indicada no recibo. Senha mínima de oito e 2FA opcional preservados. Evidência privada: `.local/vps-access/security-delivery-completion.json`. Os comandos de instalação/retomada abaixo ficam como referência do procedimento executado, sem necessidade de repeti-los para concluir esta entrega.

Não há nova migração, limpeza de banco, cadastro de demonstração, publicação no Instagram ou configuração SMTP nesta etapa. Java 17, PostgreSQL 17, a estrutura do projeto e as três áreas são preservados.

## Aplicação

| Achado | Correção |
| --- | --- |
| Corpo de ativação/recuperação sem Content-Length | Leitura limitada a 4 KiB, incluindo envio em partes; resposta 413 sem repetir o conteúdo recebido. |
| Última Direção podia desativar o próprio acesso | Trava transacional e contagem de acessos ativos; recusado se não restar outra pessoa da Direção. Convite pendente não conta como acesso disponível. |
| Limitação de login também consumia logins corretos | Quota por conta baseada em falhas, separada da reautenticação; concorrência do login limitada antes do BCrypt. |
| Bloqueio direcionado de um usuário conhecido | Navegador com login completo anterior pode usar uma prova opaca de 24 horas para a quota de falhas daquele navegador. Continua exigindo senha e, se habilitado, MFA. Não é “lembrar 2FA” nem concede acesso. |
| Senhas muito previsíveis | Lista local pequena de senhas comuns, aplicada ao definir/trocar a senha, sem enviar a senha a serviços externos. Não é uma base completa de senhas vazadas. |
| Sessões anônimas no endpoint CSRF | Repositório de token em cookie HttpOnly/SameSite=Lax; em HTTPS, Secure e prefixo `__Host-`. Máscara contra BREACH preservada. Autenticação continua por sessão no servidor. |
| Consumo de recursos | Orçamentos de requisições e concorrência, tamanho de corpo, admissão de upload antes do multipart e limites dos temporários. |
| Transações abertas durante conversão | Preparação fora da transação; antes de persistir, revalida acesso, revisão, escopo e versão em transação curta. Revogar durante o preparo impede salvar. |
| Pouca visibilidade das recusas | Contadores agregados por minuto para falhas/limites, sem usuário, IP, corpo, credencial ou URL assinada. |

Por pessoa, até **cinco sessões simultâneas**: o sexto login encerra a mais antiga, preservando o novo acesso. Revogação continua encerrando todas as sessões; nenhuma restrição depende apenas de esconder botões.

Os limites iniciais consideram a VPS de 4 GB: até 48 requisições simultâneas, quatro corpos de formulário/JSON anônimos, dois logins em verificação, dois uploads e um upload por pessoa; preparo de imagem serializado e quatro downloads simultâneos. Orçamentos por origem consideram que várias pessoas podem usar a mesma rede. Respostas de ocupação usam 429/503 e `Retry-After`; espaço insuficiente usa 507. Não há descarte silencioso de conteúdo.

Mantido o teto de origem de **1.000.000.000 bytes** por arquivo, já aprovado para vídeos. Isso não amplia os limites da API Instagram nem permite formatos inválidos. A reserva de temporários pode recusar um envio quando não há recursos livres; tentar mais tarde é diferente de a publicação ter sido concluída.

Os contadores e a prova de navegador são locais ao processo. Reiniciar perde os contadores/provas, mas não permite autenticação sem senha/MFA. Um navegador novo ainda pode sofrer a janela de bloqueio por conta sob abuso distribuído. Limites locais **não garantem proteção contra DDoS de rede**.

## VPS: atualização com acesso preservado

Após terminar ou suspender os envios/agendamentos, execute no PowerShell **do PC**, sem publicar ou subir arquivos durante a manutenção:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\apply-linux-security-fixes.ps1"
```

O roteiro:

1. Aplica o JAR conferido pelo atualizador existente, se a versão ainda não estiver instalada. Preserva usuários, mídia, conexões e configurações.
2. Cria backup novo cifrado, testa restauração em banco isolado e copia o arquivo cifrado para o PC. Escolha uma senha exclusiva de pelo menos 16 caracteres e guarde-a para restaurar; essa é a senha **do backup**, não dos usuários da Central.
3. Cria, se necessário, uma chave ED25519 em `%USERPROFILE%\.ssh\unifef-comunica-admin`, fora do projeto/OneDrive. Escolha uma frase de proteção forte nos prompts do `ssh-keygen`; o roteiro não recebe nem registra essa frase. Não sobrescreve chave existente.
4. Adiciona somente a chave pública e **testa outra conexão exclusivamente por chave antes de desabilitar senha no SSH**. A identidade do servidor continua fixada à impressão digital conferida no console.
5. Atualiza os pacotes Ubuntu disponíveis e instala Fail2ban. Em seguida aplica limites/logs do Caddy e SSH por chave. Pacotes podem reiniciar serviços; pode haver breve indisponibilidade.
6. Confirma uma nova conexão por chave e HTTPS/serviços. Se o Ubuntu indicar reinício pendente, recusa executá-lo com envios reais pendentes, reinicia e confere mudança de boot, serviços, PostgreSQL em loopback e HTTPS.

Digite senhas/frases **somente nos prompts locais do SSH/ssh-keygen/backup**. Não envie senha, chave privada ou arquivo de backup na conversa. Preserve o acesso ao console da Locaweb e a senha root para recuperação. A chave privada permanece no PC; somente sua parte pública é enviada à VPS.

O acesso administrativo desta entrega permanece **root por chave**, para conservar os roteiros atuais. Login root por senha e autenticação interativa de senha deixam de ser aceitos pelo SSH; a senha do console não é alterada. Migrar para operador separado com sudo é uma melhoria posterior, não algo já implantado por este roteiro.

Fail2ban limita tentativas SSH e preserva a origem administrativa usada na manutenção na lista de exceções. Não é WAF nem proteção de banda. O UFW mantém a política existente; banco, app e administração do Caddy permanecem em loopback.

O Caddy recebe teto de corpo compatível com os vídeos aprovados, cabeçalhos de até 32 KB, leitura de cabeçalhos em dez segundos e tempos maiores para transferência de mídia. O access log é limitado/rotacionado e remove URI, query, cabeçalhos de requisição/resposta e usuário, para não gravar códigos OAuth, cookies ou assinaturas temporárias. Não instalar plugin de limitação incompatível com o Caddy existente.

### Retorno em caso de falha

- Identidade SSH divergente, backup sem restauração comprovada, hash incorreto, configuração Caddy personalizada ou envio real pendente interrompem a etapa antes da mudança protegida.
- Após a atualização de pacotes e antes de restringir o SSH, é criado um retorno temporizado de cinco minutos para **configurações de SSH, Caddy e Fail2ban**. Só é cancelado após outra conexão por chave e conferência dos serviços.
- Esse retorno **não desfaz pacotes APT**, não troca o JAR e não restaura o banco. Não é um rollback completo da máquina nem sobrevive a qualquer falha de energia/reboot inesperado.
- Se houver erro, mantenha a janela e informe somente a etapa/mensagem. Não repita instalação inicial, reset do banco, troca de chave do host ou reinício às cegas. O console da Locaweb continua sendo a recuperação independente do SSH.
- Os roteiros de atualização, backup e diagnóstico passam a usar a chave configurada; perfil local inválido não provoca fallback silencioso para senha.

Conclusão esperada: `UNIFEF_SECURITY_DELIVERY_CONFIRMED_OK`. Recibos privados em `.local/vps-access/`: atualização da aplicação, backup verificado, `security-request.json` e `security-success.json`. O último só é escrito após confirmação da conexão/serviços; eventual reinício ganha conferência separada. Não publicar inventários e recibos indiscriminadamente.

### Retomada após a interrupção no teste de chave — 10/11/2026

A aplicação já foi atualizada e o backup novo foi cifrado, restaurado isoladamente e copiado. A instalação da chave pública foi confirmada pelo terminal, mas o teste seguinte parou. Reproduzida uma falha no comando inline com aspas/backslash na fronteira de executáveis do Windows PowerShell 5.1. O teste agora consulta `id -u`, sem aspas internas, e exige código SSH zero e exatamente a identidade root. Uma falha real de autenticação continua impedindo qualquer restrição do SSH. Não deduzir que a chave autenticou apenas pela reprodução local do problema.

Para essa etapa interrompida, use:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\apply-linux-security-fixes.ps1" -Resume
```

A retomada exige o recibo da aplicação correspondente e a etapa anterior identificada; não aceita acesso por chave já confirmado/configuração posterior sem revisão. Confere arquivo cifrado, hashes e comprovantes de restauração. Reaproveita o backup com até duas horas; se ele continuar íntegro mas estiver mais antigo, cria outro backup protegido antes de prosseguir. Falha nessa renovação interrompe a sequência. A VPS também confere a idade/hash antes de alterar a configuração. O instalador inicial e a limpeza de apresentação não são repetidos.

Digite a frase escolhida para a chave SSH quando aparecer `Enter passphrase for key`. A correção do roteiro, isoladamente, não comprova instalação; nesta entrega a execução posterior e os recibos confirmaram a conclusão registrada no início deste guia.

### Frase da chave anterior não desbloqueia o arquivo

O teste local do proprietário retornou `incorrect passphrase`/255 para `unifef-comunica-admin`. A retomada foi preparada para usar outro arquivo, preservando a chave anterior:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\apply-linux-security-fixes.ps1" -Resume -KeyPath "$env:USERPROFILE\.ssh\unifef-comunica-admin-v2"
```

Esse nome estava livre na preparação. O roteiro cria a nova chave se ausente e pede uma frase de proteção, confirmação e teste local de desbloqueio. Guarde essa frase. A parte pública derivada precisa corresponder ao arquivo `.pub`; falha de desbloqueio ou par divergente impede conexão nesta etapa. Só a parte pública é enviada à VPS, ainda pelo acesso atual; uma nova conexão exclusivamente por chave continua obrigatória antes da restrição de senha. Não sobrescrever/excluir a chave anterior nem redefinir a senha dos usuários da Central.

## Verificação e acompanhamento

Os testes usam PostgreSQL novo e isolado, Meta/SSH fictícios, HTTP em loopback e temporários do projeto. Incluem falhas e concorrência; não há ensaio de carga na VPS. A validação do Caddy usa a versão oficial 2.6.2 com checksum do release conferido e verifica que valores sintéticos secretos não aparecem no access log.

Resultado final: **437 testes Java e 120 JavaScript aprovados**, sem falhas/erros/ignorados. Mais 58 verificações dos roteiros PowerShell sem rede, 12 de configuração/retorno/reinício em ambiente Bash sintético e o teste HTTP/redação do Caddy. Configurações, migrações, dependências e interface do JAR foram comparadas com a versão instalada e permaneceram idênticas; somente classes Java das correções diferem. Evidência privada: `.local/vps-access/security-fixes-check.json`.

Depois da execução, conferir o login pessoal, as três áreas conforme permissões, cadastro por ativação e envio de mídia autorizado. Os testes reais de Instagram continuam dependendo de perfil conectado, Marketing habilitado e confirmação de versão; a manutenção não publica automaticamente.

Para investigar eventos sem abrir segredos, um administrador pode consultar na VPS:

```bash
journalctl -u unifef-comunica --since '30 minutes ago' --no-pager | grep security_event=
fail2ban-client status sshd
```

Contadores agregados exigem acompanhamento; não há um serviço externo de alerta contratado ou configurado nesta entrega. Confirmar com a Locaweb a mitigação de rede disponível e seus limites antes de afirmar resistência a DDoS. Atualizações e verificações periódicas continuam necessárias.

Referências primárias: [CSRF do Spring Security](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html), [opções do OpenSSH](https://man.openbsd.org/sshd_config) e [prevenção de DoS da OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Denial_of_Service_Cheat_Sheet.html).
