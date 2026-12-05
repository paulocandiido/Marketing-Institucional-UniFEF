# Preparação de fotos e vídeos

Decisão de 07/11/2026: adaptar os arquivos antes da revisão para reduzir erros de
formato no envio ao Instagram. A preparação acontece ao **salvar o rascunho**.
Prévia salva, aprovação, confirmação e envio usam os mesmos bytes e digest.
O envio nunca modifica silenciosamente uma versão já aprovada.

## Fotos

- Upload PNG ou JPEG, até 8 MiB e 40 milhões de pixels. Metadados são removidos
  depois de aplicar a orientação EXIF da câmera. Decodificação usa amostragem
  limitada para fotos grandes.
- No ambiente de publicação real, PNG é convertido para JPEG. Transparência e
  margens recebem fundo branco; o conteúdo inteiro permanece visível.
- Post: largura de 320 a 1440 pixels, proporção entre 4:5 e 1,91:1. Fotos fora
  desse intervalo são encaixadas com margens, sem recorte ou esticamento.
- Carrossel: 2 a 10 fotos em ordem. A primeira determina o enquadramento dentro
  dos limites do Post; as demais são encaixadas nesse mesmo quadro.
- Story de imagem: quadro 1080 × 1920; a foto inteira é encaixada, com margens
  quando necessário. Texto de revisão abaixo da prévia não é legenda automática
  sobreposta pelo Instagram.

A demonstração continua sem publicar e preserva seu armazenamento anterior.
As prévias também usam encaixe completo nesse ambiente.

## Reels

Um vídeo MP4, MOV, M4V, AVI, MKV, WebM ou WMV por Reel, até 1 GB (1.000.000.000 bytes), de 3 a 90 segundos. Horizontal, vertical e quadrado
são preservados, entre 9:16 e 16:9. Entrada de até 4096 pixels por lado e
16 milhões de pixels por quadro; Codecs compatíveis de câmera e gravação, incluindo H.264, HEVC, MPEG-4, VP8/VP9, AV1, MJPEG, ProRes e Windows Media, de 1 a 120 fps.
Pixels anamórficos, múltiplas faixas de vídeo e streams não suportados são
recusados.

FFmpeg aplica a orientação de câmera em múltiplos de 90 graus e prepara H.264,
yuv420p, lados pares entre 320 e 1920 pixels e 23 a 60 fps. Quando necessário,
áudio é convertido para AAC, 48 kHz, estéreo. Originais maiores são recebidos em
disco, sem carregamento integral na memória, e transcodificados para uma versão
menor antes de salvar. Arquivos já compatíveis dentro do orçamento da versão
preparada passam por decodificação integral e remux sem recodificação. Não há corte nem redução
intencional da duração. A conversão pode levar alguns instantes após o upload.

Temporários, concorrência, protocolos e tempo de execução são limitados.
Arquivos corrompidos ou fora dos limites continuam recusados; adaptação não
substitui validação. Vídeos em Story e carrossel continuam fora do recorte atual.
[Detalhes e configuração](video-reels.md).

## Conteúdos anteriores

Depois de atualizar o servidor, recarregar com **Ctrl+F5**. Para um rascunho antigo
editável, entrar em **Editar**, salvar e conferir a prévia final antes de
confirmar. A revisão invalida aprovações anteriores conforme a regra existente.

Um conteúdo que já teve tentativa não pode ser alterado. Se falhou por mídia,
criar outro rascunho com os arquivos, conferir destinos e salvar. Nunca repetir
destinos publicados; resultado desconhecido exige reconciliação primeiro.
Não converter ou reenviar publicações anteriores em lote.

## Atualização da VPS

Pacote preparado por `scripts/build-linux-update-package.ps1` após build e testes.
O proprietário executa no PowerShell local:

```powershell
& "C:\Users\prcan\OneDrive\Desktop\SO\mkoperation\scripts\update-linux-application.ps1"
```

O roteiro pede a senha root somente nos prompts SSH/SCP e não solicita segredos
Meta. Confere identidade, pacote, versão anterior e backup já restaurado e copiado
cifrado. Recusa mudança de migrações/propriedades, envios e agendamentos reais
pendentes. Faz parada breve, rechecagem de pendências, substituição do JAR e
verificação da aplicação, assets públicos e bloqueio sem login. Falha após
parada/substituição retoma a versão anterior, sem restaurar ou substituir banco,
configuração ou credenciais. Somente imprime **UNIFEF_APPLICATION_UPDATED_OK**
depois das conferências. O roteiro não cria nem solicita publicações.

Se a conexão cair, preservar a mensagem. Uma execução já concluída pode ser
conferida com o mesmo comando e `-Resume`, sem novo reinício. Não repetir o
instalador inicial ou o configurador Meta para atualizar o código.

Atualização desta correção confirmada pelo proprietário em **07/11/2026, 20:12
(Brasília)**. Recursos públicos conferidos por hash; HTTPS, modo de integração e
bloqueio anônimo mantidos. O próximo envio ainda precisa de revisão, confirmação
pelo Marketing e comprovante real. Não executar novamente o atualizador para
repetir uma publicação.

## Falha de preparação após a conversão

Em 07/11, a foto do caso relatado foi conferida na VPS: JPEG íntegro e dentro dos
limites, com conexão de `curso.sistemas` validada pela Meta. Isso separa o erro de
envio da conversão de PNG/JPEG. Foi reproduzido bloqueio indevido de `HEAD` na
rota assinada; a correção permite consultar os cabeçalhos com a mesma capacidade
temporária exigida para baixar o arquivo, sem liberar a biblioteca de imagens.

