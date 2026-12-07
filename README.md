UniFEF Comunica
Gestão de publicações

Criei o UniFEF Comunica para reunir, em um só lugar, os pedidos de divulgação dos cursos, a revisão do material e o agendamento de publicações no Instagram. A equipe de Marketing consegue acompanhar a mesma publicação em vários perfis sem precisar das senhas dessas contas.

Este é um projeto pessoal e independente. O UniFEF Comunica não é um sistema oficial da Fundação Educacional de Fernandópolis (FEF/UniFEF).

Funcionalidades:
- Solicitações de divulgação. A Coordenação envia o material, indica os perfis em que deseja divulgá-lo e acompanha o andamento do pedido.
- Edição e prévia. O editor permite preparar posts de imagem, carrosséis de fotos, Stories de imagem e Reels. O Marketing pode ordenar as fotos de um carrossel e ajustar a legenda para cada perfil.
- Revisão por curso. Cada coordenação recebe os pedidos encaminhados aos cursos sob sua responsabilidade e registra sua decisão sobre o conteúdo apresentado.
- Agendamento e acompanhamento. O Marketing autorizado pode confirmar um envio imediato ou escolher uma data. A equipe acompanha o resultado por perfil, com acesso ao comprovante de publicação ou aos detalhes da falha.
- Gestão de acessos. A Direção administra usuários, permissões e conexões com o Instagram. Cada pessoa usa um login próprio, o que permite identificar quem preparou, aprovou ou confirmou o envio.
- 
Tecnologias:
Camada	Tecnologias
Interface	HTML, CSS e JavaScript
Backend	Java 17, Spring Boot 4.1.2, Spring MVC e Bean Validation
Persistência	PostgreSQL 17, Spring Data JPA e Flyway
Segurança	Spring Security, sessões no servidor, BCrypt e segundo fator opcional por TOTP
Integração	API do Instagram com autorização via OAuth da Meta
Build e testes	Maven Wrapper, JUnit Jupiter, Spring Boot Test e testes de JavaScript com o executor nativo do Node.js

Arquitetura:
O Spring Boot serve a interface e a API na mesma aplicação. Depois do login, a pessoa acessa a central correspondente ao seu papel. A cada operação, o servidor verifica suas permissões e os cursos aos quais tem acesso.

O PostgreSQL armazena o conteúdo, as decisões de aprovação e o resultado de cada destino. Isso permite, por exemplo, identificar o curso em que um envio falhou mesmo quando os demais perfis já receberam a publicação.

Na demonstração local, os envios aparecem como simulados e geram recibos locais. O envio real depende de uma integração habilitada e de autorização para a conta de destino. [Conexão com o Instagram](docs/instagram-connection.md)

API REST
As principais rotas do fluxo de publicação respeitam as permissões da sessão e o vínculo da pessoa com os cursos.
Método	Rota	Finalidade
GET	/api/publications/targets	Consultar os perfis de destino disponíveis
POST	/api/publications	Criar um rascunho com conteúdo e mídia
GET	/api/publications/{id}	Consultar o conteúdo e a situação de cada destino
POST	/api/publications/destinations/{id}/decision	Aprovar ou rejeitar o conteúdo para um destino
POST	/api/publications/{id}/confirm	Confirmar o envio imediato ou o agendamento
POST	/api/publications/{id}/suspend	Suspender os envios pendentes de uma publicação agendada


Somente integrantes do Marketing com permissão de publicar podem confirmar o envio ou o agendamento, inclusive para o perfil institucional. Na política atual, esse perfil dispensa aprovação da Direção.

O aceite vale para a versão revisada da mídia e da legenda em cada destino. Alterações substanciais exigem nova aprovação quando ela for obrigatória. Antes de executar um agendamento, o sistema confere novamente a versão, as aprovações, a permissão de quem confirmou e a situação da conta.

Uma nova tentativa só é permitida para destinos com falha confirmada que continuam aptos a receber a publicação. Se o Instagram deixar o resultado em aberto, é preciso verificar se o conteúdo foi publicado antes de repetir o envio.
