# Vídeo como Reel

Recorte aprovado em 28/10/2026: upload, prévia, aprovação, simulação e adaptador oficial para um **Reel**, publicado como MP4. Desde a ampliação preparada em 08/11/2026, o upload aceita também MOV, M4V, AVI, MKV, WebM e WMV, com conversão automática. Vídeos em Story ou carrossel ainda não são aceitos. O formato Post continua sendo foto. Em 31/10/2026, o teste real autorizado em `curso.sistemas` foi concluído; os testes automatizados continuam usando gateway substituído, sem chamar a Meta.

## Uso na interface

Em **Nova publicação** ou **Nova solicitação**, escolha **Reels**, selecione um vídeo MP4, MOV, M4V, AVI, MKV, WebM ou WMV, informe a legenda e os destinos e salve. Assim que o navegador lê o arquivo, a prévia identifica **Horizontal**, **Vertical** ou **Quadrado**, mostra as dimensões e acompanha sua proporção. O vídeo horizontal permanece horizontal, sem corte ou preenchimento forçado. Desde 07/11/2026, o servidor prepara resolução, codificação e orientação da câmera antes de persistir a versão. Confira a prévia final após salvar. A abertura mantém o enquadramento, com controles e legenda abaixo. Durante reprodução, a atualização periódica da publicação não reinicia o vídeo; a revogação global de acesso continua ativa.

Limites desta primeira versão do produto (mais restritos que os limites máximos da Meta):

- Um vídeo MP4, MOV, M4V, AVI, MKV, WebM ou WMV por Reel, até **1 GB (1.000.000.000 bytes)**, de 3 a 90 segundos. O teto anterior de 50 MiB para o original foi retirado por decisão de Paulo em 08/11/2026.
- Entrada compatível com H.264, HEVC, MPEG-4, VP8/VP9, AV1, MJPEG, ProRes e Windows Media, de 1 a 120 fps, até 4096 pixels por lado e 16 milhões de pixels por quadro.
- Horizontal, vertical ou quadrado, com proporção de exibição entre 9:16 e 16:9. A orientação da câmera em múltiplos de 90 graus é aplicada aos pixels; não força vídeo horizontal para vertical.
- Saída H.264, yuv420p, 23 a 60 fps, lados pares entre 320 e 1920 pixels. Áudio opcional; saída AAC, 48 kHz, até 128 kbps e dois canais.
- Quando necessário, conversão automática antes da prévia salva, sem recorte ou redução intencional da duração. Aprovação e confirmação referem-se ao arquivo já preparado.

O tipo informado pelo navegador não é confiável: FFprobe inspeciona streams e FFmpeg decodifica o clipe completo. Arquivos inválidos/corrompidos são recusados. O servidor remove metadados e capítulos e reorganiza o MP4 para início de reprodução rápido. Quando o arquivo já é compatível e cabe no orçamento da versão preparada, preserva os streams sem recodificação; nos demais casos compatíveis com a entrada, transcodifica antes de salvar. A prévia salva, digest e aprovação usam esses mesmos bytes. Imagens continuam limitadas a 8 MiB e recebem a [preparação para Post, carrossel e Story](media-preparation.md).

O original é recebido em disco e copiado em blocos limitados, sem criar um array
do tamanho do upload. Arquivos maiores são preparados automaticamente com vídeo
H.264 limitado a 4 Mbps e áudio AAC; somente a versão preparada (orçamento interno
de 50 MiB para clipes de até 90 segundos) vai para o armazenamento e a Meta. Esse
orçamento não recusa originais acima de 50 MB. Duração e orientação são preservadas;
a recodificação pode alterar a qualidade e deve ser conferida na prévia salva.
Há checagem de espaço temporário, duas vagas de preparação e limpeza dos arquivos.
O envio pelo navegador tem prazo máximo de 30 minutos, incluindo processamento.

Alguns originais, como AVI ou MOV com ProRes, podem não tocar no navegador.
Nesse caso a tela orienta salvar para converter, sem impedir o upload. A prévia
salva usa MP4/H.264. Na entrada, a assinatura do arquivo escolhe somente um dos
demuxers MOV/MP4, AVI, Matroska/WebM ou ASF/WMV; não há autodetecção de playlists.
Protocolos de rede continuam bloqueados. A versão enviada à Meta continua MP4;
não se trata de encaminhar arquivos AVI/MKV diretamente à API.

