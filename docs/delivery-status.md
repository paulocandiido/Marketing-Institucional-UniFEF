# Fechamento técnico — UniFEF Comunica

Referência: 02/11/2026. Nome público **UniFEF Comunica**, subtítulo **Gestão de
publicações**. Esta entrega encerra o recorte de desenvolvimento local aprovado.
O ambiente institucional contínuo ainda depende da implantação e do aceite.

## Escopo entregue

| Grupo | Recursos |
| --- | --- |
| Pessoas e acesso | Três centrais, contas pessoais, vínculos por curso, ativação e recuperação por link, revogação imediata, segundo fator opcional e reautenticação |
| Conteúdo | Post com identificação automática de carrossel, Story de imagem, Reels MP4, mídia ordenada, prévias e legendas por perfil |
| Fluxo | Solicitação da Coordenação, encaminhamento pelo Marketing, aprovação independente por destino e versão, aprovação da Coordenação apenas em divulgações para outro curso; institucional sem aprovação da Direção |
| Envio | Confirmação, agendamento, suspensão, resultados por destino, idempotência, sucesso parcial, comprovantes e reconciliação de resultado desconhecido |
| Trabalho diário | Agenda, biblioteca autorizada, duplicação de rascunho, comentários, filtros no servidor, retorno à lista e proteção de alterações não salvas |
| Acompanhamento | Atividade por pessoa, avisos internos, relatório de resultados, saúde do agendador e quota de mídia |
| Operação local | Backup cifrado, restauração descartável, tarefas do Windows, diagnóstico e exportação portável com senha própria |
| Preparação institucional | Modelos sem credenciais, roteiro de aceite, proposta de retenção, guias de operação e pacote Windows sem segredos |

Implementação, evidências e limites: [melhorias](product-improvements.md).
O detalhamento de acesso por área continua em [base de acesso](access-foundation.md).
Na política de 04/11/2026, o institucional dispensa aprovação da Direção; somente Marketing autorizado envia. Consulte [a política atual](publication-approvals.md).
Não há liderança do Marketing, quarta central ou escolha de papel pelo cliente.

## Ambientes e artefatos

- **Demonstração:** `http://127.0.0.1:8088/`, com dados preservados e simulação
  identificada. Uso no próprio PC; não publica no Instagram.
- **Laboratório Meta:** seis comprovantes técnicos anteriores preservados,
  incluindo Post, Story, carrossel, agendamento e Reel. Permanece encerrado.
- **Backup portável verdadeiro:** gerado pelo proprietário em 02/11, com senha
  escolhida fora do chat. Estrutura externa e tamanho conferidos, SHA-256 registrado;
  conteúdo não aberto pelo agente. Continua neste PC.
- **Pacote Windows:** gerado pelo empacotador após compilação/testes; contém JAR,
  documentação, modelo de configuração sem segredos e preparação de recuperação.
  ZIP e arquivos internos são conferidos por SHA-256. É preparação para futura
  instalação; não inicia servidor nem habilita publicação real.

O pacote do aplicativo e o backup de dados têm finalidades diferentes. Preservar
ambos e a custódia das chaves; copiar só o JAR não recupera usuários/conteúdos.

## Verificação final

Suíte Java completa executada em 02/11/2026: **296 testes, zero falhas, erros ou
casos ignorados**, com Java 17 e PostgreSQL 17 temporário, encerrado ao terminar.
Inclui os bloqueios de chave MFA ausente/inválida e reautenticação desativada antes
da criação do datasource no perfil Windows. Os 82 testes da interface passaram
na revisão local anterior de 02/11; a interface não mudou nesta rodada.

Verificador Windows conferido no PowerShell 7 e Windows PowerShell 5 com valores
sintéticos, sem conexão de banco/rede. Preparação incompleta retorna código 1
também em JSON. O ensaio portável anterior passou em 14 verificações sintéticas.
Essas evidências não equivalem a teste da infraestrutura institucional.

## Condições para o uso institucional

1. Escolher destino externo, copiar o backup cifrado e ensaiar recuperação em outro
   computador. Guardar a senha separadamente.
2. Definir responsável pela operação, retenção e procedimento de perda de segundo
   fator. A chave MFA do banco existente deve acompanhar a recuperação.
3. Fazer os cadastros oficiais e o aceite das três áreas quando houver participantes.
   Os cadastros podem ocorrer depois, antes do acesso dos funcionários.
4. Preparar hospedagem, domínio/HTTPS e uma configuração própria para publicação
   institucional. O perfil preparatório Windows continua bloqueando efeitos reais.
5. Concluir requisitos de acesso/revisão Meta para as contas autorizadas e validar
   a implantação antes de liberar novos envios.

Esses itens não são comprovados por testes locais nem pelo relatório do pacote.
Nenhuma conta de nuvem, serviço, domínio, envio externo ou cadastro oficial foi
criado implicitamente durante o fechamento.

## Itens adiados expressamente

Exclusão local/no Instagram, WhatsApp, vídeos em Story/carrossel, SSO e multitenancy.
Não incluí-los como pendências de programação desta entrega sem reabrir seu escopo.

Para usar este computador: [guia local](local-completion.md).
Para a implantação futura: [encaminhamento](release-readiness.md) e
[Windows](windows-self-hosting.md). O trabalho seguinte deve partir de um novo
requisito, falha reproduzida ou etapa institucional escolhida.
