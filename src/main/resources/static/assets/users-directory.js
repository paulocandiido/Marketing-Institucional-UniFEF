import {h,icon,initials,pill,heading,userAssignment} from './ui.js';

export const directoryView=value=>value==='TECHNICAL'?'TECHNICAL':'TEAM';
export const userDirectoryQuery=value=>`/users?size=100&directory=${directoryView(value)}`;
export function userDirectoryPage(person,rows,courses=[],view='TEAM'){
  if(person?.role!=='MANAGEMENT')return '';
  const technical=directoryView(view)==='TECHNICAL';
  return heading('Usuários e permissões','',`<button class="btn primary" id="new-user">${icon('plus')}Novo usuário</button>`)+
    `<section class="panel flush"><div class="toolbar"><div class="search">${icon('search')}<input id="user-search" placeholder="Buscar por nome ou usuário" aria-label="Buscar usuários"></div>
    <div class="user-directory-choice"><select id="user-directory" aria-label="Contas exibidas"><option value="TEAM" ${technical?'':'selected'}>Equipe</option><option value="TECHNICAL" ${technical?'selected':''}>Contas técnicas</option></select></div></div>
    <table class="data-table users-table"><thead><tr><th scope="col">Pessoa</th><th scope="col">Área e atuação</th><th scope="col">Acesso</th><th scope="col"><span class="sr-only">Ações</span></th></tr></thead><tbody>${rows.length?rows.map(u=>
      `<tr data-search="${h((u.name+' '+u.username).toLowerCase())}"><td><div class="primary-cell"><span class="avatar">${h(initials(u.name))}</span><span><strong>${h(u.name)}</strong><small>${h(u.username)}</small></span></div></td>
      <td>${userAssignment(u,courses)}</td><td>${pill(!u.active?'Acesso revogado':u.activationPending?'Aguardando ativação':'Ativo',!u.active?'red':u.activationPending?'orange':'green')}</td><td><button class="btn small" data-user="${h(u.id)}">Gerenciar</button></td></tr>`).join(''):
      `<tr><td colspan="4"><div class="profiles-empty"><strong>${technical?'Nenhuma conta técnica':'Nenhum usuário cadastrado'}</strong></div></td></tr>`}</tbody></table></section>`;
}
