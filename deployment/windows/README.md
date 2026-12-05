# Pacote de preparação Windows — UniFEF Comunica

Este pacote contém o JAR e a preparação para `windows-server`. Não instala serviços,
não configura DNS/firewall e não habilita a Meta. Os testes reais permanecem no
laboratório autorizado até um recorte próprio de implantação.

1. Preparar a máquina Windows, Java 17 e PostgreSQL 17; definir o domínio HTTPS.
2. Configurar na conta que executará a aplicação as variáveis indicadas em
   `.env.example`. O arquivo é referência e não é carregado automaticamente.
   Nunca substituir o exemplo por segredos dentro deste pacote ou no Git.
3. Executar no PowerShell, informando a pasta extraída:

```powershell
.\scripts\test-windows-server-environment.ps1 -PackageRoot (Get-Location).Path
```

O teste lê versões locais, confere os hashes do manifesto e a presença de
variáveis. Não imprime credenciais, não abre conexão ao banco e não comprova DNS,
certificado ou proxy. A validação Java bloqueia parâmetros inadequados antes de
inicializar o datasource.
O verificador retorna código 0 para preparação conferida e 1 para incompleta,
inclusive com `-AsJson`; não tratar somente a presença de um relatório como sucesso.

O futuro comando de inicialização será:

```powershell
java -jar mkoperation.jar --spring.profiles.active=windows-server
```

Executar somente depois de preparar banco autenticado, esquema migrado com backup,
proxy HTTPS e acesso inicial. Porta padrão interna 8080, endereço `127.0.0.1`,
cookie Secure e sessão própria. O provisionamento inicial e as migrações são opt-in.
Este perfil recusa simulação e integração/publicação Meta nesta etapa.

O servidor exige `MKOP_MFA_ENCRYPTION_KEY` com 32 bytes aleatórios em Base64 e
reautenticação ativa (`MKOP_REAUTHENTICATION_REQUIRED=true`). Isso disponibiliza
o segundo fator; a adesão de cada pessoa continua individual. Uma base restaurada
com MFA já cadastrado exige preservar a chave original, nunca gerar outra por
cima. O exemplo mantém a chave vazia e nenhuma chave real acompanha o pacote.

O ZIP inclui documentação operacional, modelos vazios de cadastro e preparação
da recuperação portável. O manifesto registra hashes dos arquivos; o arquivo
`.sha256` ao lado do ZIP permite comparar a cópia completa. A verificação de
procedência continua necessária. Esse pacote não contém dados nem substitui
o backup cifrado separado.

Para preparar um backup portável autorizado, há `scripts/prepare-portable-restore.ps1`
e seus auxiliares; a pessoa informa a senha localmente. Nenhum banco é restaurado
automaticamente. Os comandos de demonstração/laboratório citados nos guias são
executados no projeto de desenvolvimento; não são serviços de backup de produção.

Detalhes em `docs/windows-self-hosting.md`, `docs/release-readiness.md` e
`docs/delivery-status.md`.
Não copiar `.local`, bancos de demonstração, senhas de teste ou arquivos DPAPI do
desenvolvimento para compor esta instalação. A migração dos dados e da chave do
cofre deve ser planejada separadamente.
