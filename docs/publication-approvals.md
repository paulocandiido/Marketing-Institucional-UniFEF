# Política atual de aprovações — 05/11/2026

Esta decisão do proprietário substitui a exigência institucional das versões anteriores.

| Conteúdo e destino | Aprovação exigida | Envio final |
| --- | --- | --- |
| Marketing para perfil institucional | Nenhuma | Marketing habilitado |
| Solicitação da Coordenação para perfil institucional | Nenhuma; passa pelo Marketing | Marketing habilitado |
| Solicitação da Coordenação para o curso de origem | Nenhuma; passa pelo Marketing | Marketing habilitado |
| Solicitação da Coordenação para outro curso | Coordenador vinculado ao curso de destino, depois do encaminhamento pelo Marketing | Marketing habilitado |

O aceite é independente por destino e versão. Um pedido do curso A para B e C
precisa dos dois aceites; o coordenador de A e a Direção não substituem B ou C.
Editar conteúdo, mídia ou legenda continua invalidando aprovações da versão anterior.
O Marketing conserva a revisão voluntária por coordenador para conteúdo próprio.

O coordenador continua solicitando, anexando mídia e acompanhando seu curso.
Não ganha permissão de publicar. Rascunho não enviado e solicitação ainda não
recebida pelo Marketing não podem ser confirmados para envio, mesmo sem aprovação.
Revogação, confirmação, agendamento e validação Meta continuam obrigatórios.

## Possível retorno da aprovação institucional

`MKOP_INSTITUTIONAL_APPROVAL_REQUIRED` tem padrão **false**. Somente uma decisão
futura pode reativá-la com **true** na configuração do servidor e reinicialização.
Não existe botão público nem parâmetro no formulário que mude essa regra.
O mesmo valor retornado pelo servidor controla os textos e a navegação da Direção.

Na inicialização, o sistema adapta os requisitos das tarefas atuais pendentes,
com auditoria e bloqueio transacional. Não muda conteúdo, versão, perfil, senhas,
papéis ou comprovantes. Dados da decisão anterior (autor, razão, revisão e data)
permanecem registrados; o novo estado de aprovação reflete a política vigente.

Envios agendados cujo requisito mudou ficam **Suspensos**, com confirmação anterior
invalidada; o Marketing precisa revisar e confirmar novamente. A atualização não
publica nada automaticamente. Destinos publicados, simulados, em envio ou de resultado
desconhecido não são reescritos. Executores e acesso à mídia revalidam a política;
resultado desconhecido continua exigindo reconciliação antes de qualquer reenvio.

Não há migração destrutiva ou mudança do esquema. O banco principal e o laboratório
não devem ser inicializados por uma simples atualização da demonstração.
