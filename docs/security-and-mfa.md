# Segundo fator e confirmação de identidade

Decisão de Paulo em **09/11/2026**: mínimo de **8 caracteres** para senhas de
usuários da Central e **2FA opcional**. Essa redução foi autorizada após explicar
o risco maior para contas sem segundo fator. Não implica conformidade com o
mínimo de 15 caracteres para autenticação somente por senha da referência NIST
SP 800-63B-4. Quem já ativou 2FA mantém a proteção; a nova política não o remove.
Senhas de banco, backup e instalação inicial da VPS mantêm seus critérios próprios.

O login continua pessoal, com senha BCrypt e sessão no servidor. O segundo fator
é TOTP (aplicativo autenticador), com período de 30 segundos, seis dígitos, janela
de um intervalo antes/depois e rejeição de contador já usado. A adesão é pessoal
em **Minha conta → Verificação em duas etapas**. Nenhuma conta existente é
automaticamente inscrita. Não há serviço externo de QR code nem envio de chaves.

1. A pessoa confirma a senha atual.
2. Adiciona a chave manual no autenticador e informa um código válido em até dez minutos.
3. Guarda os oito códigos de recuperação mostrados uma única vez, fora da Central.
4. Entra novamente, com senha e um código novo (ou um código de recuperação).

Ativar/desativar invalida sessões e confirmações anteriores pela revisão de acesso.
Desativar exige senha e segundo fator/código de recuperação. Redefinir a senha não
remove o segundo fator. Se perder autenticador e todos os códigos, não há bypass
da Direção pela interface; a recuperação administrativa precisa conferir identidade
e produzir registro de incidente, antes de qualquer intervenção autorizada.

Chave TOTP cifrada por AES-256-GCM, nonce aleatório e contexto vinculado ao usuário.
Códigos de recuperação aleatórios de 128 bits persistem somente em SHA-256 e têm
consumo transacional único. Tentativas são limitadas. A senha e o código não são
incluídos em auditoria, URLs, armazenamento do navegador ou `toString` dos DTOs.

`MKOP_MFA_ENCRYPTION_KEY` deve conter 32 bytes aleatórios em Base64, injetados pelo
ambiente. Sem chave, o servidor recusa inscrição e nunca contorna um fator já
ativo. Não substituir a chave de um banco existente. O inicializador local gera
uma chave protegida por DPAPI em `.local/<instância>/mfa-key.xml`, usada somente
pelo processo filho. Backups devem acompanhar essa chave e a chave Meta.

`MKOP_REAUTHENTICATION_REQUIRED` é true por padrão fora dos testes. Alterações
administrativas de usuários/cursos/perfis, conexão Meta, decisão de aprovação,
vinculação de comprovante e confirmação de envio/agendamento passam por filtro
antes do controller. A prova de senha/segundo fator vale cinco minutos na própria
sessão e revisão de acesso. A interface solicita a confirmação e só repete uma
requisição negada antes de qualquer efeito. O worker de um agendamento previamente
confirmado continua automático; não exige alguém online no horário.

Antes do uso institucional, definir custódia das chaves de recuperação e
procedimento de perda total. A adesão permanece opcional na decisão vigente. O recurso TOTP
não representa aprovação institucional dessas políticas nem proteção contra phishing.

Referências primárias consultadas: [RFC 6238](https://www.rfc-editor.org/rfc/rfc6238),
[OWASP MFA](https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html)
e [reautenticação OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html).
Referência de comprimento de senha: [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html#passwordver).
