export const h=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const paths={bell:'M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9 M10 21h4',grid:'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',posts:'M5 3h14v18H5z M8 7h8 M8 11h8 M8 15h5',check:'M5 12l4 4L19 6',approval:'M9 3h6v3H9z M7 5H5v16h14V5h-2 M8 13l3 3 5-6',users:'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8 M22 21v-2a4 4 0 0 0-3-3.87 M16 3.13a4 4 0 0 1 0 7.75',profiles:'M7 3h10a4 4 0 0 1 4 4v10a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4V7a4 4 0 0 1 4-4 M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M17.5 6.5h.01',course:'M2 8l10-5 10 5-10 5z M6 10v7c4 3 8 3 12 0v-7 M22 8v9',arrow:'M5 12h14 M13 6l6 6-6 6',left:'M19 12H5 M11 6l-6 6 6 6',plus:'M12 5v14 M5 12h14',clock:'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M12 7v5l3 2',search:'M21 21l-5-5 M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0',logout:'M9 5H4v14h5 M10 12h11 M17 8l4 4-4 4',image:'M3 3h18v18H3z M3 16l5-5 5 5 3-3 5 5 M8 7h.01',story:'M5 3h14v18H5z M9 6h6 M11 18h2',carousel:'M7 7h14v14H7z M3 17V3h14',upload:'M12 16V3 M7 8l5-5 5 5 M3 16v5h18v-5',heart:'M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8',comment:'M21 11.5a8.4 8.4 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.4 8.4 0 0 1-3.8-.9L3 21l1.9-5.7a8.4 8.4 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.4 8.4 0 0 1 3.8-.9h.5a8.5 8.5 0 0 1 8 8v.5',send:'M22 2L9 15 M22 2l-7 20-6-7-7-6z',bookmark:'M5 3h14v18l-7-4-7 4z',shield:'M12 3l8 4v6c0 4-8 8-8 8s-8-4-8-8V7z M8 12l3 3 5-6',menu:'M3 6h18 M3 12h18 M3 18h18',close:'M6 6l12 12 M6 18L18 6',edit:'M12 20h9 M16 3l5 5-12 12H4v-5z',pause:'M8 5v14 M16 5v14',warning:'M12 3L2 21h20z M12 9v5 M12 17h.01',refresh:'M20 8a8 8 0 1 0 1 7 M20 3v5h-5'};
export const icon=name=>`<svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path d="${paths[name]||paths.grid}"/></svg>`;
export const roleName=role=>({MANAGEMENT:'Direção',MARKETING:'Marketing',COORDINATION:'Coordenação'}[role]||role);
export function userAssignment(user,courses=[]){
  const activity=user.role==='MARKETING'?(user.canPublish?'Publicação e agendamento':'Prepara conteúdos'):
    user.role==='COORDINATION'?'Solicitações e aprovações':'Gestão de acessos e publicações';
  const linked=(user.courseIds||[]).map(id=>courses.find(course=>course.id===id)?.name||'Curso indisponível');
  const scope=user.role==='COORDINATION'?`<small>${h(linked.length?`${linked.length===1?'Curso':'Cursos'}: ${linked.join(', ')}`:'Sem curso vinculado')}</small>`:'';
  return `<div class="user-assignment"><strong>${h(roleName(user.role))}</strong><span>${h(activity)}</span>${scope}</div>`;
}
export const central=role=>`Central ${role==='MARKETING'?'do Marketing':role==='MANAGEMENT'?'da Direção':'da Coordenação'}`;
export const initials=name=>String(name||'').trim().split(/\s+/).slice(0,2).map(s=>s[0]).join('').toUpperCase();
export const date=iso=>iso?new Intl.DateTimeFormat('pt-BR',{dateStyle:'short',timeStyle:'short',timeZone:'America/Sao_Paulo'}).format(new Date(iso)):'—';
const statuses={DRAFT:['Rascunho',''],REQUESTED:['Aguardando Marketing','orange'],PENDING_APPROVAL:['Aguardando aprovação','orange'],READY:['Pronto para envio','blue'],SCHEDULED:['Agendado','purple'],SUSPENDED:['Suspenso',''],SIMULATED:['Simulação concluída','green'],PUBLISHED:['Publicado no Instagram','green'],FAILED:['Falhou','red'],UNKNOWN:['Reconciliar resultado','orange'],SENDING:['Enviando','blue']};
export const pill=(text,color='')=>`<span class="pill ${h(color)}"><span class="dot"></span>${h(text)}</span>`;
export const status=key=>pill(...(statuses[key]||[key,'']));
export function overall(p){const s=p.destinations.map(d=>d.status);if(!s.length)return'DRAFT';if(s.every(x=>x==='SIMULATED'))return'SIMULATED';if(s.every(x=>x==='PUBLISHED'))return'PUBLISHED';if(s.includes('UNKNOWN'))return'UNKNOWN';if(s.includes('SIMULATED')||s.includes('PUBLISHED'))return'PARTIAL';if(s.includes('SENDING'))return'SENDING';if(s.includes('FAILED'))return'FAILED';if(s.includes('SCHEDULED'))return'SCHEDULED';if(s.includes('PENDING_APPROVAL'))return'PENDING_APPROVAL';if(s.includes('REQUESTED'))return'REQUESTED';if(s.every(x=>x==='SUSPENDED'))return'SUSPENDED';if(s.includes('READY'))return'READY';return'DRAFT';}
export const pubStatus=p=>overall(p)==='PARTIAL'?pill(p.destinations.some(d=>d.status==='PUBLISHED')?'Sucesso parcial':'Sucesso parcial na simulação','orange'):status(overall(p));
export const formatName=f=>({POST:'Post',CAROUSEL:'Carrossel',STORY:'Story',REEL:'Reels'}[f]||f);
export function toast(message){const el=document.querySelector('#toast');el.textContent=message;el.classList.add('visible');clearTimeout(toast.timer);toast.timer=setTimeout(()=>el.classList.remove('visible'),4500);}
export function heading(title,description,actions=''){return`<div class="page-heading"><div><h1>${h(title)}</h1>${description?`<p>${h(description)}</p>`:''}</div><div class="actions">${actions}</div></div>`;}
export function empty(title,description,action='',glyph='posts'){return`<div class="empty"><span class="empty-icon">${icon(glyph)}</span><h2>${h(title)}</h2>${description?`<p>${h(description)}</p>`:''}${action}</div>`;}
export function modal(title,body,onSubmit,label='Salvar',wide=false){const previous=document.querySelector('#modal');if(previous.open)previous.close();const el=document.createElement('dialog');el.id='modal';el.setAttribute('aria-labelledby','modal-title');previous.replaceWith(el);el.innerHTML=`<form><div class="modal-head"><h2 id="modal-title">${h(title)}</h2><button class="btn text" type="button" data-close aria-label="Fechar">${icon('close')}</button></div><div class="modal-body">${body}</div><div class="form-error modal-error" role="alert"></div><div class="modal-footer"><button class="btn" type="button" data-close>${onSubmit?'Cancelar':'Fechar'}</button>${onSubmit?`<button class="btn primary" type="submit">${h(label)}</button>`:''}</div></form>`;el.querySelectorAll('[data-close]').forEach(b=>b.onclick=()=>el.close());if(onSubmit)el.querySelector('form').onsubmit=async event=>{event.preventDefault();const button=event.submitter;button.disabled=true;el.querySelector('.modal-error').textContent='';try{await onSubmit(event.target);if(el.isConnected&&el.contains(button))el.close();}catch(e){const error=el.querySelector('.modal-error');if(el.isConnected&&el.contains(button)&&error)error.textContent=e.message;else toast(e.message);}finally{button.disabled=false;}};const origin=document.activeElement;el.addEventListener('close',()=>{if(origin?.isConnected)origin.focus();},{once:true});el.showModal();return el;}
export const field=(label,name,type='text',value='',extra='')=>`<div class="field"><label for="${h(name)}">${h(label)}</label><input id="${h(name)}" name="${h(name)}" type="${h(type)}" value="${h(value)}" ${extra}></div>`;
export const isVideo=media=>String(media?.contentType||'').startsWith('video/');
export function mediaThumbnail(media){return isVideo(media)?`<span class="table-placeholder" aria-label="Vídeo">${icon('story')}</span>`:`<img class="table-thumb" src="${h(media.url)}" alt="Miniatura">`;}
export function videoOrientation(width,height){
  if(!Number.isFinite(width)||!Number.isFinite(height)||width<=0||height<=0)return 'Identificando orientação do vídeo…';
  return `${width===height?'Quadrado':width>height?'Horizontal':'Vertical'} · ${width} × ${height}`;
}
export function bindVideoMetadata(root){
  root.querySelectorAll('video.reel-video').forEach(video=>{
    const label=root.querySelector('[data-video-orientation]');
    const update=()=>{if(label)label.textContent=videoOrientation(video.videoWidth,video.videoHeight);};
    if(video.readyState>=1)update();else video.addEventListener('loadedmetadata',update,{once:true});
    video.addEventListener('error',()=>{if(label)label.textContent=video.dataset?.convertOnSave==='true'?'A prévia estará disponível após salvar. O vídeo será convertido automaticamente.':'Não foi possível pré-visualizar este vídeo.';},{once:true});
  });
}
export function videoPlayer(url,convertOnSave=false){return `<video class="reel-video" src="${h(url)}" ${convertOnSave?'data-convert-on-save="true" ':''}controls playsinline preload="metadata" aria-label="Prévia do vídeo"><p>${convertOnSave?'A prévia estará disponível após salvar.':'Seu navegador não reproduz este vídeo.'}</p></video>`;}
const imageDimensions=new Map();
export function imageFrameRatio(width,height,format='POST'){
  if(format==='STORY')return 9/16;
  return Number.isFinite(width)&&Number.isFinite(height)&&width>0&&height>0?Math.max(.8,Math.min(1.91,width/height)):1;
}
export function bindImageMetadata(root){
  root.querySelectorAll('[data-image-frame]').forEach(frame=>{
    const image=frame.querySelector('img');if(!image)return;
    const reference=frame.dataset.imageSource||image.getAttribute('src');
    const update=(width,height)=>{
      if(width<=0||height<=0)return;
      if(imageDimensions.size>=128)imageDimensions.delete(imageDimensions.keys().next().value);
      imageDimensions.set(reference,[width,height]);
      frame.style.aspectRatio=String(imageFrameRatio(width,height,frame.dataset.imageFrame));
    };
    const cached=imageDimensions.get(reference);
    if(cached)update(...cached);
    else {
      const first=reference===image.getAttribute('src')?image:new Image();
      const loaded=()=>update(first.naturalWidth,first.naturalHeight);
      if(first.complete&&first.naturalWidth>0)loaded();else first.addEventListener('load',loaded,{once:true});
      if(first!==image)first.src=reference;
    }
    image.addEventListener('error',()=>{const message=frame.querySelector('[data-image-error]');if(message)message.hidden=false;},{once:true});
  });
}
export function preview(p,index=0,targetIndex=0){const media=p.media||[],target=p.destinations?.[targetIndex],handle=target?.username||'perfil_do_curso',caption=target?.caption??p.caption??'',current=media[index],url=current?.url;
  if(p.format==='REEL')return`<p class="preview-label">Prévia de Reel</p><div class="instagram-preview reel-preview"><div class="ig-head"><span class="ig-avatar">${h(initials(handle))}</span>${h(handle)}</div><div class="reel-media">${url?videoPlayer(url,Boolean(current?.file)):`<div class="ig-placeholder">${icon('story')}Adicione um vídeo</div>`}</div>${url?'<p class="video-orientation" data-video-orientation aria-live="polite">Identificando orientação do vídeo…</p>':''}<div class="ig-caption"><strong>${h(handle)}</strong> ${h(caption||'Sua legenda aparecerá aqui.')}</div></div>`;
  if(p.format==='STORY')return`<p class="preview-label">Prévia de Story</p><div class="story-preview" data-image-frame="STORY"><div class="story-overlay"><div class="story-line"></div><div class="story-user"><span class="ig-avatar">${h(initials(handle))}</span>${h(handle)}<span class="story-close">×</span></div></div>${url?`<img src="${h(url)}" alt="Prévia da imagem do Story"><span class="media-preview-error" data-image-error role="status" hidden>Não foi possível carregar a prévia.</span>`:`<div class="ig-placeholder">${icon('story')}Adicione uma imagem</div>`}</div>${caption?`<p class="story-caption"><strong>Texto para revisão</strong><br>${h(caption)}</p>`:''}`;
  return`<p class="preview-label">Prévia de ${p.format==='CAROUSEL'?'carrossel':'Post'}</p><div class="instagram-preview"><div class="ig-head"><span class="ig-avatar">${h(initials(handle))}</span>${h(handle)}<span class="more">···</span></div><div class="ig-media" data-image-frame="${p.format==='CAROUSEL'?'CAROUSEL':'POST'}" data-image-source="${h(media[0]?.url||'')}">${url?`<img src="${h(url)}" alt="Prévia da mídia ${index+1}"><span class="media-preview-error" data-image-error role="status" hidden>Não foi possível carregar a prévia.</span>`:`<div class="ig-placeholder">${icon('image')}A prévia aparecerá aqui</div>`}${media.length>1?`<span class="ig-counter">${index+1}/${media.length}</span><button type="button" class="ig-arrow prev" data-preview-step="-1" aria-label="Imagem anterior">‹</button><button type="button" class="ig-arrow next" data-preview-step="1" aria-label="Próxima imagem">›</button>`:''}</div><div class="ig-tools">${icon('heart')}${icon('comment')}${icon('send')}<span class="bookmark">${icon('bookmark')}</span></div>${media.length>1?`<div class="ig-dots">${media.map((_,i)=>`<span class="${i===index?'current':''}"></span>`).join('')}</div>`:''}<div class="ig-caption"><strong>${h(handle)}</strong> ${h(caption||'Sua legenda aparecerá aqui.')}</div></div>`;
}
