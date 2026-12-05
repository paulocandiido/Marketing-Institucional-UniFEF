# Encaminhamento da primeira versão utilizável

Este documento separa o que foi comprovado, o que está em validação e o que ainda
depende de decisão/configuração. Não representa liberação do sistema para todas
as contas reais da FEF.

## Estado atual — 02/11/2026

**Atualização de 07/11 para entrega em 10/11:** VPS online com HTTPS e primeiro
login confirmado. Backup real restaurado em base descartável e copiado cifrado
para o PC. O servidor ainda simula envios. Integração Linux limitada aos dois
perfis preparada localmente, com 335 testes Java aprovados; configuração privada,
OAuth e publicações nessa VPS pendentes. Atualização posterior: configuração
privada/ativação concluída pelo proprietário após novo backup restaurado/copiado;
runtime real e proteções externas conferidos. Ainda faltam OAuth e comprovantes
de envio nesta VPS. Seguir [ensaio Linux](linux-instagram-test.md).
O texto abaixo preserva o estado anterior e os testes do laboratório Windows.

A lista de aperfeiçoamentos aprovada foi implementada. A coleção de resultados
Java foi executada integralmente com **296 casos sem falhas**, e os **82 testes JavaScript** foram
executados novamente em 02/11, sem falhas. As evidências e os limites estão em
[product-improvements.md](product-improvements.md). Os totais menores abaixo
referem-se às etapas históricas, não à coleção atual.

O [fechamento técnico](delivery-status.md) reúne o escopo entregue e as condições
institucionais. A preparação Windows foi atualizada para conferir chave MFA e
reautenticação antes de abrir o banco, mantendo todos os efeitos reais bloqueados.

As seis publicações reais de laboratório estão registradas; não há autorização
implícita para novos envios. Demonstração e backup continuam locais. Cadastros
oficiais podem ocorrer posteriormente, antes do acesso pelos funcionários.
Hospedagem/piloto permanecem adiados. O [guia local](local-completion.md) reúne
inicialização, diagnóstico, manutenção e dependências para a etapa institucional.

## Comprovado

- Java 17, Spring Boot, Maven e PostgreSQL preservados; três centrais e logins pessoais.
- Papéis, vínculos por curso, revogação de acesso/sessão, permissão de publicação
  separada, CSRF, hashes de senha e auditoria protegida no banco.
- Pedidos da Coordenação, encaminhamento pelo Marketing, aprovação independente
  por destino e revisão de conteúdo; histórico restrito ao curso.
- OAuth e tokens cifrados no laboratório; dois Posts JPEG reais confirmados pela
  Meta, um no curso e outro no perfil institucional de teste.
- No teste institucional, a Direção aprovou a mesma versão enviada pelo Marketing.
  Marketing sem aprovação e Direção tentando enviar foram bloqueados pelo backend.

Comprovantes e procedimento: [teste real](instagram-live-test.md).

## Capacidades implementadas, fechadas por configuração

Story de imagem, carrossel JPEG de 2 a 10 imagens e agendamento real têm controles
separados, desativados por padrão. A habilitação da publicação real de Post não
concede autorização implícita para esses efeitos adicionais.

| Capacidade | Propriedade do servidor | Padrão |
| --- | --- | --- |
| Story | `mkoperation.real-publishing.stories-enabled` | `false` |
| Carrossel | `mkoperation.real-publishing.carousels-enabled` | `false` |
| Agendamento real | `mkoperation.real-publishing.scheduling-enabled` | `false` |
| Reels MP4 | `mkoperation.real-publishing.reels-enabled` | `false` |

Os testes usam gateways Meta substituídos e PostgreSQL temporário. Uma ativação
posterior exige autorização específica do proprietário para o teste externo, sem
publicar em outros perfis nem habilitar o ambiente de demonstração.

Em 27/10/2026, o proprietário autorizou explicitamente habilitar os três controles
no laboratório dos dois perfis e realizar os três envios técnicos somente em
`curso.sistemas`. A ativação é por opções explícitas do inicializador; não foi
alterado o padrão fechado do projeto. A suíte correspondente passou com **207
testes Java e 20 JavaScript**, sem falhas, usando PostgreSQL 17 temporário.

Depois dessa autorização, Story, carrossel e Post agendado foram publicados no
curso e tiveram comprovantes Meta persistidos. O teste agendado foi confirmado
para 21h03 de 27/10/2026; a sessão do Marketing recebeu HTTP 401 após logout e o
worker iniciou o envio sem reconfirmação. A Meta concluiu às 21h04min33s. A geração
e restauração de backup em base descartável também foram validadas: contagens e
digests de 11 tabelas coincidiram, preservando cinco comprovantes reais.

O proprietário escolheu servidor e domínio próprios em Windows, ainda a preparar.
O roteiro correspondente está em [windows-self-hosting.md](windows-self-hosting.md).
Um perfil de preparação `windows-server` e um empacotador explícito foram
acrescentados para essa etapa. Ele não habilita Meta, publicação ou simulação em
produção; recusa configuração insegura antes de inicializar o datasource.

