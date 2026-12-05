# Recuperação de senha pela Direção

Decisão de Paulo em 08/11/2026: **somente a Direção gera e entrega links de
recuperação**, por e-mail cadastrado ou cópia manual. Esta decisão substitui o
pedido automático no login. O proprietário ainda não possui remetente/SMTP:
**envio de e-mail desativado por padrão**. Atualizar o JAR não habilita o SMTP.

## Fluxo de recuperação

1. A pessoa procura a Direção. No login, **Esqueci minha senha** apresenta essa
   orientação, sem formulário de solicitação automática.
2. A Direção confere a identidade e o endereço cadastrado, abre **Usuários e
   permissões → Gerenciar → Recuperar senha**.
3. Com SMTP configurado, escolhe **Enviar ao e-mail cadastrado** ou **Copiar link**.
   Sem SMTP, pode copiar e entregar diretamente por um canal confiável. O endereço
   de destino não pode ser substituído nessa operação; se estiver errado, corrigir
   o cadastro antes. Não há marcador automático de e-mail verificado.
4. O envio entra em uma fila privada. A confirmação **Envio solicitado** indica
   enfileiramento, não chegada à caixa de entrada. O SMTP não bloqueia a resposta
   HTTP nem o agendador de publicações.
5. O link HTTPS vale por uma hora desde a emissão, tem uso único e um novo link
   invalida o anterior. No PostgreSQL, o token de 256 bits fica apenas como SHA-256.
6. A pessoa abre o link, escolhe e confirma a própria senha. A troca encerra as
   sessões anteriores. Área, cursos, permissão de publicar e MFA são preservados.
7. Com SMTP habilitado, um aviso confirma a alteração, sem incluir senha ou código.
   A pessoa volta ao login normal, incluindo o segundo fator quando ativado.

A Direção nunca precisa definir ou conhecer a nova senha. Recuperação não reativa
conta bloqueada. Outra pessoa ativa da Direção pode gerar o link para um colega;
a chave pessoal de emergência da Direção continua disponível para quem a guardou.

## Preparar o remetente com segurança

A aplicação precisa de um provedor SMTP autorizado. Pode ser um serviço
institucional liberado pela TI ou outro remetente validado pelo provedor. O nome
público da VPS não concede controle do domínio `publiccloud.com.br` para enviar
mensagens. Não é necessário trocar o endereço do site para integrar um SMTP;
remetente e site podem usar domínios diferentes.

Campos opcionais, disponíveis também em `deployment/recovery-mail.env.example`:

| Variável | Uso |
| --- | --- |
| `MKOP_MAIL_ENABLED` | `false` por padrão; `true` somente após configurar o serviço |
| `MKOP_SMTP_HOST` | Host oficial do provedor, sem URL/caminho |
| `MKOP_SMTP_PORT` | 587 por padrão para STARTTLS; conforme o provedor |
| `MKOP_SMTP_IMPLICIT_TLS` | `false` para STARTTLS obrigatório; `true` para TLS implícito (normalmente 465) |
| `MKOP_SMTP_USERNAME` | Usuário autorizado no SMTP |
| `MKOP_SMTP_PASSWORD` | Credencial privada do SMTP, nunca em código ou conversa |
| `MKOP_MAIL_FROM` | Endereço remetente validado pelo provedor |
| `MKOP_PUBLIC_ORIGIN` | Origem HTTPS oficial já configurada na VPS; nunca derivada do cabeçalho Host |

TLS é obrigatório, com conferência do certificado do servidor. Há prazos de cinco
segundos para conexão, leitura e escrita; falha do SMTP não ocupa o agendador de
publicações. O aplicativo não imprime erros brutos do provedor, tokens ou e-mails.
O provedor pode exigir registros DNS de autenticação do remetente; seguir as
instruções do serviço escolhido. Não instalar um servidor de e-mail aberto na VPS.

A senha deve ser injetada por credencial privada do serviço/configtree existente,
com arquivo root `0600`, e nunca colada em comando que fique no histórico. Quando
o provedor estiver definido, preparar e conferir a configuração específica antes
de habilitar. Este guia não habilita o envio nem modifica a VPS. Depois, realizar
um ensaio com endereço autorizado, conferir caixa de entrada/spam e só então
liberar o uso. Atualizar o backup da configuração privada ao habilitar o SMTP;
credenciais novas não foram adicionadas automaticamente ao roteiro de backup.

