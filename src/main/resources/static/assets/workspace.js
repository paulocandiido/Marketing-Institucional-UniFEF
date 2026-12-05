import {toast,h,heading,icon,date,formatName,status,empty,mediaThumbnail,modal,preview,bindVideoMetadata} from './ui.js';
import {publicationDelivery,publicationNextStep} from './publication-controls.js';

export function workspaceQuery(view,state={}){
  const query=new URLSearchParams({view,page:String(state.page||0),size:'20'});
  for(const key of ['q','profile','person','status','format','from','to'])if(state[key])query.set(key,state[key]);
  return '/workspace/publications?'+query;
}
export function workspaceLinks(person,active='all'){
  if(person.role==='COORDINATION')return '';
  return `<nav class="workspace-links" aria-label="Consultas de publicações">${[
    ['all','publications','Publicações'],['agenda','publications/agenda','Agenda'],
    ['library','publications/library','Biblioteca'],['report','publications/report','Relatório']
  ].map(([key,path,label])=>`<a href="#/${path}"${key===active?' aria-current="page"':''}>${label}</a>`).join('')}</nav>`;
}
export function workspaceEmpty(kind,person,state={}){
  const filtered=state.page>0||['q','profile','person','status','format','from','to'].some(key=>!!state[key]);
  if(filtered)return empty('Nenhum resultado','Ajuste os filtros.','','search');
  const titles={all:'Nenhuma publicação ainda',requests:'Nenhuma solicitação',approvals:'Nenhum pedido para aprovar',published:'Nenhuma publicação do curso',agenda:'Nenhum envio agendado',report:'Nenhum envio concluído'};
  return empty(titles[kind]||'Nenhum conteúdo','', '',kind==='agenda'?'clock':kind==='approvals'?'approval':'posts');
}
export function workspaceModule(ctx){
  const states=new Map();let generation=0;
  function cleanup(){generation++;}
  async function list(kind='all'){
    const person=ctx.me(),request=++generation,state=states.get(kind)||{page:0};states.set(kind,state);
    const page=await ctx.api(workspaceQuery(kind,state));
    if(request!==generation||ctx.me()?.id!==person.id)return;
    const title={all:'Publicações',requests:'Minhas solicitações',approvals:'Para aprovar',published:'Publicados do curso',agenda:'Agenda de publicações',report:'Relatório de envios'}[kind];
    const report=kind==='report',agenda=kind==='agenda',base=kind==='published'?'published':'publications';
    const receiving=kind==='all'&&person.role==='MARKETING'?'<a class="btn" href="#/receive">Receber do celular</a>':'';
    const filtered=state.page>0||['q','profile','person','status','format','from','to'].some(key=>!!state[key]);
    const collapsedFilters=!page.content.length&&!filtered;
    const create=receiving+(['all','requests'].includes(kind)&&person.role!=='MANAGEMENT'?`<a class="btn primary" href="#/publications/new">${icon('plus')}${person.role==='COORDINATION'?'Nova solicitação':'Nova publicação'}</a>`:'');
    ctx.setContent(heading(title,agenda?'Horários de Brasília.':'',create)+workspaceLinks(person,kind)+
      ` ${collapsedFilters?'<details class="empty-filters"><summary>Filtros</summary>':''}<section class="panel"><form id="workspace-filters" class="workspace-filters"><div class="field"><label for="workspace-q">Buscar conteúdo ou responsável</label><input id="workspace-q" name="q" maxlength="200" value="${h(state.q||'')}"></div>
      <div class="field"><label for="workspace-profile">Curso ou @perfil</label><input id="workspace-profile" name="profile" maxlength="200" value="${h(state.profile||'')}"></div>
      <div class="field"><label for="workspace-status">Situação</label><select id="workspace-status" name="status">${[['','Todas'],['DRAFT','Rascunho'],['REQUESTED','No Marketing'],['PENDING_APPROVAL','Aguardando aprovação'],['READY','Liberado'],['SCHEDULED','Agendado'],['SUSPENDED','Suspenso'],['FAILED','Com problemas'],['PUBLISHED','Publicado no Instagram'],['SIMULATED','Simulação concluída']].map(([v,l])=>`<option value="${v}" ${state.status===v?'selected':''}>${l}</option>`).join('')}</select></div>
      <details class="workspace-more" ${state.from||state.to||state.format?'open':''}><summary>Período e formato</summary><div class="form-grid">${['from','to'].map((key,i)=>`<div class="field"><label for="workspace-${key}">${i?'Até':'De'}</label><input id="workspace-${key}" type="date" name="${key}" value="${h(state[key]||'')}"></div>`).join('')}<div class="field"><label for="workspace-format">Formato</label><select id="workspace-format" name="format">${[['','Todos'],['POST','Post'],['CAROUSEL','Carrossel'],['STORY','Story'],['REEL','Reels']].map(([v,l])=>`<option value="${v}" ${state.format===v?'selected':''}>${l}</option>`).join('')}</select></div></div></details>
      <div class="actions"><button class="btn primary" type="submit">Filtrar</button><button class="btn" type="button" id="workspace-clear">Limpar</button></div></form></section>${collapsedFilters?'</details>':''}
      <section class="panel flush" id="workspace-results">${page.content.length?`<div class="table-scroll"><table class="data-table workspace-table" role="table"><caption class="sr-only">${h(title)}</caption><thead role="rowgroup"><tr role="row"><th scope="col" role="columnheader">Conteúdo</th><th scope="col" role="columnheader">${agenda?'Horário agendado':'Situação'}</th><th scope="col" role="columnheader">Perfil e envio</th><th scope="col" role="columnheader"><span class="sr-only">Ações</span></th></tr></thead><tbody role="rowgroup">${page.content.map(p=>`<tr role="row"><td role="cell"><strong class="workspace-title">${h(p.title)}</strong><small class="subline">${h(formatName(p.format))} · Criado por ${h(p.creatorName)}</small></td><td role="cell"><span class="mobile-cell-label" aria-hidden="true">${agenda?'Horário agendado':'Situação'}</span><div class="workspace-state-list">${agenda?p.destinations.map(d=>`<div>${date(d.scheduledAt)} ${status(d.status)}</div>`).join(''):p.destinations.map(d=>status(d.status)).join(' ')}</div>${!report&&!agenda?`<small class="publication-next-step">${h(publicationNextStep(p,person))}</small>`:''}</td><td role="cell"><span class="mobile-cell-label" aria-hidden="true">Perfil e envio</span>${publicationDelivery(p,{includePending:!report})}</td><td role="cell"><a class="btn small" href="#/${base}/${p.id}" aria-label="Abrir ${h(p.title)}">Abrir ${icon('arrow')}</a></td></tr>`).join('')}</tbody></table></div>`:workspaceEmpty(kind,person,state)}${page.content.length||state.page?`<div class="table-foot"><span>Página ${page.page+1}</span><div class="actions"><button class="btn small" id="workspace-prev" ${!page.page?'disabled':''}>Anterior</button><button class="btn small" id="workspace-next" ${!page.hasNext?'disabled':''}>Próxima</button></div></div>`:''}</section>`);
    document.querySelectorAll('#workspace-results a').forEach(link=>link.addEventListener('click',()=>{state.scroll=window.scrollY;}));requestAnimationFrame(()=>{if(request===generation)window.scrollTo({top:state.scroll||0,behavior:'instant'});});
    document.querySelector('#workspace-filters').onsubmit=e=>{e.preventDefault();Object.assign(state,Object.fromEntries(new FormData(e.target)),{page:0,scroll:0});list(kind).catch(error=>toast(error.message));};
    document.querySelector('#workspace-clear').onclick=()=>{states.set(kind,{page:0});list(kind).catch(error=>toast(error.message));};
    document.querySelector('#workspace-prev')?.addEventListener('click',()=>{state.page--;state.scroll=0;list(kind).catch(error=>toast(error.message));});document.querySelector('#workspace-next')?.addEventListener('click',()=>{state.page++;state.scroll=0;list(kind).catch(error=>toast(error.message));});
  }
  async function library(pick=null,search='',page=0){
    const person=ctx.me(),request=++generation;const result=await ctx.api('/workspace/media?'+new URLSearchParams({q:search,page:String(page),size:'12'}));
    if(request!==generation||ctx.me()?.id!==person.id)return;
    const body=`<div id="library-search" class="actions"><label class="sr-only" for="library-q">Buscar mídias</label><input id="library-q" maxlength="200" value="${h(search)}" placeholder="Buscar pelo conteúdo ou autor"><button class="btn" type="button" id="library-search-submit">Buscar</button></div><div class="library-grid">${result.content.map(m=>`<div class="library-item">${mediaThumbnail(m)}<strong>${h(m.title)}</strong><small>${h(m.contentType==='video/mp4'?'Vídeo':'Imagem '+(m.position+1))}</small><button class="btn small" type="button" data-library-pick="${m.id}">${pick?'Usar mídia':'Pré-visualizar'}</button></div>`).join('')}</div>${result.content.length?'':empty('Nenhuma mídia encontrada','Salve um rascunho com arquivos ou ajuste a busca.')}<div class="actions space-top"><button class="btn" type="button" id="library-prev" ${page===0?'disabled':''}>Anterior</button><button class="btn" type="button" id="library-next" ${!result.hasNext?'disabled':''}>Próxima</button></div>`;
    let root;
    if(pick){root=modal('Biblioteca de mídias',body,null);}else{ctx.setContent(heading('Biblioteca de mídias','')+workspaceLinks(person,'library')+`<section class="panel">${body}</section>`);root=document.querySelector('#content');}
    const searchMedia=()=>library(pick,root.querySelector('#library-q').value,0).catch(error=>toast(error.message));root.querySelector('#library-search-submit').onclick=searchMedia;root.querySelector('#library-q').onkeydown=event=>{if(event.key==='Enter'){event.preventDefault();searchMedia();}};
    root.querySelector('#library-prev').onclick=()=>library(pick,search,page-1);root.querySelector('#library-next').onclick=()=>library(pick,search,page+1);
    root.querySelectorAll('[data-library-pick]').forEach(b=>b.onclick=()=>{const media=result.content.find(m=>m.id===b.dataset.libraryPick);if(pick){pick(media);root.close();}else{const dialog=modal('Prévia da mídia',preview({format:media.contentType==='video/mp4'?'REEL':'POST',media:[media],caption:'',destinations:[]}));bindVideoMetadata(dialog);}});
  }
  return {list,library,cleanup,reset:()=>{states.clear();cleanup();}};
}
