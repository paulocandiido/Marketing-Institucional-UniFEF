# Instagram na VPS: entrega de 10/11

## Estado em 07/11/2026

O proprietário concluiu a ativação: **UNIFEF_LINUX_INSTAGRAM_TEST_READY**.
Conferência externa confirmou `simulationEnabled=false`, HTTPS válido, APIs
protegidas e sessão Secure/HttpOnly/SameSite=Lax. O backup MFA/Meta desta preparação
foi restaurado em base descartável e copiado cifrado para o PC antes de ativar;
134719 bytes, tamanho/hash conferidos novamente. Primeiro login anterior mantido.
OAuth das contas e envios reais nesta VPS ainda precisam de validação.

O modo `linux-instagram-test` permite somente **curso.sistemas** e
**instituicaofef**, inclusive no OAuth, renovação e envio. Conserva banco staging,
usuários, MFA e auditoria; não importa tokens/senhas Windows nem converte
simulações antigas em publicações. Java 17 e PostgreSQL 17 preservados.

## Preparar e ativar

Procedimento já concluído nesta instância. Não repetir para conectar perfis;
seguir diretamente a seção **Conectar e publicar**. O roteiro abaixo registra a
instalação e a retomada em caso de falha.

No app Meta, na configuração de **Instagram Login**, cadastrar esta URI válida
de redirecionamento:

```text
https://vps73354.publiccloud.com.br/api/meta/instagram/callback
```

Separar ID e chave secreta do **app do Instagram**, além da versão Graph validada
no app (`vN.N`). O ID do app geral da Meta pode ser diferente. Não gerar token
manual para colar nem informar senha do Instagram ao roteiro.

No PowerShell local:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\configure-linux-instagram-test.ps1"
```

O roteiro confere pacote e identidade SSH, transfere somente código e pede os
três campos do app na sessão SSH, ocultos. ENTER preserva campo já salvo. A chave
de tokens é gerada na VPS. Arquivos root 0600 são entregues por LoadCredential.

Em seguida, pede uma senha de backup com pelo menos 16 caracteres e confirmação.
Exporta banco **e** material de recuperação MFA/Meta, confere cifra e restauração
em base nova descartável. Baixa somente a cópia cifrada e o recibo, exigindo sua
conferência no PC **antes** de ativar Meta. Senha root pode ser pedida novamente
nas conexões SSH/SCP; senha de exportação fica somente com o proprietário.

Depois, atualiza JAR/configuração e reinicia somente a aplicação. Confere modo,
HTTPS e bloqueio anônimo. Se falhar, tenta restaurar JAR/configuração anteriores;
não substitui o banco nem apaga chaves de recuperação. Sucesso final:
**`UNIFEF_LINUX_INSTAGRAM_TEST_READY`**. O roteiro não dispara publicações.

Se a preparação concluiu e somente cópia/ativação foi interrompida:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\configure-linux-instagram-test.ps1" -ResumeActivation
```

A retomada exige preparação e cópia correspondentes. Ativação já concluída é
apenas conferida, sem novo reinício. Se a preparação falhou, preservar a mensagem
da etapa para diagnóstico. Não repetir o instalador inicial e não enviar senha,
token, código OAuth ou arquivo de credenciais ao chat.

## Conectar e publicar

Entrar novamente na Direção com a conta existente. Cadastrar o curso de Sistemas
de Informação e, se ausentes, os registros `curso.sistemas` (curso) e
`instituicaofef` (institucional). Em **Perfis Instagram → Conexão**, autorizar cada
conta na página oficial do Instagram e conferir **Conectado**. O retorno precisa
corresponder ao username selecionado.

A Direção cadastra uma pessoa de Marketing com permissão de publicação e gera
seu link de ativação. A pessoa escolhe a própria senha. Para cada teste, o
Marketing confere destino, conteúdo e prévia, confirma sua identidade e executa
a versão revisada. A Direção não executa o envio final. A política atual dispensa
sua aprovação obrigatória; pedidos da Coordenação para outro curso mantêm o
aceite do coordenador de destino.

Capacidades habilitadas no ensaio: Post JPEG, carrossel de 2–10 JPEGs, Story de
imagem, Reels MP4 e agendamento real. Não inclui Story/carrossel com vídeo ou
Live. Conferir [requisitos de vídeos](video-reels.md). Habilitar capacidade não
comprova publicação; êxito exige identificador retornado pela Meta e recibo
persistido. Não repetir destinos concluídos; resultado desconhecido passa por
reconciliação antes de reenvio.

Correção preparada em 07/11: [adaptação automática de mídia](media-preparation.md),
com PNG convertido para JPEG, encaixe sem corte e quadro uniforme no carrossel.
Requer atualização do JAR na VPS pelo roteiro específico; preparar localmente
não altera o código que já está online. Salvar e revisar o rascunho após atualizar.

Primeiro validar um Post técnico em cada perfil; depois revisar formatos e
agendamento. Repetir o backup protegido após as conexões/envios para preservar
os tokens cifrados recém-criados. Ensaio pós-boot da aplicação e backup Linux
automático ainda estão pendentes.

## Evidências de código

335 testes Java aprovados: suíte completa de 333 com PostgreSQL temporário e
mais dois casos de importação real `configtree`, sem rede/banco. Configuração
incompleta é recusada antes do datasource; OAuth recusa terceiro perfil antes
de chamar o gateway. Também aprovados 23 testes do pacote privado, 13 do relay
de ativação, 5 de retorno ao modo anterior, 9 de download, 3 de limpeza e
interoperabilidade do pacote MFA/Meta com cifra Java/leitor Windows. Essas provas
locais não substituem OAuth e envios reais nesta VPS.

Guias: [backup Linux](linux-backup.md) e [implantação](linux-vps.md).
Referência primária: coleção oficial
[Instagram API da Meta](https://www.postman.com/meta/instagram/documentation/6yqw8pt/instagram-api),
seção Instagram Login. Escopos usados: `instagram_business_basic` e
`instagram_business_content_publish`. Não confundir esse fluxo com Facebook Login.
