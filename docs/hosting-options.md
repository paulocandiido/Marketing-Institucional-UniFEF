# Escolha da primeira hospedagem online

**Estado em 07/11/2026:** o proprietário contratou e instalou a VPS Linux Locaweb:
4 GB, 2 vCPU, 70 GB SSD, Ubuntu 24.04.4 LTS, identificador `vps73354`.
Login root confirmado no console da Locaweb e identidade SSH conferida com esse
console. O proprietário também confirmou login root pelo PowerShell;
inventário concluído. O [preparo da base Linux](linux-vps.md) instalou Java 17,
PostgreSQL 17 e FFmpeg. `-Finish` concluiu com PostgreSQL ativo em loopback,
firewall ativo e nova conexão SSH conferida. Reinício e inspeção posterior
concluídos; PostgreSQL e firewall voltaram corretamente. A aplicação de
apresentação foi implantada e o proprietário confirmou login na Direção.
[Endereço temporário HTTPS](https://vps73354.publiccloud.com.br/) com certificado,
bloqueio anônimo e cookies seguros conferidos. Publicações seguem simuladas.
Domínio próprio ainda não definido; backup/restauração Linux e boot da aplicação
continuam pendentes. Continuidade em [guia Linux](linux-vps.md) e AGENTS.md,
seção 74. A demonstração 8088 e seus segredos permanecem no PC.

**Histórico de cotações de 02/11/2026:** o proprietário retomou a implantação online,
informou que ainda não contratou hospedagem e definiu inicialmente teto de R$ 50.
Na decisão mais recente, **aumentou o teto para R$ 100 mensais**, priorizando
resposta rápida no Brasil e descartando a opção de Singapura.
Depois de comparar Windows e Linux, o proprietário **escolheu Linux para o
servidor**. O PC de desenvolvimento continua com Windows. Naquela consulta,
provedor e domínio ainda não estavam contratados; a contratação posterior está acima.

Esclarecimento posterior do proprietário: a hospedagem da FEF só será considerada
**se o projeto for aprovado**. A implantação atual será independente, para
apresentação, dentro do orçamento informado. Não depender de servidor, domínio
ou autorização da TI da FEF para escolher esse primeiro ambiente. A transferência
ou adoção de domínio/infraestrutura institucional fica para uma etapa futura,
condicionada à aprovação; formato e responsabilidade ainda precisam ser definidos.

## Comparação para este projeto

| Critério | Linux, por exemplo Ubuntu Server | Windows Server |
| --- | --- | --- |
| Aplicação | Mantém Java 17, Spring Boot e PostgreSQL 17 | Mantém a mesma aplicação |
| Computador do proprietário | Continua com Windows/IntelliJ | Continua com Windows/IntelliJ |
| Operação | Precisa de novos scripts de implantação e gestão de segredos | Preparação PowerShell existente, ainda sem implantação |
| Licença | Distribuição Ubuntu Server pode ser usada sem licença Windows | Provedor pode cobrar licença Windows adicional |
| Orçamento | Opção técnica recomendada para buscar menor custo | Cotação completa precisa incluir licença; não há plano escolhido |

O dimensionamento inicial sugerido para uma apresentação controlada é 2 vCPU,
4 GB de RAM e disco SSD. É uma estimativa de partida, não resultado de teste de
carga. A capacidade deve ser medida com uploads/vídeos e uso concorrente.

## Ofertas publicadas nas páginas oficiais

| Oferta | Recursos | Preço anunciado e condições |
| --- | --- | --- |
| Hostinger KVM 1 | 1 vCPU, 4 GB, 50 GB NVMe | R$ 29,99/mês equivalente; R$ 719,76 por 24 meses, total integral ou parcelado em até 12 vezes; renovação R$ 59,99/mês pelo mesmo período |
| Locaweb VPS Linux 4 GB | 2 vCPU, 4 GB, 70 GB SSD | R$ 32,90/mês equivalente em contratação de 24 meses; renovação R$ 63,92/mês; confirmar a forma de cobrança no checkout |

Fontes: [Hostinger](https://www.hostinger.com/br/servidor-vps),
[Locaweb](https://www.locaweb.com.br/servidor-vps/).
Sobre a licença Windows adicional em VPS:
[Contabo](https://contabo.com/blog/kb/103000270398-can-i-use-my-own-windows-license-on-my-contabo-server/).

Esses anúncios não representam uma contratação mensal avulsa até R$ 50, e as
renovações citadas ultrapassam o teto informado. Não recomendar compra sem conferir
prazo, valor total, renovação e eventuais adicionais. Preços podem mudar.
Não houve contratação, criação de conta ou envio de dados de pagamento.

## Cotação anterior de Singapura — descartada pelo proprietário

Configurador oficial da [OVHcloud VPS-1](https://www.ovhcloud.com/en/vps/configurator/?planCode=vps-2027-model1),
conferido em 02/11/2026: VPS-1 2027, 2 vCore, 4 GB de RAM e 40 GB SSD NVMe,
quantidade 1, Ubuntu 24.04, opção **No commitment** e total de **US$ 5,35 por
mês antes de impostos**. Não confundir com o preço inicial de US$ 4,54/mês
equivalente no compromisso anual. Adicionais pagos não foram selecionados.

Somente Singapura apareceu disponível nessa oferta durante a consulta; Europa
e América do Norte não tinham local disponível. A distância pode aumentar a
latência para usuários no Brasil. Estoque e valores podem mudar. Conferir o
total convertido, tributos e custos do cartão antes de pagar, respeitando o
teto então vigente de R$ 50; a cotação em dólares não garantia esse teto em reais.

A seleção foi apenas uma cotação anônima, sem continuar pedido, aceitar contrato,
criar conta ou efetuar pagamento. Provedor permanece uma recomendação, não uma
decisão do proprietário. Captura privada em `.local/audit-review/vps-linux-quote-20261102.png`.

## Recomendação atual: VPS Linux no Brasil até R$ 100

No [configurador oficial da Locaweb com ciclo mensal](https://www.locaweb.com.br/contratar-vps-locaweb/?plan=4&platform=linux&memory=4&vcpus=2&disk=8&transf=5&direct=1&period=1),
selecionado explicitamente **Mensal**, quantidade 1: VPS 4 GB Linux, 2 vCPU e
70 GB SSD. Cotação de 02/11/2026: **R$ 53,90 no primeiro mês e R$ 79,90/mês a
partir do segundo**. Link direto `period=1` validado em nova navegação: rádio
Mensal selecionado e resumo de R$ 53,90 por mês após a inicialização da página.
Na cotação anterior, mudar a seleção não atualizava a URL `period=24`; usar o
link mensal acima e sempre conferir o rádio e o total efetivo.
Não selecionar anual/bienal com base no preço equivalente anunciado.

A [página do produto](https://www.locaweb.com.br/servidor-vps/) declara
infraestrutura no Brasil, cobrança em reais com impostos incluídos e Ubuntu
24.04 LTS disponível. Recomendação técnica: Ubuntu 24.04 sem painel pago.
A localização tende a reduzir a latência em comparação a Singapura; não é uma
garantia de desempenho da aplicação. Medir uso concorrente, uploads e vídeo
após instalar. 4 GB é o ponto inicial de dimensionamento, não resultado de carga.

Na cotação de 02/11, o agente não clicou em Continuar, criou conta ou contratou.
O proprietário contratou posteriormente, conforme estado acima. Captura privada da cotação:
`.local/audit-review/vps-brasil-mensal-20261102.png`. Conferir valores e ausência
de adicionais no resumo final antes de pagamento; domínio não está incluído
nesta cotação.

## Próxima decisão

**Esclarecimento mais recente: contratar somente um mês**, com intenção de migrar
depois para a instituição. Não indicar compromisso anual/bienal ou confundir
parcelamento com assinatura de um mês. Migração institucional depende de aprovação
e ambiente disponível; não há confirmação de infraestrutura já liberada.

Para a opção mensal Locaweb, o [contrato V02.2026](https://sources.locaweb.com.br/site/contratos/contrato-vps-locaweb.pdf)
prevê renovação automática sem manifestação escrita com 15 dias de antecedência
(cláusula 2.1). Confirmar com o suporte a não renovação ao fim do primeiro ciclo,
preservando acesso até a data paga, e guardar protocolo antes de contratar. Não
confundir não renovação com cancelamento imediato nem presumir ausência de prazo
de aviso. Validar backup e destino antes do encerramento efetivo.

Selecionar uma oferta Linux compatível com a forma de pagamento e o teto.
Também confirmar domínio e se a primeira implantação
usará domínio próprio ou um endereço temporário para a apresentação. Uso
institucional e infraestrutura da FEF ficam para depois de eventual aprovação.

A primeira proposta é homologação separada, com contas novas, senhas fortes e
dados fictícios. Não expor a demonstração 8088, não reaproveitar suas senhas curtas
e não habilitar envios reais implicitamente. A escolha de Linux exige adaptar
instalação, inicialização e custódia de segredos; não copiar a configuração DPAPI
do Windows para o servidor.
