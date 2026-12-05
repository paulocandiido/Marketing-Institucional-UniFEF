import {h,date,heading,empty,icon,initials} from './ui.js';

export function auditDefaultDates(now=new Date()){
  const parts=new Intl.DateTimeFormat('en-CA',{year:'numeric',month:'2-digit',day:'2-digit',timeZone:'America/Sao_Paulo'}).formatToParts(now);
  const value=type=>parts.find(part=>part.type===type).value;
  const to=`${value('year')}-${value('month')}-${value('day')}`;
  const start=new Date(`${to}T12:00:00Z`);start.setUTCDate(start.getUTCDate()-29);
  return {from:start.toISOString().slice(0,10),to};
}
export function auditQuery(filters,page=0){
  const params=new URLSearchParams({from:filters.from,to:filters.to,category:filters.category||'ALL',directory:'TEAM',page:String(page),size:'20'});
  if(filters.actorId)params.set('actorId',filters.actorId);
  return '/audit?'+params;
}
export async function auditPeople(api,current=()=>true){
  const people=new Map();
  for(let page=0;;page++){
    const result=await api(`/users?page=${page}&size=100&sort=name,asc&sort=id,asc&directory=TEAM`);
    if(!current())return null;
    for(const person of result.content)people.set(person.id,{id:person.id,name:person.name,username:person.username,active:person.active});
    if(result.last!==false)break;
    if(!result.content.length)throw new Error('Não foi possível carregar todas as pessoas.');
  }
  return [...people.values()].sort((a,b)=>(a.name||'').localeCompare(b.name||'','pt-BR',{sensitivity:'base'})||(a.username||'').localeCompare(b.username||'','pt-BR'));
}
export function auditPersonOptions(people,selected=''){
  const options=[['','Todas as pessoas'],...people.map(person=>[person.id,`${person.name}${person.username?` (${person.username})`:''}${person.active===false?' — acesso revogado':''}`])];
  if(selected&&!people.some(person=>person.id===selected))options.push([selected,'Pessoa selecionada indisponível']);
  return options.map(([id,label])=>`<option value="${h(id)}" ${id===selected?'selected':''}>${h(label)}</option>`).join('');
}
export function auditPeriodDates(period,now=new Date()){
  const range=auditDefaultDates(now);
  if(period==='TODAY')return {from:range.to,to:range.to};
  if(period==='WEEK'){
    const start=new Date(`${range.to}T12:00:00Z`);start.setUTCDate(start.getUTCDate()-6);
    return {from:start.toISOString().slice(0,10),to:range.to};
  }
  return range;
}
export function auditRows(entries,now=new Date()){
  const today=auditPeriodDates('TODAY',now).to;
  const dayFormat=new Intl.DateTimeFormat('en-CA',{year:'numeric',month:'2-digit',day:'2-digit',timeZone:'America/Sao_Paulo'});
  const displayDay=new Intl.DateTimeFormat('pt-BR',{dateStyle:'short',timeZone:'America/Sao_Paulo'});
  const displayTime=new Intl.DateTimeFormat('pt-BR',{hour:'2-digit',minute:'2-digit',timeZone:'America/Sao_Paulo'});
  let previousDay='';
  return entries.map(entry=>{
    const timestamp=new Date(entry.createdAt),day=dayFormat.format(timestamp);
    const group=day===previousDay?'':`<tr class="audit-day"><td colspan="3"><h2>${day===today?'Hoje · ':''}${h(displayDay.format(timestamp))}</h2></td></tr>`;
    previousDay=day;
    const reference=entry.resourceLabel||'';
    const redundantAccess=/^Acesso (?:à|ao) (?:UniFEF Comunica|Central UNIFEF|MKOperation)$/.test(reference);
    return group+`<tr class="audit-event"><td class="audit-time"><time datetime="${h(entry.createdAt)}" title="${h(date(entry.createdAt))}">${h(displayTime.format(timestamp))}</time></td><td class="audit-description"><strong>${h(entry.actionLabel)}</strong>${!redundantAccess&&reference?`<span>${h(reference)}</span>`:''}</td><td class="audit-person"><span class="audit-avatar" aria-hidden="true">${h(initials(entry.actorName))}</span><span><span class="sr-only">Responsável: </span>${h(entry.actorName)}</span></td></tr>`;
  }).join('');
}
export function auditModule(ctx){
  let generation=0,page=0,period='MONTH',people=null,filters={...auditDefaultDates(),category:'ALL',actorId:''};
  function cleanup(){generation++;people=null;}
  async function render(){
    if(ctx.me()?.role!=='MANAGEMENT'){
      ctx.setContent(empty('Consulta exclusiva da Direção','Use sua central para continuar.','','shield'));return;
    }
    const request=++generation;
    const current=()=>request===generation&&ctx.me()?.role==='MANAGEMENT'&&ctx.active();
    const custom=period==='CUSTOM';
    const options=(values,selected)=>values.map(([value,label])=>`<option value="${value}" ${selected===value?'selected':''}>${label}</option>`).join('');
    const personControl=`<div class="field audit-person-filter"><label for="audit-person">Pessoa</label><select id="audit-person" name="actorId" title="Filtrar por quem realizou a ação" ${people?'':'disabled'}>${people?auditPersonOptions(people,filters.actorId):'<option>Carregando pessoas…</option>'}</select><p class="form-error" id="audit-person-error" role="status" hidden></p></div>`;
    const controls=`<form id="audit-filters" class="audit-filters">
      <div class="field"><label for="audit-period">Período</label><select id="audit-period" name="period">${options([['TODAY','Hoje'],['WEEK','Últimos 7 dias'],['MONTH','Últimos 30 dias'],['CUSTOM','Personalizado']],period)}</select></div>
      <div class="field"><label for="audit-category">Mostrar</label><select id="audit-category" name="category">${options([['ALL','Todas as atividades'],['ACCESS','Acessos e usuários'],['PUBLICATION','Publicações'],['INSTAGRAM','Perfis Instagram'],['COURSE','Cursos']],filters.category)}</select></div>
      ${personControl}
      <div class="audit-custom" ${custom?'':'hidden'}>
        <div class="field"><label for="audit-from">De</label><input id="audit-from" name="from" type="date" value="${h(filters.from)}" required ${custom?'':'disabled'}></div>
        <div class="field"><label for="audit-to">Até</label><input id="audit-to" name="to" type="date" value="${h(filters.to)}" required ${custom?'':'disabled'}></div>
        <button type="submit" class="btn">Aplicar</button>
      </div></form>`;
    ctx.setContent(heading('Atividade','',`<button type="button" class="btn" id="audit-refresh">${icon('refresh')}Atualizar</button>`)+controls+'<div id="audit-results" aria-live="polite" aria-busy="true"><p class="muted">Carregando atividades…</p></div>');
    const form=document.querySelector('#audit-filters');
    const applyFilters=()=>{
      const values=Object.fromEntries(new FormData(form));
      filters={...(period==='CUSTOM'?{from:values.from,to:values.to}:auditPeriodDates(period)),category:values.category,actorId:values.actorId??filters.actorId};
      page=0;void render();
    };
    form.onsubmit=event=>{event.preventDefault();applyFilters();};
    form.onchange=event=>{
      if(event.target.name==='period'){
        period=event.target.value;page=0;
        if(period!=='CUSTOM')filters={...filters,...auditPeriodDates(period)};
        void render();
      }else if(['category','actorId'].includes(event.target.name)&&form.reportValidity())applyFilters();
    };
    document.querySelector('#audit-refresh').onclick=()=>{people=null;void render();};
    try{
      const [activityResult,peopleResult]=await Promise.allSettled([ctx.api(auditQuery(filters,page)),people?Promise.resolve(people):auditPeople(ctx.api,current)]);
      if(!current())return;
      const personSelect=document.querySelector('#audit-person');
      if(peopleResult.status==='fulfilled')people=peopleResult.value;
      else{const message=document.querySelector('#audit-person-error');message.hidden=false;message.textContent='Não foi possível carregar as pessoas. Use Atualizar para tentar novamente.';}
      personSelect.innerHTML=auditPersonOptions(people||[],filters.actorId);personSelect.disabled=false;
      if(activityResult.status==='rejected')throw activityResult.reason;
      const result=activityResult.value;
      const output=document.querySelector('#audit-results');output.setAttribute('aria-busy','false');
      output.innerHTML=result.content.length?`<section class="panel flush audit-panel"><div class="audit-list-heading"><span>Horários de Brasília</span></div><table class="data-table audit-table"><caption class="sr-only">Atividades da equipe no período selecionado, agrupadas por dia</caption><thead><tr><th scope="col">Horário</th><th scope="col">Atividade</th><th scope="col">Quem fez</th></tr></thead><tbody>${auditRows(result.content)}</tbody></table><div class="table-foot"><span class="muted">Página ${page+1}</span><div class="actions"><button class="btn small" id="audit-previous" ${page===0?'disabled':''}>Anterior</button><button class="btn small" id="audit-next" ${!result.hasNext?'disabled':''}>Próxima</button></div></div></section>`:empty('Nenhuma atividade com estes filtros','Experimente outra pessoa, período ou tipo de atividade.','','clock');
      if(!result.content.length&&page>0){output.innerHTML+=`<button class="btn" id="audit-previous">Voltar à página anterior</button>`;}
      document.querySelector('#audit-previous')?.addEventListener('click',()=>{page=Math.max(0,page-1);void render();});
      document.querySelector('#audit-next')?.addEventListener('click',()=>{page++;void render();});
    }catch(error){
      if(!current())return;
      const output=document.querySelector('#audit-results');output.setAttribute('aria-busy','false');
      output.innerHTML=`<p class="form-error" role="alert">${h(error.message)}</p>`;
    }
  }
  return {render,cleanup};
}