O candidato também registra código/subcódigo numérico da resposta Meta e
distingue autorização, mídia e falha interna, sem armazenar respostas brutas.
Problemas de tentativas antigas conservam sua mensagem original na auditoria.
Atualizar código não equivale a confirmar êxito de publicação: repetir um envio
revisado somente depois da implantação e conferir o recibo.

Correção de HEAD/diagnósticos implantada em **08/11/2026, 08:29 (Brasília)**.
Checagem externa confirmou validação da assinatura também no HEAD e proteção
das APIs sem login. Para a foto já conferida do caso relatado, usar **Repetir
falhas reais**, revisar `curso.sistemas` e confirmar novamente. Não é necessário
duplicar o conteúdo quando não há alteração de mídia. Êxito ainda depende do
recibo real; em nova falha, consultar a tentativa mais recente em **Ver problemas**.

## Tempo de envio

Paulo relatou status **Publicado no Instagram** no teste pelo celular em 08/11,
com espera próxima de dois minutos. O código implantado nessa ocasião verifica
novamente uma preparação pendente depois de 60 segundos e procura pendências
também a cada 60 segundos. Os dois intervalos podem somar cerca de um a dois
minutos, além do processamento na Meta e do retorno pela rede.

O ajuste seguinte procura pendências localmente a cada cinco segundos, mantendo
o intervalo de 60 segundos entre consultas Meta da mesma tentativa. Isso remove
a segunda espera; não altera o processamento do Instagram nem garante um tempo
fixo para imagens ou vídeos. Atualização de código não deve interromper envios
em andamento; o atualizador já recusa manutenção com destinos reais pendentes.

O ajuste da fila foi implantado em **08/11/2026, 09:21 (Brasília)**, com recibo
correspondente ao pacote conferido e saúde/acesso anônimo verificados depois.
A melhoria do tempo de uma nova postagem ainda precisa ser medida; não há
garantia de prazo fixo para o processamento da Meta.

### Reconhecimento mais rápido da mídia pronta

Após o pedido de Paulo para reduzir a espera restante, foi preparado um ajuste
que consulta novamente preparações recentes após pelo menos cinco segundos,
durante os primeiros 30 segundos da tentativa. A fila local continua com ciclo
de cinco segundos: isso não promete uma publicação em cinco segundos. Assim que
a Meta informar `FINISHED`, o sistema pode seguir para o envio, com as mesmas
checagens de acesso, versão e autorização.

Depois dessa janela, as consultas voltam ao intervalo mínimo de um minuto. Se
a consulta falhar, inclusive por indisponibilidade ou limitação da API, o recuo
de um minuto fica registrado no banco, sem recriar containers ou repetir envios.
O prazo de preparação de cinco minutos e a proteção de resultados desconhecidos
permanecem. Nenhuma migração ou mudança de credenciais é necessária.

A [amostra oficial da Meta](https://github.com/fbsamples/reels_publishing_apis/blob/main/insta_reels_publishing_api_sample/asyncStatusRefresh.js)
consulta o processamento de forma assíncrona e habilita o envio após `FINISHED`.
Sua cadência é um exemplo de implementação, não uma garantia de desempenho nem
um contrato de cotas. Nosso ajuste limita a janela de consultas mais rápidas.
**Estado: preparado localmente; atualização da VPS e medição de uma nova postagem
ainda pendentes.** O tempo de processamento do Instagram não pode ser eliminado.

## Nova falha de download (9004/2207052)

Em 08/11/2026, o diagnóstico da tentativa recente confirmou uma foto JPEG íntegra
(660×370, 36785 bytes), identidade Meta válida e revisões/permissões correspondentes.
Há outros envios concluídos na mesma conta. O código desta falha indica que a Meta
não obteve a mídia nesta tentativa; ele sozinho não determina a causa de rede,
resposta HTTP ou processamento externo. Não exigir conversão manual novamente.

GET/HEAD de link fictício vencido responderam 404, como esperado, com HTTPS válido.
Isso não comprova que o link real estava acessível durante a tentativa: quando o
diagnóstico foi feito ela já tinha falhado e não havia capacidade ativa para conferir.

A próxima atualização simplifica as mensagens e adiciona diagnóstico limitado na
rota de mídia, preservando autorização e expiração. Registra status/método/duração
por IDs, sem token, assinatura, cabeçalhos, imagem ou URL de acesso. Até 120 amostras
por minuto; a falta de evento isolado não é prova suficiente de ausência de download.

Após atualizar, o Marketing pode revisar e repetir **somente o destino falho**. Se
falhar novamente, executar `scripts/diagnose-linux-instagram.ps1` para conferir a
resposta da rota, as condições atuais e os eventos sanitizados. Esse comando não
publica, não cria containers, não altera o banco e não reinicia o site. Capacidades
já vencidas ou de destinos concluídos permanecem indisponíveis. Resultados UNKNOWN
continuam exigindo reconciliação antes de qualquer reenvio.

A confirmação mostra prévia, legenda, destino e versão sem repetir avisos técnicos.
PNG/JPEG continuam sendo preparados pelo sistema antes da revisão. A limpeza visual
não altera o estado de tentativas passadas nem comprova êxito de uma nova publicação.

A atualização de limpeza/diagnósticos foi aplicada em **08/11/2026, 15:13:35 (Brasília)**. Os dois recursos públicos correspondem ao pacote por SHA-256. Após repetir somente o destino falho, Paulo confirmou **Publicado no Instagram**. O motivo específico do download anterior permanece indeterminado; não houve mudança de conversão, DNS, firewall ou autorização para esse resultado. A nova postagem não teve ID/permalink conferido independentemente nesta etapa.
