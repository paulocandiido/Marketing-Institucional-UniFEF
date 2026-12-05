# Cadastro e ativação — UniFEF Comunica

Decisão de Paulo em 30/10/2026: **link de ativação para a pessoa escolher a própria senha**. Somente a Direção cadastra usuários e define área, cursos e permissões. Não há cadastro público, seletor de área no login, SSO ou envio automático por e-mail/WhatsApp nesta etapa.

## Operação

O campo **Usuário** aceita nome e sobrenome com espaço, por exemplo
`Guilherme Moraes` (alteração aprovada em 08/11/2026). O acesso é salvo como
`guilherme moraes`; maiúsculas e espaços repetidos não distinguem contas.
O identificador continua único, com 3 a 100 caracteres, e os logins existentes
continuam funcionando. O campo **Nome completo** preserva sua função de exibição.

Política aprovada em **09/11/2026**: a senha escolhida pela pessoa deve ter ao menos
**8 caracteres**, com limite de 72 bytes UTF-8. Verificação em duas etapas permanece
opcional; quem já a ativou continua precisando do segundo fator. Recuperação e
troca de senha seguem o mesmo mínimo, sem alterar senhas já cadastradas. Esta
mudança foi aplicada na VPS em **09/11/2026, às 16:06 de Brasília**, com recibo e
três arquivos públicos correspondentes aos fontes testados.

A aceitação de espaços no usuário foi aplicada na VPS em **09/11/2026, às 13:22
de Brasília**, com recibo e arquivo público conferidos. A atualização posterior
de senha/2FA também está confirmada; não é necessário repetir o atualizador
para essas duas entregas. A [revisão de segurança](security-review-2026-11-09.md)
registra riscos e próximas correções, sem alterar a política aprovada.

Informe a senha root apenas nos prompts SSH/SCP. O resultado esperado é
`UNIFEF_APPLICATION_UPDATED_OK`. Há uma breve reinicialização da aplicação;
este procedimento não recria o banco nem renomeia usuários existentes.

1. Direção abre **Usuários e permissões → Novo usuário** e informa nome, usuário e e-mail.
2. Seleciona Marketing, Coordenação ou Direção. Coordenação exige ao menos um curso ativo; somente Marketing pode receber **Pode publicar e agendar**, inicialmente desmarcado.
3. **Gerar link de ativação** cria a conta e os vínculos em uma transação. A conta aparece como **Aguardando ativação** e não pode entrar no sistema.
4. A Direção copia o link na janela apresentada e o entrega somente à pessoa cadastrada. O link fica disponível apenas naquela janela, tem validade de **24 horas** e uso único. Não é enviado automaticamente nem armazenado em texto no banco.
5. A pessoa abre o link, confere seu usuário, informa e confirma a própria senha. Depois entra pelo login normal; ativação não autentica automaticamente.
6. Se o link vencer ou for perdido, a Direção usa **Gerenciar → Gerar novo link de ativação**. O anterior deixa de valer. Contas já ativadas não recebem link de primeiro acesso novamente; usam o fluxo separado de [recuperação de senha](password-recovery.md).

Revogar o acesso impede ativação. Reativar a conta não restaura links antigos. Revogar/alterar a revisão de acesso da Direção que emitiu o link também o invalida; outra conta da Direção pode emitir um novo. Usuários existentes não são forçados a ativar novamente nem recebem senha nova.

## Endereço e entrega

O link usa a origem pela qual a Direção abriu a central. **Um endereço com `127.0.0.1` só funciona no mesmo computador.** Para outras pessoas acessarem em seus equipamentos, a central precisa estar disponível em um endereço de rede adequado; em produção, HTTPS e domínio configurados. Isso não abre portas, instala servidor, cria túnel ou publica a aplicação automaticamente.

A Direção entrega o link por um canal institucional apropriado. A aplicação não dispara mensagens reais. Não registrar nem enviar links ativos, senhas ou tokens em Git, logs, documentação, capturas ou conversa de suporte.

## Contratos e proteção

| Endpoint | Acesso |
| --- | --- |
| `POST /api/users/invitations` | Direção: nome, usuário, e-mail, área, cursos e permissão de publicar; retorna ID, caminho de ativação e validade uma única vez |
| `POST /api/users/{id}/invitation` | Direção: novo link somente para conta ativa aguardando ativação |
| `POST /api/account-activation/inspect` | Portador do link: token no corpo; retorna somente nome e usuário |
| `POST /api/account-activation` | Portador do link: token, senha e confirmação no corpo; 204 sem login automático |

Todos os POSTs mantêm CSRF. Rotas públicas de ativação têm limite de 100 requisições por IP em cinco minutos, sem guardar tokens na limitação. Permissões/cursos não são aceitos na ativação; o servidor usa exclusivamente o cadastro autorizado pela Direção.

- Token aleatório de 256 bits, URL-safe; somente seu SHA-256 é armazenado. Os DTOs de segredo têm `toString` redigido.
- Token fica no fragmento do link, não na consulta HTTP; ao abrir, é retirado imediatamente da URL e mantido apenas em memória. Atualizar a página exige reabrir o link recebido. Nenhum token em localStorage/sessionStorage.
- Respostas sensíveis usam `no-store`; cabeçalho `Referrer-Policy: no-referrer`. A interface não exibe o link integral salvo se a cópia automática falhar e a pessoa precisar copiá-lo manualmente.
- Conta pendente é rejeitada no login, na validação da sessão e no serviço de autorização, inclusive com sessão forjada. Estado do destinatário, revisão de acesso e emissor são conferidos sob bloqueios transacionais; consumo do token também confere expiração. Reemissão e uso concorrente não autorizam reaproveitamento.
- Senhas seguem a política aprovada em 09/11/2026: mínimo 4 na demonstração isolada e 8 fora dela, até 72 bytes UTF-8; BCrypt custo 12. Senha e confirmação precisam coincidir; 2FA permanece opcional.
- Auditoria registra cadastro, emissão/reemissão e ativação sem token, senha, hash do token ou conteúdo do link.

Referência de segurança: [OWASP — Forgot Password Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html), aplicada ao uso de tokens para definição inicial de senha; este recurso não implementa recuperação de senha ou verificação de e-mail.

## Compatibilidade e migração

V10 adiciona `app_users.activation_pending`, inicialmente falso nos registros existentes, e a tabela `user_invitations`. Não altera senhas, áreas, vínculos, permissões ou dados anteriores. Migrações continuam opt-in e o banco principal não é alvo dos testes.

O endpoint administrativo anterior `POST /api/users`, que recebe senha inicial, permanece restrito à Direção por compatibilidade com provisionamento e clientes existentes; não é usado pelo novo formulário da interface. Contas criadas por convite obrigatoriamente passam pela ativação. Cadastro inicial da primeira Direção e configurações locais existentes são preservados.
