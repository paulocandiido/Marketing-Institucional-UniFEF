import {h,icon,heading,field} from './ui.js';
import {instagramConnectionStatus} from './meta.js';

const searchable=value=>String(value||'').normalize('NFD').replace(/\p{M}/gu,'').toLowerCase().trim();
export const profileRegistrationAllowed=person=>['MANAGEMENT','MARKETING'].includes(person?.role);
export function profileRegistryForm(person,profile,courses=[]){
  if(profile?person?.role!=='MANAGEMENT':!profileRegistrationAllowed(person))return '';
  return `${!profile?`<div class="field"><label for="type">Tipo do perfil</label><select id="type" name="type"><option value="COURSE">Perfil de curso</option><option value="INSTITUTIONAL">Oficial FEF</option></select></div><div class="field" id="profile-course"><label for="courseId">Curso</label><select id="courseId" name="courseId">${courses.map(c=>`<option value="${h(c.id)}">${h(c.name)}</option>`).join('')}</select></div>`:''}${field('Usuário do perfil, sem @','username','text',profile?.username||'','required pattern="[a-zA-Z0-9._]{1,100}"')}${field('Nome de exibição','displayName','text',profile?.displayName||'','required maxlength="150"')}${profile?`<label class="check"><input type="checkbox" name="active" ${profile.active?'checked':''}> Cadastro ativo</label>`:''}`;
}
export function filterProfiles(rows,query='',type='ALL',courses=[]){
  const term=searchable(query).replace(/^@/,'');
  return rows.filter(p=>(type==='ALL'||p.type===type)&&searchable(`${p.displayName} ${p.username} ${courses.find(c=>c.id===p.courseId)?.name||''}`).includes(term));
}
export function profileInitials(name){
  return String(name||'').split(/[—–]/)[0].split(/\s+/).filter(word=>/^\p{L}/u.test(word)&&!['de','da','do','das','dos','e'].includes(word.toLowerCase()))
    .slice(0,2).map(word=>word[0]).join('').toUpperCase();
}
export function profileRegistryRows(rows,management,courses=[],emptyRegistry=false){
  if(!rows.length)return `<tr><td colspan="${management?3:2}"><div class="profiles-empty">${icon(emptyRegistry?'profiles':'search')}<strong>${emptyRegistry?'Nenhum perfil cadastrado':'Nenhum perfil encontrado'}</strong>${emptyRegistry?'':'<p>Tente outro nome, @ ou filtro.</p>'}</div></td></tr>`;
  return rows.map(p=>{
    const official=p.type==='INSTITUTIONAL',course=courses.find(c=>c.id===p.courseId)?.name;
    return `<tr><td><div class="profile-identity"><span class="avatar square ${official?'official':''}" aria-hidden="true">${official?'FEF':h(profileInitials(p.displayName))}</span>
      <span><strong>${h(p.displayName)}</strong><small>@${h(p.username)}</small>${course&&searchable(course)!==searchable(p.displayName)?`<small>${h(course)}</small>`:''}</span></div></td>
      <td>${instagramConnectionStatus(p.connectionStatus,p.active)}</td>
      ${management?`<td><div class="profile-row-actions"><button class="btn small" data-profile="${h(p.id)}">Gerenciar</button><button class="btn small" data-connection="${h(p.id)}">Conexão</button></div></td>`:''}</tr>`;
  }).join('');
}
export function profileRegistryPage(person,registered,configuration,runtime){
  if(!profileRegistrationAllowed(person))return '';
  const management=person.role==='MANAGEMENT',paginated=registered.first===false||registered.last===false,count=registered.content?.length||0;
  return `<div class="profiles-page${!count&&!paginated?' registry-empty':''}">${heading('Perfis Instagram','',`<button class="btn primary" id="new-profile">${icon('plus')}Cadastrar perfil</button>`)}
    ${count&&!configuration.enabled&&!runtime?.simulationEnabled?`<p class="profiles-environment-note">${icon('profiles')}Conexão indisponível.</p>`:''}
    <section class="panel flush"><div class="profiles-toolbar"><div class="search">${icon('search')}<input id="profile-search" placeholder="Buscar perfil ou curso" aria-label="Buscar perfil ou curso"></div>
      <div class="filters profiles-filters" role="group" aria-label="Tipo de perfil"><button class="filter active" aria-pressed="true" data-profile-type="ALL">Todos</button><button class="filter" aria-pressed="false" data-profile-type="COURSE">Cursos</button><button class="filter" aria-pressed="false" data-profile-type="INSTITUTIONAL">Oficial FEF</button></div></div>
      <div class="profiles-table-scroll"><table class="data-table profiles-table"><thead><tr><th scope="col">Perfil</th><th scope="col">Conexão</th>${management?'<th scope="col"><span class="sr-only">Ações</span></th>':''}</tr></thead><tbody id="profile-rows"></tbody></table></div>
      <div class="table-foot profiles-foot"><span id="profile-count" role="status"></span>${paginated?`<div class="profiles-pagination"><span>Busca nesta página · ${(registered.number||0)+1}</span><button class="btn small" id="profiles-previous" ${registered.first!==false?'disabled':''}>Anterior</button><button class="btn small" id="profiles-next" ${registered.last!==false?'disabled':''}>Próxima</button></div>`:''}</div></section></div>`;
}
