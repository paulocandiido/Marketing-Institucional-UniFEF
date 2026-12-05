# Conclusao da etapa local

Referencia: 02/11/2026. A lista de aperfeicoamentos aprovada foi implementada;
o estado e as evidencias anteriores estao em [product-improvements.md](product-improvements.md).
Esta entrega permite continuar usando e validando o sistema neste computador.
Nao representa liberacao para operacao institucional continua.

## Abrir e conferir

No PowerShell, entre na raiz do projeto:

```powershell
Set-Location 'C:\Users\prcan\OneDrive\Desktop\SO\mkoperation'
.\scripts\start-local-demo.ps1
```

Mantenha o terminal aberto enquanto usar a demonstracao. Quando a aplicacao
terminar de iniciar, abra <http://127.0.0.1:8088/>. Se ela ja estiver funcionando,
nao abra outra instancia. As contas existentes continuam com os mesmos acessos;
reiniciar nao apaga usuarios, senhas, cursos, publicacoes ou comprovantes.

Em outro terminal, a verificacao somente de leitura pode ser feita com:

```powershell
.\scripts\check-local-demo.ps1
```

O diagnostico confere o modo local de simulacao, tres APIs sem sessao, copia do
JAR, backup de ate 26 horas, hashes do backup cifrado e snapshots protegidos de
chaves, alem das duas tarefas do Windows. Retorna codigo 0 somente quando todas
essas verificacoes passam; codigo 1 pede atencao. Uma tarefa em execucao ainda
nao tem resultado final: aguarde e confira novamente. Nao cria usuarios, nao
decifra chaves, nao inicia servicos e nao faz publicacoes. Para integracao local,
`-Json` produz os mesmos resultados em formato estruturado.

Esse diagnostico nao autentica como funcionario nem substitui testes das regras
de negocio, verificacao dos workers pela Direcao ou aceite das pessoas.

## Backup e encerramento

O backup diario da demonstracao permanece as 09:00, no usuario atual do Windows.
A configuracao permite iniciar e continuar na bateria. O computador precisa estar
ligado, com o usuario conectado; nenhuma tarefa garante operacao com o PC desligado.
Nao e necessario deixar o navegador aberto para a rotina de backup.

Para gerar uma copia atual e conferir sua restauracao em banco descartavel:

```powershell
.\scripts\run-maintenance-backup.ps1 -Instance demo -VerifyRestore
```

Nao execute duas rotinas de backup ao mesmo tempo. Confira o resultado antes de
encerrar o Windows. A verificacao restaura somente em base nova e descartavel,
sem substituir o banco da demonstracao ou o banco principal `mkoperation`.

Para encerrar o aplicativo de forma organizada:

```powershell
.\scripts\stop-local-demo.ps1 -Instance demo
```

O monitor acusar indisponibilidade depois do encerramento e esperado. Para voltar
a usar, execute o inicializador; ele reaproveita os dados locais existentes.

## O que pode ficar para depois

| Etapa | Situacao |
| --- | --- |
| Cadastros oficiais | Podem ser feitos depois; manter exemplos durante os testes |
| Aceite dos funcionarios | Usar o [roteiro das tres areas](acceptance-and-accessibility.md) quando houver participantes |
| Backup fora deste PC | Exportacao protegida preparada; destino e copia externa ainda nao definidos |
| Retencao e obrigatoriedade de MFA | Decisoes institucionais, sem excluir conteudo ou inscrever usuarios automaticamente |
| Servidor e dominio | Adiados pelo proprietario; o sistema local funciona com este unico PC |
| Novas contas e publicacoes reais | Dependem da retomada autorizada do laboratorio e depois da implantacao |

Um arquivo guardado somente neste disco nao protege contra a perda do disco.
A pasta do projeto estar dentro do OneDrive nao comprova sincronizacao nem
recuperabilidade: backups DPAPI dependem deste usuario/Windows. Quando houver
um destino escolhido, usar a [exportacao portavel com senha propria](disaster-recovery.md)
e guardar a senha separadamente. Nenhum envio para a nuvem foi feito nesta entrega.

A recuperação portável recebeu validação completa do pacote e limpeza de falhas
em 02/11/2026, com 14 verificações sintéticas. Há um [passo a passo para gerar o
arquivo protegido neste PC](disaster-recovery.md#preparar-a-cópia-enquanto-há-somente-este-pc),
com senha escolhida pela própria pessoa. Isso prepara a cópia; não comprova que
ela foi guardada fora deste disco.

O proprietário gerou a primeira exportação verdadeira em 02/11/2026. O arquivo
foi encontrado, sua estrutura/tamanho externos conferidos e um recibo SHA-256
registrado ao lado dele em `.local/portable-exports`. O conteúdo não foi aberto
pelo agente. Essa cópia local ainda precisa ser guardada em um destino externo;
a recuperação integral em outra máquina continua pendente.

Exclusao de publicacoes, WhatsApp, videos em Story/carrossel e multitenancy
permanecem fora do recorte atual; nao foram incluidos implicitamente como parte
da conclusao local.
