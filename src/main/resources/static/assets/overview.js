import {h,icon,heading,formatName,pubStatus,date} from './ui.js';

export function overviewPage(person,page,settings={}){
  if(!['MARKETING','MANAGEMENT'].includes(person?.role))return '';
  const marketing=person.role==='MARKETING',review=!marketing&&settings.institutionalApprovalRequired===true,rows=page.content||[];
  const firstName=String(person.name||'').trim().split(/\s+/)[0];
  const visible=review?rows.filter(p=>(p.destinations||[]).some(d=>d.canApprove)):rows;
  const scheduled=rows.flatMap(p=>(p.destinations||[])
    .filter(d=>d.status==='SCHEDULED'&&d.scheduledAt&&Number.isFinite(Date.parse(d.scheduledAt)))
    .map(d=>({publication:p,destination:d})))
    .sort((a,b)=>Date.parse(a.destination.scheduledAt)-Date.parse(b.destination.scheduledAt)).slice(0,3);
  const link=p=>`#/${review?'approvals':'publications'}/${encodeURIComponent(p.id)}`;
  const primary=marketing?`<a class="btn primary" href="#/publications/new">${icon('plus')}Nova publicação</a>`
    :review?`<a class="btn primary" href="#/approvals">${icon('approval')}Ver aprovações</a>`:`<a class="btn primary" href="#/publications">${icon('posts')}Ver publicações</a>`;
  if(!review&&!page.hasNext&&!rows.length){
    const shortcuts=marketing?[['profiles','profiles','Perfis Instagram']]:[['users','users','Equipe'],['courses','course','Cursos'],['profiles','profiles','Perfis Instagram']];
    return `<div class="overview-page">${heading(`Olá, ${firstName}.`,'',marketing?primary:'')}
      <section class="panel overview-start"><span class="empty-icon" aria-hidden="true">${icon('posts')}</span>
      <h2>Nenhuma publicação ainda</h2><nav class="overview-start-links" aria-label="Acesso rápido">${shortcuts.map(([path,glyph,label])=>`<a href="#/${path}">${icon(glyph)}<span>${label}</span>${icon('arrow')}</a>`).join('')}</nav></section></div>`;
  }
  const contents=visible.slice(0,5).map(p=>{
    const handles=[...new Set((p.destinations||[]).map(d=>'@'+d.username))].join(' · ');
    return `<a class="overview-publication" href="${h(link(p))}" aria-label="Abrir ${h(p.title)}">
      <span class="overview-content-icon" aria-hidden="true">${icon(p.format==='STORY'||p.format==='REEL'?'story':'posts')}</span>
      <span class="overview-publication-copy"><strong>${h(p.title)}</strong><small title="${h(handles)}">${h(formatName(p.format))}${handles?' · '+h(handles):''}</small></span>
      <span class="overview-row-status">${pubStatus(p)}</span><span class="overview-row-arrow" aria-hidden="true">${icon('arrow')}</span></a>`;
  }).join('');
  const emptyTitle=!review?(marketing?'Nenhuma publicação':'Nenhuma publicação nesta seleção'):page.hasNext?'Veja os pedidos de aprovação':'Nenhuma aprovação pendente';
  const emptyText=review&&page.hasNext?'Abra a lista de aprovações para consultar os outros pedidos.':'';
  const agenda=scheduled.length?scheduled.map(({publication:p,destination:d})=>
    `<a class="overview-schedule" href="#/publications/${h(encodeURIComponent(p.id))}">
      <time datetime="${h(d.scheduledAt)}">${icon('clock')}${h(date(d.scheduledAt))}</time><strong>${h(p.title)}</strong>
      <span>@${h(d.username)}</span><small>${d.executionMode==='SIMULATION'?'Simulação agendada':'Envio agendado'}</small></a>`).join(''):
    `<div class="overview-agenda-empty"><span class="overview-agenda-icon" aria-hidden="true">${icon('clock')}</span>
      <strong>${page.hasNext?'Sem agendamentos entre as mais recentes':'Nenhum envio agendado'}</strong></div>`;
  return `<div class="overview-page">${heading(`Olá, ${firstName}.`,'',primary)}
    <div class="overview-workspace"><section class="panel overview-publications"><div class="overview-panel-heading"><h2>${review?'Para aprovar':'Publicações recentes'}</h2>
      <a href="#/${review?'approvals':'publications'}">${review?'Ver pedidos':'Ver todas'} ${icon('arrow')}</a></div>
      ${contents||`<div class="overview-content-empty"><span aria-hidden="true">${icon(marketing?'posts':'check')}</span><h3>${h(emptyTitle)}</h3>${emptyText?`<p>${h(emptyText)}</p>`:''}</div>`}
      </section>
      <aside class="panel overview-agenda"><div class="overview-panel-heading"><h2>Envios agendados</h2></div>${agenda}</aside></div></div>`;
}
