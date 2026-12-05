import {h,icon,date,field,preview,formatName} from './ui.js';

export const publicationEditorMode=format=>['STORY','REEL'].includes(format)?format:'FEED';
export const publicationEditorFormat=(mode,mediaCount)=>mode==='FEED'?(mediaCount>1?'CAROUSEL':'POST'):mode;
const videoTypes={mp4:'video/mp4',mov:'video/quicktime',m4v:'video/x-m4v',avi:'video/x-msvideo',mkv:'video/x-matroska',webm:'video/webm',wmv:'video/x-ms-wmv'};
export const publicationVideoAccept=['video/*',...Object.values(videoTypes),...Object.keys(videoTypes).map(extension=>'.'+extension)].join(',');
export const publicationVideoType=file=>videoTypes[String(file?.name||'').split('.').pop().toLowerCase()]||(typeof file?.type==='string'&&file.type.startsWith('video/')?file.type:null);
export function publicationUploadError(format,file){
  const video=format==='REEL';
  if(!file||!Number.isSafeInteger(file.size)||file.size<=0||(video
    ? !publicationVideoType(file)||file.size>1_000_000_000
    : !['image/png','image/jpeg'].includes(file.type)||file.size>8*1024*1024)){
    return video?'Escolha MP4, MOV, M4V, AVI, MKV, WebM ou WMV de até 1 GB.':'Escolha PNG ou JPEG de até 8 MB.';
  }
  return null;
}

export function publicationNextStep(publication,person){
  const destinations=publication.destinations||[],has=status=>destinations.some(d=>d.status===status);
  if(destinations.length&&destinations.every(d=>['PUBLISHED','SIMULATED'].includes(d.status)))return '';
  if(has('UNKNOWN'))return 'Verificar resultado antes de reenviar';
  if(has('FAILED'))return 'Consultar problemas do envio';
  if(destinations.some(d=>d.canApprove))return 'Revisar pedido de aprovação';
  if(has('SENDING'))return 'Acompanhar envio em andamento';
  if(destinations.some(d=>d.approval==='REJECTED'))return publication.canEdit?'Revisar conteúdo reprovado':'Consultar motivo da reprovação';
  if(publication.canSubmit&&destinations.some(d=>['DRAFT','REQUESTED'].includes(d.status)&&(person?.role==='COORDINATION'||publication.originRole==='COORDINATION'||d.requiredApprover!=='NONE'))){
    return person?.role==='COORDINATION'?'Enviar ao Marketing':publication.originRole==='COORDINATION'?'Encaminhar solicitação':'Solicitar aprovações dos destinos';
  }
  if(destinations.length&&destinations.every(d=>d.status==='SUSPENDED'))return 'Revisar suspensão';
  const modes=publicationModes(publication),eligible=publicationCandidates(publication);
  if(modes.length&&eligible.length){
    const partial=eligible.length<destinations.length;
    return modes.includes('REAL')?(partial?'Conferir destinos liberados':'Conferir e publicar'):
      (partial?'Simular destinos liberados':'Conferir e simular');
  }
  if(has('PENDING_APPROVAL')){
    const approvers=new Set(destinations.filter(d=>d.status==='PENDING_APPROVAL').map(d=>d.requiredApprover));
    return approvers.size===1&&approvers.has('MANAGEMENT')?'Aguardar aprovação da Direção':
      approvers.size===1&&approvers.has('COORDINATION')?'Aguardar aprovação da Coordenação':'Aguardar aprovações dos destinos';
  }
  if(has('SCHEDULED'))return 'Aguardar horário agendado';
  if(has('REQUESTED'))return 'Aguardar encaminhamento do Marketing';
  if(eligible.length){
    if(person?.role==='COORDINATION'||person?.role==='MARKETING'&&!person.canPublish)return 'Aguardar Marketing habilitado para enviar';
    return person?.role==='MANAGEMENT'?'Aguardar envio do Marketing':'Envio indisponível neste ambiente';
  }
  return publication.canEdit?'Completar rascunho':'Consultar conteúdo';
}

export function publicationDelivery(publication,{includePending=false}={}){
  return (publication.destinations||[]).map(destination=>{
    const simulated=destination.status==='SIMULATED'&&destination.executionMode==='SIMULATION'&&!!destination.simulationId;
    const real=destination.status==='PUBLISHED'&&destination.executionMode==='REAL'&&!!destination.metaMediaId;
    if(!simulated&&!real)return includePending?`<div class="publication-delivery"><strong>@${h(destination.username)}</strong></div>`:'';
    const responsible=destination.publisherName?`${real?'Publicado':'Simulado'} por ${destination.publisherName}`:'Responsável não registrado';
    const timestamp=destination.completedAt&&Number.isFinite(Date.parse(destination.completedAt))?` · ${date(destination.completedAt)}`:'';
    return `<div class="publication-delivery"><strong>@${h(destination.username)}</strong><small>${h(responsible)}${h(timestamp)}</small></div>`;
  }).join('');
}

export function publicationModes(publication,{schedule=false}={}){
  if(!publication.canPublish)return[];
  const modes=[];
  if(publication.simulationEnabled===true)modes.push('SIMULATION');
  const count=publication.media?.length||0;
  const formatAllowed=publication.format==='POST'&&count===1
    ||publication.realStoryEnabled===true&&publication.format==='STORY'&&count===1
    ||publication.realCarouselEnabled===true&&publication.format==='CAROUSEL'&&count>=2&&count<=10
    ||publication.realReelEnabled===true&&publication.format==='REEL'&&count===1;
  if(publication.realPublishingEnabled===true&&formatAllowed&&(!schedule||publication.realSchedulingEnabled===true))modes.push('REAL');
  return modes;
}

