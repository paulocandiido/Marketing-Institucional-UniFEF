# Revisão de funcionamento e segurança — 09/11/2026

> Registro da avaliação anterior às correções. Paulo autorizou implementá-las, preservando oito caracteres e 2FA opcional. Consulte [correções e estado de implantação](security-fixes.md); os achados abaixo não devem ser confundidos com uma conferência posterior da VPS.

O sistema tem controles importantes de autenticação e autorização, mas a revisão encontrou falhas e riscos de disponibilidade que precisam de correção. **Não há evidência suficiente para declarar resistência a DDoS ou ausência de vulnerabilidades.** As prioridades imediatas são o acesso administrativo da VPS, o controle de requisições e o limite de corpo dos pedidos de ativação.

Esta entrega é uma avaliação. Não houve alteração de aplicação, dados, firewall, SSH, credenciais ou serviço na VPS; não foram executados ataques de carga, força bruta, publicações ou cadastros reais. A política aprovada de **oito caracteres e 2FA opcional** foi preservada.

## Escopo e identificação da versão

- Revisão dos componentes de login, sessão, MFA, ativação/recuperação, autorização por área/curso, mídia, publicação/agendamento, consultas e implantação.
- Testes com Java 17 e PostgreSQL 17 temporário e isolado, sem usar o banco online ou o banco pessoal `mkoperation`.
- Verificação externa pequena: 11 GETs HTTPS, um redirecionamento HTTP e uma conexão TCP a cada uma de seis portas. Mais três GETs HTTPS compararam os arquivos públicos de login/ativação/recuperação por SHA-256. Nenhuma tentativa de login online.
- Inventário de leitura executado pelo proprietário na VPS: **09/11/2026, 20:44:46 de Brasília**. Consulta de opções efetivas globais do SSH, portas, UFW, serviço, permissões de arquivos e lista de atualizações já armazenada no APT. Não leu conteúdos de credenciais nem executou `apt update`.
- Recibo da atualização: **09/11/2026, 16:06:53 de Brasília**, JAR `aea6fe5af7215e25db3486a016b334bd0872f2e9901e56c6162decf3e4a23698`. Os três recursos públicos corresponderam aos fontes auditados na comparação das 20:51. Isso confirma o recibo e a interface; não equivale a obter o hash do processo remoto por uma sessão autenticada nesta revisão.
- Git permanece na organização anterior, com o projeto apresentado como não rastreado pelo repositório superior. Não foi reorganizado.

## Achados e prioridades

P1 significa tratar com prioridade na exposição online. P2 significa correção importante na próxima etapa. São prioridades desta revisão, sem atribuição de CVSS ou alegação de exploração ocorrida.

### 1. P1 — SSH permite login direto de root por senha pela Internet

**Confirmado na VPS.** `sshd -T` retornou `permitrootlogin yes`, `passwordauthentication yes`, `authenticationmethods any`, `maxauthtries 6` e `maxstartups 10:30:100`. UFW libera 22/tcp para qualquer origem IPv4/IPv6. A consulta do serviço Fail2ban retornou `inactive`; ela não comprova a presença de outro bloqueador externo.

O SSH possui limites próprios de tentativas por conexão e de conexões ainda não autenticadas. Entretanto, a senha do administrador máximo continua sendo um alvo de autenticação remoto. Uma senha comprometida pode dar controle integral da máquina; o 2FA da aplicação não protege o SSH.

