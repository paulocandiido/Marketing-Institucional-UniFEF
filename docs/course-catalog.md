# Cursos da UniFEF

Lista enviada por Paulo em 11/11/2026: **32 cursos**, incluindo Agronomia e
Medicina Veterinária sem a indicação “novo”. O catálogo autorizado está em
`deployment/linux/register-unifef-courses.sql`; não fixa um limite de cursos
na aplicação.

## Inclusão na VPS

No PowerShell do PC, execute:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\register-linux-courses.ps1"
```

Informe a frase da sua chave SSH somente nos prompts SSH/SCP. Não é a senha do
site e não deve ser enviada na conversa. O roteiro usa a chave administrativa e
a identidade do servidor já conferidas; não cria ou troca chaves.

O resultado esperado é `UNIFEF_COURSE_CATALOG_REGISTERED_OK`, seguido das
quantidades incluídas e já existentes. Recarregue **Cursos** na Central da Direção.
Não é necessário executar o atualizador da aplicação ou reiniciar o site.

A inclusão ocorre em uma transação, no banco online já existente, e pode ser
repetida sem duplicar os cursos da lista. Comparação ignora maiúsculas, acentos e
espaços repetidos. Registros existentes mantêm identificadores, nomes, vínculos e
situação, inclusive cursos inativos. Cada inclusão registra `COURSE_CREATED` na
auditoria sob o acesso ativo `paulo.candido` que autorizou o cadastro. Sem esse
acesso ativo da Direção, a operação é recusada.

O roteiro não limpa o banco, não cria pessoas ou perfis fictícios, não muda
conexões Meta, senhas, configurações ou permissões e não publica conteúdos.
O comprovante sanitizado fica em `.local/vps-access/course-catalog-success.json`.
`-PrepareOnly` apenas monta o pacote local, sem conectar à VPS.

## Vínculo com Instagram

Curso e perfil Instagram são registros separados. Para cadastrar um perfil individualmente, entre como Direção ou Marketing e abra
**Perfis Instagram → Cadastrar perfil**, selecione o curso e informe o usuário
Instagram sem `@`. Depois a Direção usa **Conexão** para autorizar a conta correta.
Cadastro pelo Marketing foi aprovado em 11/11/2026; depende da atualização
correspondente da aplicação na VPS.

O cadastro de um curso não representa uma conexão ativa. Não preencher usernames
inventados: o retorno OAuth deve corresponder ao perfil cadastrado.

Em 24/11/2026, Paulo autorizou cadastrar os 27 perfis de curso identificados nas fotos.
Os pares de curso e usuário estão em `src/main/resources/unifef-course-instagram.properties`.
Para Engenharia de Produção, o perfil com a identidade visual institucional é `@engproducao.unifef`.
Ciências Contábeis, Engenharia Ambiental e Sanitária, Geografia, Tecnologia em Agrimensura e
Tecnologia em Produção Sucroalcooleira ficaram fora desta inclusão por falta do @ nas fotos.

Execute `scripts/register-linux-course-profiles.ps1` no PowerShell para cadastrar os perfis na VPS.
O resultado esperado é `UNIFEF_COURSE_PROFILES_REGISTERED_OK`. O comprovante individual fica em
`.local/vps-access/course-profiles-receipt.json`. Um perfil já vinculado ao curso é reconhecido
em nova execução. Qualquer vínculo divergente, inativo ou ambíguo aparece no resultado para revisão.

Para cadastrar e já instalar o pacote de conexão preparado, execute
`scripts/register-linux-course-profiles.ps1 -UpdateApplication`. A atualização só começa depois
da confirmação dos 27 vínculos e termina com `UNIFEF_APPLICATION_UPDATED_OK`.

Com a atualização de 24/11 instalada, a Direção pode iniciar OAuth para cada par aprovado de curso e
usuário ativo. O nome de usuário devolvido pelo Instagram precisa coincidir com o cadastro.
A autorização de envio do ambiente de teste continua limitada a `curso.sistemas` e `instituicaofef`.
