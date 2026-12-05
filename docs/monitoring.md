# Monitoramento operacional

**Minha conta → Proteção dos dados** (Direção) mostra armazenamento, último backup
e saúde dos workers. Cada ciclo efetivamente executado grava heartbeat. A consulta
identifica ausência de sucesso recente, falhas capturadas e destinos com atraso
superior a dois minutos. Worker desativado aparece como desativado, não como
saudável. Avisos não significam autorização para reenviar resultados desconhecidos.

Os detalhes são autenticados e exclusivos da Direção. A página pública não expõe
filas, nomes de pessoas, caminhos de arquivos ou credenciais.

Disponibilidade externa ao processo pode ser verificada por:

```powershell
.\scripts\check-local-availability.ps1 -Instance demo
.\scripts\install-local-monitor-task.ps1 -Instance demo
```

Para conferir também modo de simulação, bloqueio anônimo, pacote, backup e tarefas,
use `scripts/check-local-demo.ps1`. Esse diagnóstico é somente de leitura, retorna
1 se houver atenção e aceita `-Json`. Uma tarefa em execução deve terminar antes
da conferência do seu resultado. Referência: [guia local](local-completion.md).

A tarefa verifica o endereço local a cada cinco minutos, grava apenas instância,
estado e horário em `.local/monitoring/<instância>/status.json` e retorna erro
quando indisponível. Não inicia serviços nem tenta publicar, renovar Meta ou
restaurar banco. No laboratório desligado, indisponível é esperado; não instalar
monitor contínuo para ele enquanto os testes estiverem encerrados.

A resposta deve ser JSON do contrato de runtime com os booleanos e o modo esperados
da instância. HTTP 200 de outro serviço, conteúdo inválido ou redirecionamento não
são considerados disponibilidade confirmada.

A tarefa da demonstração foi instalada e executada com resultado 0. A configuração
não interativa evita prompts e permite a verificação leve na bateria; não altera
política de execução ou configurações de segurança do Windows.

Em 02/11/2026, corrigida a inicialização que podia mostrar uma janela preta a
cada cinco minutos. As tarefas agora usam `wscript.exe //B //Nologo` com o
inicializador local `scripts/run-local-background.wsf`, que abre o PowerShell
oculto desde o início. Não basta marcar a tarefa como oculta ou passar
`-WindowStyle Hidden` ao próprio PowerShell quando ele é o processo inicial.
O inicializador aceita apenas monitor/backup e demo/instagram-lab, aguarda a
conclusão e devolve o código real da rotina ao Agendador. Falha não vira sucesso.

As três tarefas existentes (monitor demo e backups demo/laboratório) receberam
somente a troca da ação. Horários, usuário, nível limitado, condições de bateria
e repetição foram preservados por comparação do XML. Os instaladores foram
atualizados para manter essa execução silenciosa nas próximas instalações.
Teste isolado sem banco/rede: `scripts/test-local-background.ps1`, com 11 casos
aprovados no Windows PowerShell 5, incluindo caminhos com espaço/Unicode,
retorno de erro, argumentos recusados e arquivo ausente. Windows Script Host
precisa estar disponível; não habilitar componentes ou alterar políticas para
contornar restrições institucionais. Este inicializador é exclusivo do Windows.

Limites: computador desligado e usuário desconectado impedem a tarefa. Um monitor
externo independente, canal de plantão e responsáveis dependem do futuro ambiente.
Para uma falha: verificar disponibilidade, fila e último heartbeat/backup; preservar
evidências; corrigir a causa; conferir os destinos `UNKNOWN`; não repetir sucessos.
