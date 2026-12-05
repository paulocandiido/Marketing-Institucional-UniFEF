# UniFEF Comunica — apresentação Linux

Pacote para a VPS Locaweb já preparada. Java 17 e PostgreSQL 17 são preservados.
O perfil `linux-preview` usa autenticação real e banco exclusivo
`mkoperation_staging`; os envios ao Instagram são simulados.

O instalador é executado pelo proprietário via SSH com identidade conferida.
Confere os registros DNS públicos A/AAAA por HTTPS validado no Google Public DNS;
a resolução local do Ubuntu é mostrada apenas para diagnóstico, pois pode vir
de `/etc/hosts`. Recusa IP diferente/adicional, IPv6 não conferido ou erro de DNS.
Cria usuário de serviço sem shell, credenciais novas no servidor e um primeiro
usuário pessoal da Direção. Nome, usuário, e-mail e senha são informados no
terminal; a senha não aparece na tela. Não usar os usuários/senhas da demo local.

As credenciais do banco/MFA são arquivos root 0600, entregues somente ao serviço
por `systemd LoadCredential` e importados pelo Spring com `configtree`. O segredo
inicial de acesso é removido depois de confirmar a conta e reiniciar sem bootstrap.
O runtime normal não habilita migrações nem reprovisionamento.

O serviço inicia no boot e executa sem root, em loopback. Caddy, do repositório
oficial Ubuntu, recebe HTTP/HTTPS e obtém certificado para o hostname atribuído
pela Locaweb. HTTP redireciona para HTTPS; banco e porta 8080 ficam internos.
O endereço só deve ser anunciado depois de conferir certificado, resposta externa,
login e bloqueio anônimo. O instalador não ignora erro TLS.

SHA256SUMS e manifesto enumeram somente os arquivos públicos deste pacote.
Nenhum banco, `.env`, backup, segredo ou configuração privada do PC é incluído.
O instalador não apaga bancos nem usuários e recusa instalações anteriores de
origem desconhecida. Uma falha pode ser retomada com o mesmo pacote após diagnóstico;
uma versão nova exige procedimento próprio e backup antes da atualização.

Depois do marcador `UNIFEF_PREVIEW_DEPLOYED_OK`, conferir acesso externo e entrar
com o usuário escolhido. A Direção cadastra cursos, perfis e pessoas pelo sistema.
Os cadastros começam vazios, sem importar pessoas fictícias automaticamente.

Ainda é necessário validar backup/restauração Linux e a apresentação com as três
áreas antes de considerar a implantação concluída. Integração Meta real, domínio
próprio e migração para a instituição permanecem configurações separadas.