**Encaminhamento:** preparar usuário administrativo com sudo e chave protegida, testar seu acesso em uma segunda sessão e preservar o console de recuperação. Somente depois restringir login direto de root/autenticação por senha e avaliar restrição por origem e bloqueio de tentativas. Não desligar o acesso atual antes desse teste. A semântica dessas opções está no [manual oficial do OpenSSH](https://man.openbsd.org/sshd_config).

### 2. P1 — Não foi comprovada uma defesa geral contra excesso de requisições/DDoS

**Lacuna de configuração confirmada; capacidade sob ataque não medida.** O Caddyfile examinado e sua versão no projeto não apresentam política explícita de tamanho de corpo, tempos de leitura, limitação geral de requisições ou access log. O código limita login e alguns fluxos públicos, mas não aplica um orçamento geral a sessões anônimas, consultas, recursos estáticos e downloads.

O endpoint CSRF precisa estar público e usa sessão no servidor. Uma sondagem local de apenas 20 requisições sintéticas independentes criou 20 sessões. Isso é comportamento funcional esperado, mas, sem controle de entrada, representa uma superfície de consumo de recursos. Não foi produzido esgotamento de memória.

Não se deduz que o Caddy não possua limites internos padrão, nem que o provedor não tenha mitigação de rede. A proteção contratada da Locaweb não foi verificada. Firewall liberando HTTPS e limite de tentativas de senha **não demonstram resistência a DDoS**. A proteção precisa considerar aplicação e rede/provedor, conforme a [orientação OWASP sobre DoS](https://cheatsheetseries.owasp.org/cheatsheets/Denial_of_Service_Cheat_Sheet.html).

**Encaminhamento:** definir limites por rota/origem e de concorrência, orçamento para sessões anônimas, tempo de leitura e corpos JSON/formulários. Preservar os uploads de vídeo autorizados com política própria. Confirmar mitigação upstream/CDN/WAF e proteção da origem antes de anunciar resistência a ataques distribuídos. Não implantar um limite único que inviabilize vídeos ou o download de mídia pela Meta.

Referências no projeto: `deployment/linux/Caddyfile:1`, `security/SecurityConfiguration.java:75`, `controller/AuthenticationController.java:9`, `application.properties:21` (Java sob `src/main/java/com/mkservice/mkoperation`, propriedades sob `src/main/resources`).

### 3. P2 — Ativação sem Content-Length escapa do teto de 4 KiB do filtro

**Falha reproduzida localmente.** Em `ActivationRateLimitFilter.java:22`, corpos com tamanho declarado acima de 4096 são recusados. Na linha 31, a leitura limitada por `RecoveryRequestBody` é aplicada somente a recuperação de senha. Os dois endpoints de ativação não recebem essa proteção quando o comprimento é desconhecido, como em transferência chunked.

Sondagem com 8192 bytes e comprimento desconhecido: tanto `/api/account-activation` quanto `/api/account-activation/inspect` entregaram todos os bytes à próxima etapa. O mesmo corpo com comprimento conhecido recebeu 413; recuperação sem comprimento foi limitada. A reprodução foi no filtro/stream, sem enviar esse corpo à VPS e sem demonstrar queda do servidor.

CSRF e validação do token continuam obrigatórios; isto **não permite ativar uma conta sem convite**. O problema é permitir que conteúdo excessivo chegue à desserialização antes de se verificar sua validade.

**Correção indicada:** limitar a leitura efetiva em todos esses endpoints, independentemente do cabeçalho, com resposta sanitizada e testes de comprimento ausente, leitores e fronteira de tamanho. Manter o limite de tentativas existente.

### 4. P2 — A última pessoa da Direção pode desativar seu próprio acesso

**Falha funcional confirmada no serviço.** `AccessService.java:94` valida o papel da Direção e bloqueia a linha do destinatário, mas não verifica se restará outra conta ativa da Direção. `AccessController.java:54` expõe a operação e `static/assets/app.js:97` permite alterar o próprio status na interface.

Uma chamada ao serviço com uma única pessoa da Direção e repositórios substituídos desativou a própria conta. Não foram desativadas contas reais. Como a recuperação não reativa conta revogada, o procedimento pode deixar a instituição sem administração pela interface.

**Correção indicada:** impedir a desativação do último administrador ativo no backend com garantia transacional, inclusive diante de duas desativações concorrentes. A interface deve explicar a recusa. Não criar um bypass público de recuperação.

### 5. P2 — O limitador de login também permite bloquear temporariamente uma conta conhecida

**Comportamento reproduzido localmente.** `LoginAttemptLimiter.java:29` consome uma cota por IP e por usuário normalizado antes de verificar a senha. Dez chamadas sintéticas para a mesma identidade, vindas de origens diferentes, fizeram a tentativa seguinte de outra origem ser recusada. A janela é de cinco minutos e logins corretos também consomem a cota.

O limite por conta é uma proteção real contra adivinhação distribuída. O efeito colateral é indisponibilidade temporária direcionada, sem precisar conhecer a senha. Os contadores são locais em memória, têm teto e são reiniciados com o processo; não constituem uma proteção distribuída. Não foram realizadas tentativas de senha contra pessoas reais.

**Encaminhamento:** avaliar atraso progressivo e tratamento separado para falhas, autenticação válida e reautenticação sensível; manter proteção por conta e por origem. A alteração precisa de testes para não permitir força bruta nem transformar bloqueios em permanentes.

### 6. P2 — Há limite de comprimento, mas senhas muito comuns ainda são aceitas

**Confirmado em `PasswordPolicy.java:12`.** O exemplo público e sintético `12345678` é aceito pela política atual; nenhuma conta foi criada com ele. Não foi encontrada comparação com uma lista de senhas comuns/comprometidas nesse validador. BCrypt protege o armazenamento, mas não impede que uma senha previsível seja adivinhada.

O mínimo de oito e a adesão opcional ao segundo fator são decisões expressas de Paulo, não regressões acidentais. Permanecem inalterados. A referência [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html#passwordver) diferencia 15 caracteres sem MFA e oito com MFA e orienta rejeitar senhas conhecidas/comuns. Portanto não declarar conformidade com essa referência para contas de oito sem segundo fator.

**Encaminhamento:** propor lista de bloqueio e orientação para senhas longas/gerenciador; incentivar MFA principalmente na Direção e no Marketing com publicação. Não exigir mistura arbitrária de caracteres, trocar senhas existentes ou tornar MFA obrigatório silenciosamente.

### 7. P2 — Preparação de mídia não limita todo o custo de recebimento e processamento

**Risco inferido do código, sem teste de esgotamento.** O limite multipart permite aproximadamente 1 GB por arquivo. O semáforo de dois vídeos e a conferência de espaço em `VideoSanitizer.java:33` são proteções positivas, mas são alcançados depois que o contêiner recebeu/interpretou o multipart. Não foi identificado orçamento global de concorrência/volume para os temporários dessa etapa.

`PublicationWorkflow.java:70` executa o preparo dentro da transação e chama a quota persistida somente na linha 133. Preparação lenta pode ocupar conexões/transações do banco e memória mesmo quando a mídia acabará rejeitada pela quota. A quota de mídia de 5 GiB usa trava transacional e protege o armazenamento persistido; não abrange todo o trabalho anterior nem os temporários do servlet. Não foi demonstrado upload anônimo atravessando a cadeia de segurança.

**Encaminhamento:** controle de admissão e espaço temporário antes do processamento pesado, concorrência também para imagens e redução do tempo de transação, com revalidação de usuário/versão ao persistir. Preservar o tamanho de origem aprovado e a conversão de vídeos; não restaurar o antigo bloqueio de 50 MB para uploads.

### 8. P2 — Registro de tentativas recusadas e manutenção do SO precisam de acompanhamento

**Confirmado no recorte consultado.** `SecurityAuditService.java:15` persiste login bem-sucedido; os caminhos de falha/429 examinados não registram um evento de autenticação recusada na auditoria. O Caddyfile consultado não habilita access log. Isso reduz visibilidade de abuso da aplicação, embora logs do systemd/SSH e outros mecanismos possam existir. Não foi auditado um serviço externo de monitoramento.

O cache local do APT listou **55 pacotes atualizáveis**, incluindo kernel, GLib e Kerberos. Isso **não significa 55 vulnerabilidades**, nem permite associar CVEs apenas pelo número upstream: distribuições fazem backports. O cache não foi atualizado nesta consulta e não havia reinício pendente naquele instante.

**Encaminhamento:** eventos sanitizados/amostrados para falhas e limites, alertas e retenção sem senhas, códigos, tokens ou URLs assinadas. Fazer manutenção planejada do SO após backup e conferência de acesso, revisando os avisos oficiais dos pacotes. Não executar atualização/reinício automático como efeito desta auditoria.

## Controles que funcionaram no recorte verificado

- Login pessoal com BCrypt custo 12, sessão no servidor, validação CSRF e respostas genéricas de autenticação. Logout e mudança de senha invalidam sessões.
- Rechecagem de usuário ativo/revisão de acesso no backend. Testes negativos cobrem revogação com sessão aberta e bloqueio de trabalhos pendentes após retirada da autorização.
- Autorização por área e vínculo de curso, com testes para acesso a recursos de terceiros e aprovação exclusivamente pelo coordenador do destino. Direção/Coordenação não ganham permissão de postar apenas por seu papel.
- MFA habilitado exige fator antes da sessão autenticada; recuperação não o remove. Testes cobrem repetição do código e uso único de recuperação/ativação.
- Aprovação e confirmação vinculadas à versão, controle de falhas por destino, reconciliação do resultado desconhecido e impedimento de repetir destinos já concluídos, nos testes locais com Meta substituída.
- Consultas examinadas usam parâmetros e listas permitidas para ordenação. Os fluxos revisados escapam texto no frontend e servem CSP restritiva. Não foi demonstrada exploração de SQL injection, XSS ou execução remota nesta avaliação; isso não prova ausência em toda a aplicação.
- Mídia inspecionada por conteúdo/dimensões, conversão e argumentos fixos do processo de vídeo, com timeout. Tokens Meta e segredos MFA são cifrados; não foram consultados seus valores na VPS.

Na verificação pública:

| Verificação | Resultado observado |
| --- | --- |
| HTTPS | Certificado aceito pela validação normal do cliente; HTTP redirecionou com 308 |
| Cabeçalhos | HSTS, CSP, `nosniff`, `DENY`, `no-referrer` e proibição de cache presentes |
| Cookie da sessão CSRF | `Secure`, `HttpOnly` e `SameSite=Lax`; valor não coletado no relatório |
| APIs pessoais/administrativas sem login | `/api/me`, usuários, cursos, perfis, publicações e auditoria retornaram 401 |
| Caminhos de diagnóstico/configuração | `/actuator/health` e `/.env` retornaram 401; conteúdo não exposto nessa consulta |
| Portas externas sondadas | 22/80/443 acessíveis; 5432/8080/2019 não acessíveis da origem de teste |

O inventário real confirmou PostgreSQL em loopback, app em loopback e API administrativa do Caddy em loopback. UFW ativo com entrada negada por padrão; somente SSH/HTTP/HTTPS liberados. O serviço roda como `unifef-preview`, com `NoNewPrivileges`, `PrivateTmp`, `ProtectHome`, `ProtectSystem=strict`, teto de memória 1,5 GiB e 256 tarefas. Arquivo de runtime/credenciais com modo 600/root e diretório de credenciais 700/root. Esses controles reduzem exposição e alcance de incidentes, sem garantir disponibilidade.

## Dependências e resultado dos testes

- A execução completa percorreu **418 testes Java**: 417 passaram e um teste antigo ainda tratava oito caracteres como senha inválida. Foi ajustado somente esse dado sintético para sete, em `AccessServiceTest.java:124`. A classe foi reexecutada: **9/9 aprovados**, build bem-sucedido. Resultado consolidado dos 46 relatórios: **418 casos, zero falhas/erros/ignorados**. Não houve segunda execução integral depois dessa correção.
- **120 testes JavaScript aprovados** na rodada desta revisão, zero falhas/ignorados.
- Sondagens adicionais limitadas, em processo local, confirmaram os comportamentos descritos nos itens 2–6. Usaram 8 KiB, vinte sessões simuladas e dez chamadas ao limitador; não houve carga significativa, rede de ataque, banco real ou credenciais reais.
- Inventário de **82 coordenadas Maven** de bibliotecas do JAR consultado na API pública OSV: nenhuma correspondência devolvida naquele momento. Apenas nomes/versões públicos foram enviados. Um artefato de empacotamento, `spring-boot-jarmode-tools-4.1.2.jar`, não foi resolvido automaticamente e ficou fora da consulta. Não é uma certificação das dependências e não cobre pacotes Ubuntu/ffmpeg/Caddy, zero-days, configuração ou todo o código transitivo. [API oficial OSV](https://google.github.io/osv.dev/api/).
- PostgreSQL temporário encerrado pelo roteiro ao finalizar. Nenhuma publicação ou integração externa real foi executada pelos testes.

## Ordem recomendada para as correções

1. Fechar a falha de limite de corpo e proteger a última conta da Direção; são mudanças pequenas de backend, com casos negativos e concorrência.
2. Preparar a transição segura do SSH e planejar atualizações do SO, preservando console e acesso testado antes de qualquer bloqueio.
3. Definir proteção de entrada da aplicação/provedor, com orçamentos por rota e testes de carga **em ambiente separado**, para dimensionar e evitar prejudicar uploads/Meta.
4. Ajustar o efeito colateral do limitador, admissão de mídia e observabilidade; propor bloqueio de senhas comuns respeitando as decisões de produto.

Não há um número de requisições por segundo ou tamanho de DDoS suportado que possa ser informado com esta evidência. Não foi conduzido pentest autenticado da VPS, teste de saturação, auditoria integral de backups/custódia, comprometimento do host, phishing ou revisão de todos os fornecedores. A revisão encontrou problemas concretos e confirmou controles; não autoriza declarar o sistema invulnerável ou o endurecimento concluído.

## Evidências locais privadas

Os arquivos de apoio ficam ignorados pelo Git: `.local/security-review/public-checks.json`, `vps-read-only.json`, `local-probes.json`, `dependency-inventory.json`, `osv-request.json`, `osv-response.json`; logs em `.local/security-review-full-java.log`, `.local/security-review-access-retest.log`, `.local/security-review-js.log`. A comparação da interface está em `.local/vps-access/public-password-eight-update-check.json`.

Esses relatórios guardam metadados sanitizados, não senhas/tokens. Não publicar indiscriminadamente inventários e configuração da infraestrutura. A única mudança em fonte executável desta revisão foi no **teste** obsoleto; as falhas de produto/infra acima continuam abertas.
