# Roteiro de validação com as três áreas

Executar primeiro em ambiente isolado, com contas e conteúdos fictícios. Pessoas
reais e lista oficial ainda não foram fornecidas. Registrar data, navegador,
resolução, operador, resultado observado e evidência sem credenciais.

| Área | Cenário | Resultado esperado |
| --- | --- | --- |
| Direção | Criar convite, reemitir e ativar | Só último link funciona; pessoa escolhe senha |
| Direção | Revogar usuário com página aberta | Sessão encerra e próximas operações são negadas |
| Marketing | Retirar somente publicação | Login preservado, envio bloqueado |
| Coordenação A | Consultar curso B sem vínculo | Nada de B é exposto pela busca, biblioteca ou comentários |
| Coordenação | Solicitar e receber comentário | Marketing encaminha; comentário não aprova |
| Marketing | Publicar no curso | Revisão de conteúdo e permissão válida |
| Institucional | Marketing habilitado confirma sem aprovação da Direção | Envio permitido na política atual; Direção e Coordenação não executam |
| Coordenação | Pedido para o próprio curso e para outro curso | Próprio curso dispensa aprovação; outro exige seu coordenador, após Marketing encaminhar |
| Marketing | Duplicar conteúdo concluído | Novo rascunho, sem aprovações ou confirmação herdadas |
| Editor | Sair, cancelar ou logout com alterações | Aviso; continuar editando conserva o conteúdo |
| Editor | Upload e arquivo rejeitado | Progresso claro; erro explica limite/formato |
| Busca | Conteúdo fora da primeira página | Encontrado; filtros/página preservados ao voltar |
| Agenda | Período, perfil, situação | Só destinos autorizados e datas de Brasília |
| Envio | Duas contas com resultados distintos | Relatório distingue sucesso, falha, desconhecido e simulação |
| Segurança | Código MFA repetido | Rejeitado; código de recuperação consome uma vez |
| Agendamento | Sair do navegador após confirmar | Worker revalida e executa sem segunda confirmação |
| Monitoramento | Worker parado/backup atrasado | Atenção na proteção dos dados/avisos da Direção |
| Desastre | Exportar/recuperar em outra máquina | Dados/chaves/recibos conferidos, sem reenvio automático |

## Teclado e celular

- Tab/Shift+Tab alcançam ações em ordem; foco visível e nomes compreensíveis.
- Dialog abre com foco interno; Tab não escapa; Escape fecha; foco retorna à origem.
- Campos têm rótulos; erros são anunciados; progresso usa região de status.
- Testar 390 px e 1280 px, zoom de 200%, legendas longas e nomes extensos.
- Tabelas extensas rolam dentro do próprio bloco, sem arrastar a página inteira.
- Miniaturas não substituem a prévia; vídeo mantém orientação e controles.
- Conferir contraste e identificação por texto, sem depender apenas de cores.
- Não capturar senhas, chaves MFA, convites ou links de recuperação ativos.

Modelo de registro: `docs/templates/validation-results.csv`. Não marcar um cenário
como concluído sem executá-lo e registrar o resultado. A verificação técnica
automatizada e a conferência visual não substituem a aceitação pelos funcionários.
