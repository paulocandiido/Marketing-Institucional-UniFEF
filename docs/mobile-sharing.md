# Recebimento de mídia pelo celular

Esta etapa mantém o envio final nas publicações existentes. Receber um arquivo
não seleciona perfis, não solicita aprovação e não cria uma postagem na Meta.

## iPhone: Fotos e Arquivos

Na Central, escolha **Reels → Escolher arquivo/Fotos** para anexar um vídeo.
O seletor também aceita o tipo `video/*`: vídeos do Fotos não dependem de uma
extensão `.MP4` ou `.MOV` no nome. O servidor confere o conteúdo real e prepara
MP4/H.264 antes de salvar a versão para revisão. Não é necessário instalar um
aplicativo nem ter conta Apple Developer para usar esse seletor.

Em **Publicações → Receber do celular**, o Marketing também pode preparar um
vídeo ou até dez imagens e depois escolher os destinos no editor. Para vídeo
recebido do WhatsApp no iPhone, primeiro salve em Fotos/Arquivos quando necessário.
Adicionar o site à tela inicial não o registra como destino do WhatsApp no iOS.
O [recurso Web Share Target no WebKit](https://bugs.webkit.org/show_bug.cgi?id=194593)
continua pendente. Receber diretamente no menu Compartilhar do iPhone depende de
[uma extensão nativa Apple](https://developer.apple.com/library/archive/documentation/General/Conceptual/ExtensibilityPG/Share.html).
Não foi criado um aplicativo iOS nesta entrega. Paulo informou conta Apple comum,
sem Mac: compilação, assinatura e teste da extensão continuam como etapa externa.

## Android: compartilhamento para o site instalado

1. Abra a Central em HTTPS pelo Chrome Android e entre com sua conta do Marketing.
2. Em **Publicações → Receber do celular**, toque em **Adicionar à tela inicial**
   e conclua a instalação pelo navegador.
3. No WhatsApp, selecione o arquivo de mídia e use **Compartilhar → UniFEF Comunica**.
   Compartilhar somente um link ou texto não busca o vídeo da conversa.
4. A Central apresenta a conta que receberá o arquivo. Toque em **Preparar arquivo**.
5. Confira a prévia convertida, escolha destinos e salve o rascunho. A confirmação
   de publicação/agendamento continua no fluxo habitual e exige Marketing habilitado.

O [Chrome documenta o recebimento de arquivos por apps web instalados](https://developer.chrome.com/docs/capabilities/web-apis/web-share-target).
A presença na lista de compartilhamento depende da instalação e do navegador.
Se a opção não aparecer, use o seletor de arquivo da Central. Não há leitura de
conversas, integração WhatsApp Business ou envio automático de mensagens.

## Arquivos privados e limites

- No Android, o original compartilhado fica temporariamente no armazenamento
  privado do navegador (OPFS). Não é enviado ao servidor até tocar em Preparar.
  Uma captura autenticada fica vinculada ao usuário. Sem sessão, o usuário faz
  login e confirma explicitamente a conta de destino antes do upload.
- Há somente um compartilhamento original pendente por navegador. Login não
  dispensa o consentimento para receber. Saída/revogação apaga a cópia local
  na próxima execução do site; expiração impede seu uso depois de 15 minutos.
- O servidor autentica, exige CSRF e aceita recebimento somente do Marketing.
  Confere assinatura e prepara pela mesma rotina de imagem/vídeo já usada no
  editor. Não aceita playlists/URLs como mídia. Nomes e MIME não são confiáveis.
- Até **1 GB por vídeo**, conforme limites existentes; duração de 3–90 segundos.
  Até dez fotos PNG/JPEG de 8 MiB cada. Vídeos continuam exclusivos de Reels.
  Não altera os limites de Story/carrossel nem habilita recortes automáticos.
- Versões preparadas ficam em arquivo ZIP privado, limitado a 130 MiB por lote,
  três lotes por usuário, 64 lotes e 256 MiB no total. Há somente uma preparação
  de recebimento simultânea; nenhum aumento de memória da VPS foi configurado.
- Disponibilidade por 15 minutos. Expirados/inválidos são removidos nos acessos
  ao recebimento; a expiração não depende dessa limpeza para negar leitura.
  A remoção física não ocorre enquanto o navegador/aplicação está parado.
- Arquivos preparados só podem ser lidos pelo proprietário ativo e pela mesma
  revisão de acesso. Desativar/reativar, trocar senha ou papel não recupera lotes
  da revisão anterior. Não existem URLs públicas desses arquivos temporários.
- Ao salvar o rascunho, os bytes finais passam ao armazenamento normal da
  publicação, com digest/versão e permissões existentes. Descartar o temporário
  depois não apaga o rascunho. A exclusão do lote é tentada após salvar; em falha,
  ele expira. Cancelar a edição conserva o lote para continuar durante a validade.
- Auditoria registra ator, identificador e quantidade, sem arquivo, legenda,
  nome original, token ou senha. O service worker não cria cache de API, fila
  offline, sincronização em segundo plano ou reenvio de publicação.

## Contratos

`POST /api/incoming-media` multipart: `files`, `title` e `text` opcionais.
`GET /api/incoming-media` lista os lotes próprios válidos;
`GET /api/incoming-media/{id}` e `GET /api/incoming-media/{id}/media/{mediaId}`
consultam um lote/arquivo próprio. `DELETE /api/incoming-media/{id}` descarta.

O editor usa `incoming:<lote UUID>:<mídia UUID>` em `mediaOrder` e continua exigindo
um destino válido. Coordenação e Direção não podem usar o recebimento temporário.
`POST /share-inbox` só é interceptado pelo service worker no navegador: o backend
não abre exceção de CSRF nem upload anônimo caso ele não esteja ativo.

Pasta padrão relativa ao diretório de trabalho: `.local/shared-media` (ignorada
pelo Git). Na VPS está dentro do StateDirectory privado já autorizado pelo serviço.
Não há migração, mudança de credencial ou configuração adicional obrigatória.
Esses temporários não integram a cópia de segurança das publicações; salve o
rascunho para obter persistência normal.

## Conferência antes de anunciar disponibilidade

Os testes automatizados usam PostgreSQL temporário, FFmpeg local e Meta substituída.
Não comprovam instalação do PWA ou recebimento real em um celular. Depois de
atualizar a VPS pelo atualizador existente, conferir em aparelhos físicos:

- iPhone: MOV/HEVC em Fotos/Arquivos, prévia, rascunho e envio autorizado em perfil de teste.
- Android Chrome: instalar; compartilhar vídeo pelo WhatsApp; fazer login se preciso;
  confirmar a conta; revisar/descartar; testar sessão encerrada e compartilhamento vencido.
- Fechar a página durante preparação não deve navegar para outra conta ao concluir.
- Receber/salvar não pode disparar envio. Somente confirmar a publicação no fluxo existente.

Nenhuma alteração é aplicada automaticamente na VPS ao preparar o pacote local.