## Fila e segurança

- `POST /api/users/{id}/password-recovery/email`: Direção ativa, CSRF e confirmação
  de identidade recente nas mesmas condições das outras ações de gestão. Retorna
  202 sem token ou endereço na resposta. O destinatário vem do cadastro do ID alvo.
- `POST /api/users/{id}/password-recovery`: gera o link para copiar, com as mesmas
  regras anteriores. Continua funcionando sem SMTP. Falha por SMTP desativado não
  invalida um link manual existente.
- O antigo `POST /api/password-recovery/request` não está mais disponível. Ocultar
  a opção na interface não substitui as verificações de papel no backend.
- Emissão auditada com a pessoa da Direção como autora. Revogar acesso ou alterar
  a revisão do emissor ou do destinatário invalida o link, inclusive na fila. O
  emissor deve continuar sendo Direção ativa quando o link for usado.
- Fila em `.local/recovery-mail`, privada e ignorada pelo Git: até mil arquivos
  cifrados com AES-GCM, chave derivada da chave MFA existente por HKDF-SHA256 com
  contexto próprio. Destinatários e links não ficam em claro no disco ou nos logs.
- O trabalhador aguarda o commit da emissão; rollback descarta o arquivo. No
  reinício, revalida o token persistido antes de enviar. A fila nunca gera links.
- Até três tentativas SMTP, com recuos de 30 e 120 segundos e o mesmo link. Cada
  entrega/aviso expira em até uma hora. Arquivos corruptos, vencidos e pedidos do
  antigo fluxo automático são descartados. Limitação de solicitações por emissor
  e destinatário, sem usar os contadores de login.
- Aceitação pelo SMTP não comprova chegada à caixa de entrada. Timeout pode gerar
  uma mensagem repetida com o mesmo link; nunca troca a senha automaticamente.
  Se falhar, a Direção pode gerar outro link e usar a cópia manual.
- Trocar o e-mail cadastrado incrementa a revisão e invalida links/sessões antigos.
  Links legados emitidos pela própria conta de Marketing/Coordenação não atendem
  à política atual e não são aceitos. Não há migração de esquema.
- O aviso de senha alterada é enfileirado após commit. Falha de e-mail não reverte
  a senha nem reabre sessões. Nada é enviado sem configuração.
- A fila é transitória e não está no backup anterior; perda exige novo link.
  Preservar a chave mestre e atualizar o backup privado ao habilitar o SMTP.
- As rotas públicas de inspeção/consumo continuam limitadas por IP e a 4 KiB de
  JSON, inclusive sem Content-Length. Receber o link não autentica automaticamente.

## Login e segundo fator

O antigo controle opcional **Código de verificação** foi retirado do formulário
inicial. Usuário e senha são enviados primeiro. Somente depois de validar a senha,
se a conta tem MFA, o servidor retorna `401 / MFA_REQUIRED`, encerra o contexto
parcial e a tela abre um passo próprio para o código. Não existe sessão com acesso
às APIs antes de validar o fator. A segunda requisição revalida senha e fator;
nenhuma senha/challenge é persistida no navegador. Voltar apaga senha e código.

Senha errada continua com resposta genérica, sem informar se há MFA. O código do
autenticador ou de recuperação continua obrigatório para quem já ativou o fator.
Redefinir senha por e-mail não remove MFA nem libera códigos reutilizados.

## Contratos preservados

**Usuários e permissões → Gerenciar → Recuperar senha**.
Conferir a identidade e entregar o link por canal confiável. Novo link invalida o
anterior; a emissão não troca a senha nem encerra sessões até o consumo.

Contratos anteriores permanecem: `POST /api/users/{id}/password-recovery`,
`POST /api/password-recovery/inspect` e `POST /api/password-recovery`. A chave
pessoal de emergência da Direção segue independente. Sem e-mail, chave ou outra
Direção disponível, a recuperação exige administração controlada.

Referências: [Spring Boot — Sending Email](https://docs.spring.io/spring-boot/reference/io/email.html)
e [OWASP — Forgot Password](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html).