O teto de 1 GB segue a [referência oficial da Meta para Reels](https://github.com/fbsamples/reels_publishing_apis/blob/main/insta_reels_publishing_api_sample/README.md).
Os demais limites do produto continuam mais restritos; esta etapa amplia tamanho,
não habilita vídeos de 15 minutos, novos formatos ou publicação sem confirmação.

## Ferramentas locais e testes

Na raiz, uma vez por máquina Windows:

```powershell
.\scripts\install-video-tools.ps1
.\scripts\test-with-local-postgres.ps1
```

O instalador baixa o build portátil FFmpeg 9.0.2 Essentials do fornecedor listado no [site oficial FFmpeg](https://ffmpeg.org/download.html), confere o SHA-256 publicado pela [Gyan](https://www.gyan.dev/ffmpeg/builds/) e extrai em `.local/video-tools`. Não muda PATH, serviços, tecnologias Java ou credenciais. Pacote, licenças e ferramentas ficam fora do Git. Outra instalação confiável pode ser indicada por `MKOP_VIDEO_TOOLS_DIRECTORY`, pasta contendo `ffmpeg` e `ffprobe` (com `.exe` no Windows), acessível apenas à administração para escrita. Os testes de vídeo precisam dessas ferramentas, inclusive na automação de build.

A aplicação não executa shell com nomes dos uploads. Usa caminhos temporários gerados pelo servidor, argumentos fixos, demuxer MP4/MOV forçado, protocolos somente de arquivo/pipe, no máximo duas validações simultâneas e prazos por processo. Arquivos temporários são removidos ao final. A ausência das ferramentas bloqueia somente uploads de vídeo, com erro compreensível; imagens seguem disponíveis.

Migração **V9** ampliou somente os checks de formato e MIME; preserva dados e migrações anteriores. Nenhuma habilitação de Flyway no banco principal é feita automaticamente. Desde a ampliação preparada em 08/11, o limite HTTP é 1.000.000.000 bytes por arquivo e 1.005.000.000 por requisição, incluindo metadados; imagens conservam seu limite próprio. Continua o BYTEA existente para as versões preparadas, sem nova migração. A atualização da VPS permite somente esses dois ajustes exatos nas propriedades empacotadas; migrações, conexão, segurança, perfis e configuração privada continuam protegidos por comparação.

## Integração oficial e permissões

A [coleção oficial da Meta](https://www.postman.com/meta/instagram/documentation/6yqw8pt/instagram-api?entity=request-23987686-3fe78620-2258-44b6-893f-42d76c7200d7) documenta criação com `media_type=REELS` e `video_url`, consulta até `FINISHED` e publicação do mesmo container. O adaptador usa o host Instagram Login já configurado e `share_to_feed=true`. O recebimento de container ainda não representa publicação; comprovante só é gravado após ID da mídia retornado por `media_publish`. Resultado ambíguo continua `UNKNOWN`, sem reenvio automático.

`mkoperation.real-publishing.reels-enabled` é **false por padrão** e independente de Story, carrossel e agendamento. O laboratório oferece `-EnableReels`, a ser usado somente ao preparar um teste real autorizado com vídeo, legenda e destino revisados. A autorização de Paulo para todas as melhorias incluiu esse teste; em 31/10/2026 foi habilitado somente no laboratório, com HTTPS temporário, usando as conexões existentes. Nenhum envio institucional foi feito nessa etapa.

O vídeo técnico de seis segundos, 720×1280, H.264/30 fps e sem áudio foi publicado uma única vez em `curso.sistemas`, com `share_to_feed=true` e legenda “Teste técnico da Central UNIFEF: validação da publicação de Reels.”. Meta retornou o ID **18111735059230977** e [permalink do Reel](https://www.instagram.com/reel/DfKUZ2ZFSeV/). O destino foi confirmado como `PUBLISHED` às 10:59:54 de 31/10/2026 (America/Sao_Paulo). O laboratório mantém os cinco recibos anteriores mais este sexto comprovante; não houve reenvio ou reconexão de conta. Túnel e aplicativo de teste foram encerrados após a conferência.

Backup cifrado posterior restaurado numa base descartável: 20 tabelas conferidas,
incluindo seis comprovantes, com `restoreVerified=true`.

Mantêm-se aprovação por versão da Coordenação para outro curso (Direção dispensada na política atual), encaminhamento pelo Marketing dos pedidos da Coordenação, isolamento por curso e publicação apenas por Marketing habilitado. Edição invalida aprovações. Agendamento revalida permissões/versão/conexão ao executar e espera o processamento do container. Retirar acesso ou publicação, suspender ou desconectar também invalida as próximas requisições de mídia assinada. Vídeo autenticado e URL assinada oferecem `Range`/206 para reprodução e busca, com 416 para intervalos inválidos; autorização é conferida antes de cada acesso.

A mídia sintética de teste `src/test/resources/media/reel-valid.mp4` contém apenas padrão de cores/movimento, 360×640, 30 fps, 3,2 s, sem áudio ou dados pessoais. Foi gerada localmente por FFmpeg. Não é um vídeo publicado no Instagram.
As variantes `reel-horizontal.mp4` (640×360) e `reel-square.mp4` (360×360) verificam a preservação da proporção e da duração após normalização, sem cortar ou esticar a mídia.
