# Inventário e proposta de retenção

Este documento é uma proposta operacional para validação pela instituição, não
uma declaração de conformidade nem autorização para apagar dados. O proprietário
adiou exclusão de publicações. Nenhum descarte automático de conteúdo foi criado.

| Dados | Finalidade/acesso | Tratamento atual |
| --- | --- | --- |
| Nome, usuário, e-mail, área, cursos | Acesso pessoal, gestão pela Direção | Mantidos; revogação não apaga auditoria |
| Hash de senha | Autenticação | BCrypt; senha nunca recuperável pela Central |
| Chave TOTP e códigos de recuperação | Segundo fator | Chave cifrada; códigos somente em hash |
| Mídia, legenda, versões | Produção, aprovação e prova do conteúdo | Retidos; escopo verificado por curso |
| Decisões/comentários/comprovantes | Responsabilidade e rastreabilidade | Retidos, vinculados a destino e versão |
| Auditoria | Investigar ações e alterações de acesso | Imutável; consulta da Direção |
| Tokens Meta | Publicar nas contas autorizadas | Cifrados; nunca entregues ao Marketing |
| Links de ativação/recuperação | Definir senha | Segredo só ao portador; banco armazena hash e expiração |
| Backups locais | Recuperação | 30 dias, ao menos dois, cifrados; restauração em base nova |

Antes do uso institucional, preencher responsável pelo tratamento, canal de
solicitações, base/finalidade aprovada, períodos de mídia/auditoria/cadastros,
tratamento de conteúdo com pessoas e gestão de incidentes. A aprovação técnica do
projeto não substitui essas decisões institucionais.

Procedimento: receber solicitação por canal institucional; conferir identidade e
competência; localizar os dados; avaliar obrigações de preservação; registrar a
decisão; executar somente a alteração autorizada; manter comprovação. Não prometer
exclusão integral quando houver dados que precisam ser preservados.

Revisão trimestral proposta: contas ativas, vínculos, permissões de publicação,
conexões desnecessárias, acesso a backups, utilização de mídia e necessidade de
retenção. A revisão gera relatório e decisões; não executa limpezas destrutivas.
