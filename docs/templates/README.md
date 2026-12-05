# Preparação dos cadastros e testes

Os CSVs são modelos para preenchimento/conferência; não importam dados nem criam
acessos automaticamente. Não contêm pessoas reais ou senhas. Preferir preenchimento
como texto no editor/planilha institucional, sem fórmulas ou links de ativação.

- `institutional-access.csv`: área = Direção, Marketing ou Coordenação. `pode_publicar`
  = SIM/NÃO, somente aplicável ao Marketing. Identificar cursos pelo nome oficial;
  quando houver vários, separar com `|`. Usuário deve ser pessoal e único.
- `courses-and-profiles.csv`: perfil sem `@`; marcar SIM para o institucional e
  NÃO para cursos. Conferir o responsável e o vínculo. Não incluir senha Instagram.
- `validation-results.csv`: registrar somente cenários efetivamente executados,
  com observação objetiva. Evidências não devem expor dados confidenciais.

A Direção confere a lista e cadastra pela interface, entregando o link de ativação
individual por canal institucional. Coordenador sem vínculo não deve receber
acesso abrangente como solução provisória. Substituições e saídas exigem revogação
do acesso anterior e revisão dos agendamentos sob responsabilidade da pessoa.
