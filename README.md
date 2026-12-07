UniFEF Comunica
Gestão de publicações

Criei o UniFEF Comunica para organizar o trabalho de divulgação nos perfis dos cursos e no perfil institucional no Instagram. Queria que, ao abrir uma publicação, a equipe pudesse ver qual legenda foi aprovada, quais cursos ainda precisam responder e em quais perfis o conteúdo já foi publicado.

Este é um projeto pessoal e independente. O UniFEF Comunica não é um sistema oficial da Fundação Educacional de Fernandópolis (FEF/UniFEF).
Da solicitação à publicação
A aplicação tem três centrais. Cada pessoa entra com seu próprio login e encontra as ações correspondentes ao seu papel.
- Coordenação — Solicita a divulgação de conteúdos, envia imagens e acompanha as publicações dos seus cursos. Também analisa os pedidos que o Marketing encaminha para esses perfis.
- Marketing — Prepara posts, carrosséis, stories e reels. A equipe pode ajustar a legenda de cada perfil, revisar a prévia e encaminhar o material para aprovação. Quem tem permissão para publicar também pode agendar ou confirmar o envio.
- Direção — Gerencia os acessos da equipe, define quem pode publicar, administra as conexões com o Instagram e consulta o registro das atividades.
Por exemplo, se a Coordenação de Enfermagem pedir que um evento também seja divulgado no perfil de outro curso, o Marketing encaminha o material à coordenação daquele curso. O aceite vale para a mídia e a legenda revisadas. Já os pedidos para o próprio curso ou para o perfil institucional seguem diretamente para o Marketing, que fica responsável pelo envio. [Regras de aprovação](docs/publication-approvals.md)
Tecnologias
Desenvolvi o backend em Java 17 com Spring Boot. A aplicação usa Spring Security para controlar o acesso, Spring Data JPA para trabalhar com os dados no PostgreSQL e Flyway para versionar as alterações no banco. A interface foi escrita em HTML, CSS e JavaScript e é servida pelo próprio Spring Boot.

A integração com o Instagram usa OAuth. Assim, a equipe pode trabalhar com os perfis autorizados sem precisar das senhas dessas contas. Na [demonstração local](docs/local-workspace.md#abrir-no-windows), os envios são simulados e todo o fluxo pode ser explorado sem conectar um perfil real.
