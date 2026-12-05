# Conexão oficial com Instagram — primeira etapa

Esta etapa prepara autorização e consulta de identidade. A demonstração da porta
8088 e seu agendador continuam simulados. O laboratório separado para o primeiro
envio real está descrito em [Primeiro teste real](instagram-live-test.md).
Adicionar uma conta ao painel da Meta não conecta automaticamente o cadastro local.

## Situação do laboratório em 26/10/2026

Segundo o proprietário, os dois perfis de teste foram convertidos para Empresa,
adicionados ao aplicativo MKOperation na Meta e aceitaram os convites de Testador
do Instagram. A captura mais recente mostra `curso.sistemas` e `instituicaofef`;
o nome do curso foi informado inicialmente com outra grafia. A identidade definitiva
será conferida pela API, sem inferir vínculo apenas do nome digitado.

O ambiente disponível continua sendo `http://127.0.0.1:8088`. Ele não possui retorno
HTTPS configurado nem credenciais Meta no processo. A conexão permanece desabilitada
por padrão. Nenhum token real foi recebido, armazenado ou usado nesta implementação.
Não é necessário gerar manualmente os tokens no painel: o fluxo OAuth captura a
autorização no servidor, depois que os pré-requisitos abaixo forem configurados.

## Operação e autorização

A Direção inicia a conexão na aba **Perfis Instagram**, ação **Conexão**, dentro da
central já existente. Marketing só consulta a situação; a Coordenação mantém suas
três abas e o isolamento por curso. Esse recorte acompanha a administração atual
dos cadastros pela Direção e não concede uma nova permissão aos coordenadores.

A pessoa autorizada entra diretamente no Instagram e autoriza o perfil selecionado.
O MKOperation não apresenta campo para senha do Instagram nem para colar token.
O nome retornado pela Meta deve coincidir com o cadastro local; o tipo deve ser
profissional e as permissões básica e de publicação devem ter sido concedidas.
Antes do teste, a Direção deve revisar os cadastros ilustrativos locais para que
representem os perfis corretos. Nenhum cadastro existente foi renomeado automaticamente.

O retorno OAuth usa estado aleatório de uso único, com validade de cinco minutos.
Somente hashes do estado e da sessão são persistidos. O estado fica vinculado ao
usuário, sua revisão de acesso, à sessão e à versão/nome exatos do perfil. A sessão
original deve continuar ativa. O código é trocado exclusivamente pelo servidor.
O estado é consumido antes da chamada externa e não pode ser reutilizado após erro.

O backend volta a conferir usuário, acesso e perfil depois da comunicação externa.
A desconexão avança a versão do perfil mesmo sem token armazenado, impedindo que
uma autorização em andamento ou renovação antiga recrie uma conexão removida.
Alterar o username ou desativar o cadastro remove a autorização local e os estados
pendentes. A desconexão remove as credenciais deste ambiente; o titular também pode
revogar o aplicativo na área Apps e sites do Instagram.

## Configuração do servidor

| Variável | Finalidade |
| --- | --- |
| `MKOP_META_ENABLED` | `false` por padrão; só habilitar após configurar os demais campos |
| `MKOP_META_INSTAGRAM_APP_ID` | ID do **app do Instagram** mostrado na configuração Instagram Login |
| `MKOP_META_INSTAGRAM_APP_SECRET` | Segredo do **app do Instagram**, somente no servidor |
| `MKOP_META_REDIRECT_URI` | URL HTTPS absoluta terminada exatamente em `/api/meta/instagram/callback` |
| `MKOP_META_GRAPH_VERSION` | Versão explícita da API, no formato `vN.N`, a validar no app Meta |
| `MKOP_META_TOKEN_KEY` | Chave aleatória de 32 bytes, codificada em Base64, somente no servidor |

Não confundir o ID/segredo do app do Instagram com os do aplicativo principal Meta.
Não colocar valores reais no Git, propriedades, documentação, histórico do terminal
ou conversa. Usar o gerenciador de segredos do ambiente; na IDE, injetar no processo
local sem versionar os valores. Arquivos `.env` continuam ignorados e não são
carregados automaticamente. Não gerar uma nova chave a cada inicialização: preservar
a chave fora do banco e manter backup seguro; perdê-la exige novas autorizações.
A rotação para múltiplas chaves simultâneas não faz parte deste recorte.

Registrar na Meta a mesma URI de retorno, com esquema, host, porta e caminho exatos.
O MKOperation precisa ser aberto pelo mesmo endereço HTTPS antes de iniciar OAuth,
para que a sessão original volte no callback. O cookie deve ser `Secure` em HTTPS;
o padrão fora de `local-demo` permite `MKOP_SESSION_COOKIE_SECURE=true`.
O perfil `local-demo` existente permanece restrito a HTTP/loopback e não foi exposto
à Internet. Não habilitar encaminhamento de cabeçalhos sem um proxy confiável nem
abrir toda a demonstração publicamente para obter um callback.

