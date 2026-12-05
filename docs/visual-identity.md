# Identidade visual — UniFEF Comunica

Nome público atual aprovado por Paulo em **31/10/2026: UniFEF Comunica**, com o
subtítulo **Gestão de publicações**. A escrita **UniFEF** foi escolhida expressamente,
com U, FEF maiúsculos e ni minúsculos. Substitui Central UNIFEF, adotado em
29/10/2026. Mantém a identidade institucional. `mkoperation` permanece como
identificação técnica interna, sem renomear diretórios, classes, banco,
configurações ou aplicativo cadastrado na Meta.

Referência: [site oficial da UNIFEF](https://unifef.edu.br/), consultado em 29/10/2026. A logo utilizada no cabeçalho público é definida em [menu.css](https://unifef.edu.br/assets/css/menu.css).

- [Logo colorida oficial](https://unifef.edu.br/images/logo_fef_site_2022_2.png): cópia local em `src/main/resources/static/assets/brand/unifef-color.png`.
- [Logo branca oficial](https://unifef.edu.br/images/logo_fef_site_2022_2_branco.png): cópia local em `src/main/resources/static/assets/brand/unifef-white.png`.

Os arquivos foram preservados integralmente, sem redesenho, corte, distorção ou alteração de cores. O nome antigo dos arquivos remotos não altera a marca UNIFEF efetivamente contida nas imagens. A aplicação serve as cópias locais e não depende de imagens remotas ao abrir.

As cores sólidas predominantes da logo são **verde `#008D82`** e **laranja `#FF7C1A`**. Essa constatação vem dos arquivos publicados, não de um manual de marca fornecido pela instituição. O tema aplica verde, superfícies claras e detalhes em laranja. Botões usam verde mais escuro `#007D74` para legibilidade do texto branco; login e navegação usam `#073B39`. Sucesso, alerta, erro e agendamento conservam suas distinções semânticas.

O favicon da Central passou a usar o mesmo símbolo oficial transparente da FEF
presente no site, conforme pedido de Paulo em 31/10/2026, substituindo o monograma
U inicial. O SVG usa a imagem incorporada de `unifef-symbol-transparent.svg`,
preservada integralmente, com recorte SVG explícito para isolar o símbolo no
enquadramento e referência versionada no HTML para renovar o cache. Login, menu,
carregamento, título da aba e mensagens usam UniFEF Comunica. Nomes de perfis,
conteúdos, comprovantes e registros históricos não são reescritos.

Refinamento de 29/10/2026: Paulo enviou o símbolo colorido isolado e pediu utilizá-lo onde estava a logo branca. O arquivo foi copiado integralmente para `src/main/resources/static/assets/brand/unifef-symbol.png`, sem edição da imagem. Login e menu lateral mostram esse símbolo a 44 × 44 px, ao lado do nome Central UNIFEF. A logo horizontal colorida permanece no carregamento e no login móvel.

Em seguida, Paulo pediu retirar o fundo branco. Login e menu agora usam `unifef-symbol-transparent.svg`: um enquadramento SVG do símbolo contido no PNG oficial colorido, já transparente, incorporado integralmente como data URI. Assim, o desenho e as cores originais são preservados sem um fundo branco, recompressão ou imagem remota. O anexo original permanece intacto. Duas tentativas de extração com imagegen foram descartadas por suavização da marca; nenhum resultado generativo é usado no site.

## Tipografia — 31/10/2026

Após comparar Inter, Source Sans 3 e Segoe UI, Paulo escolheu **Inter no sistema
inteiro**. A família global atende login, ativação/recuperação, três centrais,
menus, títulos, formulários, tabelas, avisos, modais e prévias textuais. Os pesos
existentes são preservados com faces variáveis normal e itálica, de 100 a 900,
e tamanho óptico automático. A troca não modifica textos nem arquivos de mídia/logo.

Arquivos WOFF2 originais do Inter Project incluídos no projeto e servidos
localmente, com licença SIL OFL 1.1. Fonte normal pré-carregada e `font-display:
swap`; fallback Segoe UI/Arial se o recurso não puder ser usado. Não há dependência
de CDN/Google Fonts nem instalação no Windows. Origem fixa e hashes:
[arquivos da Inter](../src/main/resources/static/assets/fonts/inter/README.md).

## Login com painel institucional e cartão separado — 31/10/2026

Paulo preferiu o visual anterior ao login simplificado da seção 36 de AGENTS,
mas pediu menos texto. O login volta a ocupar a tela com painel verde à esquerda
e cartão branco independente à direita, sobre fundo claro. Mantidos símbolo
transparente, cores institucionais e Inter.

A lateral tem a marca, **Comunicação em sintonia.**, uma frase curta —
**Publicações e aprovações em um só lugar.** — e o nome da instituição.
Paulo esclareceu que deseja texto com equilíbrio, sem poluição; não eliminar toda
explicação. Retirados parágrafos longos, rótulos e chips repetidos. O cartão mostra **Acesse sua
conta**, campos, botão Entrar e as orientações de acesso/recuperação necessárias,
sem subtítulo ou ícone grande de boas-vindas. Primeiro acesso conserva seus campos
e instrução própria. Em telas menores, a marca acompanha o cartão e a lateral é
ocultada. O novo estilo do cartão é restrito ao login, sem criar cartões duplicados
na ativação/recuperação. Autenticação, permissões e políticas de senha são preservadas.

## Aplicação do nome e subtítulo — 31/10/2026

**UniFEF Comunica** aparece na aba, no menu, no carregamento e nas páginas
de ativação e recuperação. Por pedido posterior de Paulo, a marca visível no
login desktop/móvel mostra **Centro Universitário de Fernandópolis**, preservando
o subtítulo **Gestão de publicações**. Essa exceção no login não renomeia o produto.
Mantidos
Inter, símbolo oficial transparente, favicon, cores e visual de login recém-aprovado.
As áreas continuam Central do Marketing, Central da Direção e Central da Coordenação.

Mensagens atuais de acesso/conexão usam o novo nome. A consulta de auditoria
apresenta o rótulo atual sem atualizar eventos persistidos, e a interface continua
reconhecendo rótulos antigos. Legendas já publicadas, títulos de conteúdos, recibos,
histórico datado de testes e nomes operacionais de tarefas Windows existentes são
preservados; não representam uma nova marca aprovada. A escolha não renomeia a
pasta do projeto, o pacote Java, Maven, banco, variáveis ou cadastro externo Meta.

## Fotografia no login — experiência encerrada em 31/10/2026

Paulo forneceu `fef.jpg`, conferiu as versões com transparência e enquadramento
inteiro e decidiu **deixar o login sem foto**. Restaurado o fundo verde anterior
com círculos discretos. A foto não é utilizada nem incluída nos estáticos do
aplicativo; o original enviado pelo usuário permanece intacto. Mantidos marca,
textos, subtítulo, Inter, cartão e comportamento móvel.
## Refinamento de leitura e navegação — 04/11/2026

Mantidos marca aprovada, Inter e login sem fotografia. Estados informativos,
cabeçalhos, filtros e placeholders receberam contraste mais legível; fundos
secundários seguem o verde institucional. O menu lateral pode rolar em telas
baixas, mantendo o foco visível. Títulos recentes podem ocupar mais de uma linha.

Publicações, Agenda, Biblioteca e Relatório indicam a consulta atual, inclusive
para tecnologia assistiva. A Coordenação conserva somente suas três abas.
Resultados de publicações em até 640 px usam blocos verticais com conteúdo,
situação, perfil/envio e Abrir, preservando informações e semântica de tabela.
Filtros foram compactados sem mudar sua busca ou o escopo autorizado pelo backend.

Revisão visual nas três áreas com API fictícia isolada e em 390 px; 83 testes
JavaScript aprovados. JAR preparado em Java 17; arquivos já servidos pela
demonstração via fontes estáticos. Atualizar a página para carregar o visual.
Não houve alteração de dados, autenticação ou publicação no Instagram.

## Textos das três centrais — 08/11/2026

Paulo pediu reduzir novamente os textos de Marketing, Direção e Coordenação.
Priorizar título, conteúdo, situação e ação. Evitar subtítulos que repetem o
título, banners de sucesso redundantes e instruções sempre visíveis para ações
simples. Instruções necessárias para resolver um erro continuam em “Ver problemas”.

O comprovante real apresenta perfil, data e “Abrir no Instagram” quando há
permalink válido. O identificador Meta permanece armazenado e obrigatório para
validar o comprovante; apenas deixa de aparecer na consulta comum. Simulações
continuam identificadas como locais e sem envio ao Instagram. Janelas de consulta
usam “Fechar”; formulários mantêm “Cancelar” e a ação de confirmação.

Preservar os avisos que mudam uma decisão: duplicidade, resultado desconhecido,
revogação de acesso, recuperação/MFA, perda de códigos e suspensão de envios.
Não apagar conteúdo das pessoas, histórico, mensagens de erro armazenadas ou
informações necessárias para escolher o destino. Nenhuma regra de permissão,
aprovação, publicação ou conexão muda por esta revisão de textos.

No editor, retirar as dicas fixas sobre quantidade, extensão, tamanho e conversão
de mídia, além da explicação sobre legenda padrão. Post continua identificando o
carrossel pela quantidade de fotos. O campo de Story se chama **Texto de revisão**,
sem acrescentar um parágrafo de instrução. Validações de arquivo, mensagens de erro,
progresso de envio e prévia continuam disponíveis quando necessários.

## Apresentação com base vazia — 08/11/2026

Visão geral sem conteúdo usa um único painel e atalhos compatíveis com a área:
Direção acessa equipe, cursos e perfis; Marketing conserva Nova publicação e a
consulta de perfis. Não apresenta métricas fictícias ou cartões vazios duplicados.
Listas sem registros mostram uma mensagem curta, sem tabela/paginação vazias;
filtros ficam recolhidos e continuam disponíveis. Resultado filtrado ou página
posterior sem itens não é tratado como cadastro global vazio. Cursos e perfis
distinguem ausência de cadastro de ausência de resultado de busca.

Mantidas Inter, cores, marca, ações e permissões. A Coordenação conserva suas
três abas. Conferência visual automática interrompida pela ferramenta de
navegação por não conseguir validar a URL local; não anunciar inspeção visual
concluída com base somente nos testes de renderização.

