import {h,icon,pill} from './ui.js';

const searchable=value=>String(value??'').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLocaleLowerCase('pt-BR').trim();

export function filterEditorTargets(targets,selected,{query='',selectedOnly=false}={}){
  const terms=searchable(query).split(/\s+/).filter(Boolean);
  return targets.filter(target=>{
    const text=searchable(`${target.displayName} ${target.username} @${target.username}`);
    return (!selectedOnly||selected.has(target.id))&&terms.every(term=>text.includes(term));
  });
}

// Bulk actions receive exactly the rows visible in the current search/view.
export function updateVisibleTargets(selected,visible,checked){
  let changed=false;
  for(const target of visible){
    if(checked&&!selected.has(target.id)){
      selected.set(target.id,{caption:'',requestApproval:false});changed=true;
    }else if(!checked&&selected.has(target.id)){
      selected.delete(target.id);changed=true;
    }
  }
  return changed;
}

export function targetPickerMarkup(){
  return `<div class="section-title"><h2><span class="section-number">2</span>Destinos</h2><span class="target-count" id="target-count" role="status" aria-live="polite"></span></div>
    <div class="search">${icon('search')}<input id="target-search" placeholder="Buscar curso ou @perfil" aria-label="Buscar destinos" aria-controls="compose-targets"></div>
    <div class="target-toolbar"><div class="target-views" role="group" aria-label="Exibir destinos"><button class="btn text small" type="button" data-target-view="all" aria-pressed="true" aria-controls="compose-targets">Todos</button><button class="btn text small" type="button" data-target-view="selected" aria-pressed="false" aria-controls="compose-targets">Selecionados</button></div><div class="actions"><button class="btn text small" id="select-all" type="button">Selecionar todos</button><button class="btn text small" id="select-none" type="button">Limpar seleção</button></div></div>
    <p class="target-results" id="target-results" role="status" aria-live="polite"></p><div class="targets" id="compose-targets"></div>`;
}

export function editorTargetRows(targets,selected,role,{institutionalApprovalRequired=false,sourceCourseId=null}={}){
  return targets.map(target=>{
    const value=selected.get(target.id);
    return `<div class="target-item${value?' target-selected':''}"><label class="check"><span class="target-left"><input type="checkbox" data-target="${h(target.id)}" ${value?'checked':''}><span><strong>${h(target.displayName)}</strong><span class="subline">@${h(target.username)}</span></span></span>${target.type==='INSTITUTIONAL'&&institutionalApprovalRequired?pill('Aprovação da Direção','blue'):''}</label>${value?`
      <details class="target-caption" ${value.caption?'open':''}><summary>${value.caption?'Legenda personalizada':'Personalizar legenda'}</summary><textarea data-target-caption="${h(target.id)}" placeholder="Deixe em branco para usar a legenda principal" aria-label="Legenda para ${h(target.displayName)}" maxlength="5000">${h(value.caption)}</textarea></details>
      ${target.type==='COURSE'&&role==='MARKETING'?`<label class="check optional"><input type="checkbox" data-optional="${h(target.id)}" ${value.requestApproval?'checked':''}> Solicitar aprovação do coordenador</label>`:role==='COORDINATION'?`<div class="subline optional">${target.type==='COURSE'&&target.courseId!==sourceCourseId?'Outro curso: o Marketing solicitará aprovação ao coordenador deste destino.':'O Marketing receberá a solicitação e preparará o envio.'}</div>`:''}`:''}</div>`;
  }).join('');
}

export function mountTargetPicker(root,{targets,selected,role,onChange,institutionalApprovalRequired=false,sourceCourse=()=>null}){
  const view={query:'',selectedOnly:false};
  const rows=root.querySelector('#compose-targets');
  const search=root.querySelector('#target-search');
  const select=root.querySelector('#select-all'),clear=root.querySelector('#select-none');
  function draw(){
    const visible=filterEditorTargets(targets,selected,view);
    root.querySelector('#target-count').textContent=`${selected.size} ${selected.size===1?'perfil selecionado':'perfis selecionados'}`;
    root.querySelector('#target-results').textContent=view.query.trim()||view.selectedOnly?`${visible.length} ${visible.length===1?'perfil encontrado':'perfis encontrados'}`:'';
    select.textContent=view.query.trim()?'Selecionar resultados':'Selecionar todos';
    select.classList.toggle('hidden',view.selectedOnly);
    clear.textContent=view.query.trim()||view.selectedOnly?'Desmarcar resultados':'Limpar seleção';
    select.disabled=!visible.some(target=>!selected.has(target.id));
    clear.disabled=!visible.some(target=>selected.has(target.id));
    root.querySelectorAll('[data-target-view]').forEach(button=>button.setAttribute('aria-pressed',String((button.dataset.targetView==='selected')===view.selectedOnly)));
    rows.innerHTML=visible.length?editorTargetRows(visible,selected,role,{institutionalApprovalRequired,sourceCourseId:sourceCourse()}):`<div class="target-empty"><strong>${view.selectedOnly?'Nenhum perfil selecionado nesta busca':'Nenhum perfil encontrado'}</strong><p>${view.selectedOnly?'Volte a Todos para escolher os destinos.':'Tente outro nome de curso ou @perfil.'}</p></div>`;
    rows.querySelectorAll('[data-target]').forEach(box=>box.onchange=()=>{
      const id=box.dataset.target;
      updateVisibleTargets(selected,targets.filter(target=>target.id===id),box.checked);
      onChange();draw();
      const replacement=[...rows.querySelectorAll('[data-target]')].find(input=>input.dataset.target===id);
      (replacement||rows.querySelector('[data-target]')||root.querySelector('[data-target-view="all"]')).focus();
    });
    rows.querySelectorAll('[data-target-caption]').forEach(input=>input.oninput=()=>{
      selected.get(input.dataset.targetCaption).caption=input.value;
      input.closest('details').querySelector('summary').textContent=input.value?'Legenda personalizada':'Personalizar legenda';onChange();
    });
    rows.querySelectorAll('[data-optional]').forEach(input=>input.onchange=()=>{
      selected.get(input.dataset.optional).requestApproval=input.checked;onChange();
    });
  }
  search.oninput=()=>{view.query=search.value;draw();};
  root.querySelectorAll('[data-target-view]').forEach(button=>button.onclick=()=>{view.selectedOnly=button.dataset.targetView==='selected';draw();});
  select.onclick=()=>{if(updateVisibleTargets(selected,filterEditorTargets(targets,selected,view),true))onChange();draw();};
  clear.onclick=()=>{if(updateVisibleTargets(selected,filterEditorTargets(targets,selected,view),false))onChange();draw();};
  draw();
  return draw;
}