As credenciais PostgreSQL, `ddl-auto=none` e habilitação opt-in de Flyway permanecem
inalteradas. V6 adiciona somente tabelas de conexão e estado OAuth, sem modificar
migrações anteriores nem alterar conteúdos, usuários ou permissões existentes.
O banco real `mkoperation` não deve ser migrado implicitamente.

## Proteção e estados

Tokens em repouso usam AES-256-GCM, nonce aleatório e dados autenticados vinculados
ao cadastro e ao identificador Instagram. A chave fica fora do banco. Respostas,
auditoria, redirecionamentos e exceções não contêm tokens, código OAuth ou segredo.
O cliente HTTP tem hosts fixos, não segue redirects, limita resposta e duração,
e não contém operação de publicação. Não habilitar logs de corpos/cabeçalhos HTTP
ou `jdk.httpclient.HttpClient.log`: a troca/renovação oficial pode transportar
credenciais em parâmetros de URL exclusivamente no servidor.

- `NOT_CONNECTED`: não há autorização local.
- `CONNECTED`: identidade/permissões verificadas e prazo local ainda válido.
- `EXPIRED`: exige nova autorização, não tenta renovar um token vencido.
- `REAUTH_REQUIRED`: credencial recusada ou perfil inelegível; reconectar.
- `DISABLED`: há registro, mas a integração está desabilitada neste processo.

O status não é uma sondagem contínua da Meta. `lastVerifiedAt` indica a última
validação. Renovação é uma ação da Direção, disponível para autorização válida
emitida há pelo menos 24 horas. Falha temporária preserva a conexão; recusa de
autorização remove a cifra e exige reconexão. A automação de renovação fica para
uma etapa operacional posterior; nenhum agendamento real depende desta entrega.

## Contratos HTTP

Todas as rotas exigem sessão ativa; mutações exigem CSRF. Apenas a Direção inicia,
renova ou remove a conexão. A consulta preserva o escopo do cadastro de perfil.

| Método e rota | Resultado |
| --- | --- |
| `GET /api/meta/instagram/config` | Somente `enabled`, sem dados de configuração sensíveis |
| `GET /api/instagram-accounts/{id}/connection` | Estado, identidade, validade, última verificação e `canRefresh` |
| `POST /api/instagram-accounts/{id}/connection/authorize` | Recebe `version`; retorna URL oficial e validade do estado |
| `GET /api/meta/instagram/callback` | Valida sessão/estado e redireciona com resultado fixo, sem código ou token |
| `POST /api/instagram-accounts/{id}/connection/refresh` | Renova e revalida a identidade; nunca retorna token |
| `DELETE /api/instagram-accounts/{id}/connection` | Remove credencial local e cancela autorizações pendentes/em andamento |

## Verificação e limites antes do primeiro teste real

Testes usam gateway substituído e PostgreSQL temporário isolado, além de fixtures
de transporte HTTP sem rede. Eles verificam regras internas e proteção de segredos;
não provam aceitação do protocolo pelo aplicativo Meta do proprietário.

Verificação concluída em 26/10/2026: 152 testes Java e 13 JavaScript aprovados,
sem falhas. A demonstração 8088 foi atualizada após backup local e comparação de
contagens: usuários, perfis, publicações, destinos e recibos anteriores preservados.
V6 está aplicada somente à demonstração e aos bancos isolados de teste/QA;
não existe conexão real armazenada. A instância visual de QA foi encerrada.

A [coleção oficial da Meta](https://www.postman.com/meta/instagram/folder/6raa77c/instagram-api-with-instagram-login)
confirma a família `instagram_business_basic` / `instagram_business_content_publish`.
As referências oficiais de [Business Login](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/business-login/),
[troca de token](https://developers.facebook.com/docs/instagram-platform/reference/access_token/)
e [renovação](https://developers.facebook.com/docs/instagram-platform/reference/refresh_access_token/)
retornaram 429 durante a primeira implementação. Em 27/10/2026, as referências
públicas foram acessadas pelo navegador e o cliente foi corrigido para os envelopes
`data[]`, a capitalização de tipo de conta e o `user_id` profissional. O cliente está preparado para o contrato
de troca, identidade e renovação, mas esses detalhes ainda precisam ser conferidos
em um teste controlado antes de habilitar a integração em produção. Permissões ausentes na resposta são recusadas; não se presume que
solicitar um escopo signifique recebê-lo. Nenhum endpoint `/me/permissions` foi inventado.

Depois de HTTPS, credenciais locais e protocolo validados, o primeiro teste será
somente conectar e consultar a identidade dos dois perfis. O recorte V7 implementa
Post JPEG imediato e comprovantes para laboratório, com confirmação separada;
o teste real e os resultados ficam registrados no guia do laboratório.