export function publicationCandidates(publication,{mode='SIMULATION',retry=false}={}){
  return publication.destinations.filter(destination=>{
    if(publication.originRole==='COORDINATION'&&destination.status==='DRAFT')return false;
    if(retry)return destination.status==='FAILED'&&(destination.executionMode||'SIMULATION')===mode;
    return ['READY','DRAFT','SUSPENDED'].includes(destination.status)
      &&['NOT_REQUIRED','APPROVED'].includes(destination.approval);
  });
}

export function publicationConfirmation(publication,{mode='SIMULATION',schedule=false,retry=false}={}){
  if(!publicationModes(publication,{schedule}).includes(mode))throw Error('Este modo de envio não está disponível para o conteúdo neste ambiente.');
  const chosen=publicationCandidates(publication,{mode,retry});
  if(!chosen.length)throw Error('Nenhum destino elegível para este modo de envio.');
  const real=mode==='REAL',duplicates=chosen.some(destination=>destination.duplicate);
  return {
    chosen,mode,
    title:real?(schedule?'Agendar no Instagram':'Publicar no Instagram'):schedule?'Agendar simulação':retry?'Repetir somente as falhas':'Confirmar envio simulado',
    submitLabel:real?(schedule?'Agendar':'Publicar'):schedule?'Confirmar agendamento':'Confirmar simulação',
    body:`${real?'':'<p class="muted">Simulação local, sem envio ao Instagram.</p>'}
      <p class="subline">${h(formatName(publication.format))} · Versão ${publication.revision} · ${chosen.map(destination=>'@'+h(destination.username)).join(' · ')}</p>
      <div class="confirmation-review"><details open><summary>Conferir mídia e legenda de cada perfil</summary><div id="confirmation-preview">${publication.media?.length?preview({...publication,destinations:[chosen[0]]},0,0):'<p>Sem mídia disponível.</p>'}</div>${(publication.media||[]).length>1?`<div class="media-strip">${publication.media.map((m,i)=>`<figure><img class="table-thumb" src="${h(m.url)}" alt="Imagem ${i+1} na ordem de envio"><figcaption>${i+1}</figcaption></figure>`).join('')}</div>`:''}${chosen.map(d=>`<div class="review-comment"><strong>@${h(d.username)}</strong><p class="caption-text">${h(d.caption??publication.caption??'Sem legenda.')}</p><small>${d.requiredApprover==='NONE'?'Sem aprovação obrigatória':d.requiredApprover==='MANAGEMENT'?'Aprovação da Direção':'Aprovação da Coordenação'} · ${h({NOT_REQUIRED:'Dispensada',APPROVED:'Aprovada',PENDING:'Pendente',REJECTED:'Reprovada'}[d.approval]||'A conferir')}</small></div>`).join('')}</details></div>
      ${real&&publication.format==='STORY'?'<p class="muted">O texto de revisão não acompanha o Story.</p>':''}
      ${schedule?field('Data e horário (horário do dispositivo)','scheduledAt','datetime-local','','required'):''}
      ${duplicates?'<label class="check"><input type="checkbox" name="acknowledgeDuplicates" required> Estou ciente de que há conteúdo repetido neste perfil.</label>':''}
      <div class="field"><label for="confirmation">Digite CONFIRMAR para continuar</label><input class="confirmation-word" id="confirmation" name="confirmation" pattern="CONFIRMAR" required autocomplete="off"></div>
      ${real?'':`<details class="simulation-controls"><summary>Testar falhas na simulação</summary>${chosen.map(destination=>`<div class="field space-top"><label for="outcome-${h(destination.accountId)}">${h(destination.displayName)}</label><select id="outcome-${h(destination.accountId)}" data-outcome="${h(destination.accountId)}"><option value="SUCCESS">Concluir normalmente</option><option value="FAILURE">Simular falha</option><option value="UNKNOWN">Simular resultado desconhecido</option></select></div>`).join('')}</details>`}`
  };
}

export function instagramPublicationPermalink(value){
  if(typeof value!=='string'||!value)return null;
  try{
    const url=new URL(value);
    if(url.protocol!=='https:'||!['www.instagram.com','instagram.com'].includes(url.hostname)
      ||url.port&&url.port!=='443'||url.username||url.password||url.pathname==='/')return null;
    return url.href;
  }catch{return null;}
}

export function publicationProblemText(problem){
  return problem.code==='META_API_9004_2207052'?'O Instagram não conseguiu baixar a mídia desta tentativa.':problem.message;
}

export function publicationReceipt(destination){
  const real=destination.status==='PUBLISHED'&&destination.executionMode==='REAL'&&/^\d{1,100}$/.test(destination.metaMediaId||'');
  if(real){
    const permalink=instagramPublicationPermalink(destination.permalink);
    const publishedAt=destination.publishedAt&&Number.isFinite(Date.parse(destination.publishedAt))?date(destination.publishedAt):'—';
    return {title:'Comprovante de publicação',body:`<div class="summary-line"><span>Perfil</span><strong>@${h(destination.username)}</strong></div>
      <div class="summary-line"><span>Data</span><span>${h(publishedAt)}</span></div>
      ${permalink?`<a class="btn space-top" href="${h(permalink)}" target="_blank" rel="noopener noreferrer">Abrir no Instagram ${icon('arrow')}</a>`:''}`};
  }
  if(destination.status==='SIMULATED'&&destination.simulationId){
    return {title:'Resultado da simulação',body:`<p class="muted">Simulação local, sem envio ao Instagram.</p><div class="summary-line"><span>Perfil</span><strong>@${h(destination.username)}</strong></div><div class="summary-line"><span>Data</span><span>${date(destination.lastAttemptAt)}</span></div>`};
  }
  throw Error('Este destino ainda não possui um comprovante de sucesso.');
}