O fluxo de carrossel mantém checkpoints dos filhos na ordem aprovada, espera o
processamento e publica apenas o container pai. Story exige conta Empresa e JPEG
vertical 9:16 neste recorte; o texto de revisão não vira legenda no Instagram.
Todos os JPEGs têm até 8 MB e largura de 320 a 1440 pixels; carrosséis mantêm a
mesma proporção entre imagens para evitar recorte posterior à aprovação.
Os limites atuais de upload e vídeo estão em [video-reels.md](video-reels.md);
o limite HTTP agregado é 85 MB por requisição.

Um agendamento guarda a confirmação antecipada. Os containers são criados no
instante de execução; acesso, permissão, revisão, aprovação, conexão e destino são
conferidos novamente. Suspensão ou revogação impede os destinos ainda não enviados.
Não é necessário manter o navegador aberto; servidor, banco e endereço HTTPS de
mídia precisam permanecer disponíveis.

## Antes de um piloto contínuo

1. Testes controlados de Story, carrossel e Post agendado no perfil de laboratório
   concluídos em 27/10/2026, com confirmação Meta persistida e sem repetir sucessos.
2. Definir hospedagem e domínio HTTPS estável. Quick Tunnel é temporário e não
   garante que o computador permaneça ligado ou que a URL continue disponível.
3. Preparar ambiente de homologação persistente separado da demonstração e depois
   um ambiente de produção próprio. O modo real atual aceita somente os perfis
   `instagram-lab`/`test`; remover essa restrição exige um recorte de implantação
   com configuração, credenciais, backup e testes próprios.
4. Concluir configuração/revisão do app Meta para as contas que participarão do
   piloto. Os dois perfis de teste autorizados não representam liberação das
   contas oficiais da instituição.
5. Obter a lista de cursos, responsáveis e integrantes do Marketing; provisionar
   acessos pessoais e validar os vínculos sem importar senhas do Instagram.
6. Recuperação por link da Direção, troca pessoal de senha e chave de emergência
   pessoal estão implementadas. A última Direção precisa guardar sua chave antes
   de perder o acesso; sem ela, ainda é necessária recuperação administrativa.
   Segundo fator e reautenticação estão implementados, com [procedimento próprio](security-and-mfa.md).
   Obrigatoriedade institucional, adesão dos usuários e recuperação de perda total
   ainda devem ser validadas antes da produção.
7. Backups diários cifrados, restauração verificada, retenção e quota de mídia
   estão implementados nos ambientes locais. Produção ainda exige estratégia
   externa de desastre e política institucional de retenção. A [exportação portável
   protegida](disaster-recovery.md) está preparada; falta escolher destino externo
   e realizar o ensaio integral em outra máquina.
8. Reconciliação assistida está implementada com evidências Meta e conferência
   humana obrigatória. Sem prova suficiente, `UNKNOWN` permanece bloqueado para
   reenvio; a busca vazia não autoriza converter o destino em falha.

Reels MP4, avisos internos e Minha conta foram implementados. Vídeos em Story ou
carrossel, notificações WhatsApp e multitenancy continuam pendentes. A preparação
do piloto foi adiada pelo proprietário; o trabalho atual é aperfeiçoar o produto.
Detalhes e limites: [conta e operações](account-and-operations.md).

Em 31/10/2026, o Reel técnico autorizado em `curso.sistemas` foi publicado uma
única vez, com ID Meta **18111735059230977** e [comprovante](https://www.instagram.com/reel/DfKUZ2ZFSeV/).
O laboratório conserva seus cinco comprovantes anteriores mais o de Reels;
aplicativo/túnel de teste foram encerrados. Isso não habilita Reels em produção.

## Critério para considerar a primeira versão encerrada

Os fluxos de imagem aprovados devem passar nos testes negativos de acesso,
aprovação, suspensão, duplicidade e falha parcial; cada envio real deve ter ID
Meta persistido. O proprietário deve conseguir operar uma campanha de teste pelas
telas de cada central em HTTPS estável, recuperar o ambiente a partir de backup e
identificar falhas sem expor credenciais. Somente então ampliar gradualmente para
os perfis institucionais autorizados.

## Observação da revisão de acesso de 30/10/2026

- [x] Corrigido o encerramento/redispatch do canal de sessão. A exceção limita-se à continuação ASYNC de GET `/api/session/events` marcada internamente após autenticação; a entrada inicial e os demais caminhos continuam protegidos. Testes cobrem sessão revogada, redispatch e acesso anônimo. Revisão das três áreas em 31/10/2026 não reproduziu a exceção. Referência: [autorização por tipo de dispatch no Spring Security](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html).

Verificação das melhorias: **282 testes Java e 72 JavaScript aprovados**, sem
falhas/erros/ignorados. Demonstração atualizada após backup cifrado restaurado em
base descartável; 17 tabelas anteriores conferidas sem mudanças. As novas tabelas
V12 são aditivas. Isso não habilita produção nem outras contas reais da instituição.
