# Contas técnicas na listagem

Decisão de Paulo em 11/11/2026: o acesso pessoal `paulo.candido` fica fora da
listagem comum de **Usuários e permissões**. Seu cadastro e sua senha são
preservados.

Ao abrir a página, a Direção vê **Equipe**. Para consultar e administrar a conta
de suporte/testes, selecione **Contas técnicas** no filtro. Continuam disponíveis
os controles normais da Direção, inclusive recuperação de senha e revogação.
A proteção da última pessoa ativa da Direção também considera contas técnicas.

Seu nome aparece normalmente quando você está conectado. Por decisão de Paulo
em **14/11/2026**, a aba **Atividade** e seu filtro de pessoa mostram a equipe da
instituição, sem as contas técnicas. A consulta também omite eventos em que uma
conta técnica seja o usuário afetado, para não repetir seu nome na referência.
Os registros continuam no banco, com a autoria original; não são apagados ou
anonimizados. A autoria de conteúdos e ações passadas permanece preservada.

## Implementação

O back-end filtra os registros antes de calcular as páginas e as contagens:

- `GET /api/users`: equipe, por padrão.
- `GET /api/users?directory=TECHNICAL`: contas técnicas.
- `GET /api/users?directory=ALL`: consulta completa explícita para administração.

A consulta `GET /api/audit` também usa `TEAM` por padrão. O filtro é aplicado no
servidor antes da paginação; informar o identificador de uma conta técnica não
a faz reaparecer nessa consulta. A tela não oferece alternância para contas
técnicas. Para conferência administrativa da trilha preservada, a API aceita
explicitamente `directory=ALL` (completa) ou `directory=TECHNICAL` (eventos feitos
por contas técnicas ou que afetem seus cadastros), sempre exigindo Direção ativa.

As três consultas exigem Direção ativa. O tipo de consulta não concede acesso a
Marketing ou Coordenação. Identidade, login, senha, MFA, revisão de acesso,
revogação, auditoria e regras de publicação usam os mesmos controles anteriores.

`src/main/resources/directory.properties` identifica explicitamente
`paulo.candido` na propriedade `mkoperation.directory.technical-usernames`.
É configuração de apresentação do diretório; somente registros que já pertencem
à Direção são separados nessa consulta. Uma conta de Marketing não ganha cargo
ou privilégios por corresponder ao nome configurado. A propriedade pode ser
substituída pelo ambiente de implantação; vazia mantém todas as pessoas na equipe.

Não há nova tabela, migração, criação de conta ou alteração no banco. Atualize
somente a aplicação pelo roteiro habitual; os 32 cursos e os perfis existentes
permanecem cadastrados.
