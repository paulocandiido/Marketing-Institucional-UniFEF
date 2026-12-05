import {h,heading,empty,toast} from './ui.js';
import {publicationVideoAccept} from './publication-controls.js';
import {loadLocalShare,discardLocalShare,cleanupLocalShares,validShareId,findLocalShare} from './share-local.js';
let installPrompt=null;
globalThis.addEventListener?.('beforeinstallprompt',event=>{event.preventDefault();installPrompt=event;});
export function isAppleMobile(agent=globalThis.navigator){return /iPhone|iPad|iPod/.test(agent?.userAgent||'')||(agent?.platform==='MacIntel'&&agent?.maxTouchPoints>1);}
export async function registerShareReceiver(){
  if(!globalThis.isSecureContext||!navigator.serviceWorker)return;
  try{await navigator.serviceWorker.register('/share-worker.js',{type:'module',scope:'/'});}catch{/* The regular site and file picker keep working. */}
  cleanupLocalShares().catch(()=>{});
}
export function clearLocalShares(){return cleanupLocalShares(true).catch(()=>{});}
export function shareIntakeModule(ctx){
  let lifecycle=null;
  function cleanup(){lifecycle?.abort();lifecycle=null;}
  async function render(path){
    cleanup();lifecycle=new AbortController();const signal=lifecycle.signal;
    const person=ctx.me();if(person?.role!=='MARKETING')throw Error('O recebimento pelo celular pertence ao Marketing.');
    const active=()=>!signal.aborted&&ctx.me()?.id===person.id&&ctx.me()?.role==='MARKETING';
    const parts=path.split('/'),local=parts[1]==='local'?parts[2]:null,apple=isAppleMobile();
    if(local&&!validShareId(local))throw Error('Compartilhamento inválido.');
    const explanation=local?'O arquivo está temporariamente neste celular. Confirme o recebimento para sua conta.':parts[1]==='error'?'O compartilhamento não pôde ser recebido. Escolha o arquivo abaixo ou descarte o recebimento anterior antes de compartilhar novamente.':apple?'Escolha o vídeo em Fotos ou Arquivos. A Central prepara o formato para você revisar.':'No Android, instale a Central e escolha UniFEF Comunica no menu Compartilhar do WhatsApp. Você também pode escolher o arquivo abaixo.';
    ctx.setContent(heading('Receber do celular','Prepare o arquivo e depois escolha os destinos da publicação.')+`<section class="panel"><h2>Arquivo recebido</h2>
      <p>${explanation}</p><p>Receber como <strong>${h(person.name)}</strong> · ${h(person.username)}</p>
      ${local?'<button class="btn primary" id="receive-shared">Preparar arquivo</button><button class="btn" id="discard-shared">Descartar</button>':`<label class="btn" for="receive-file">Escolher arquivo</label><input class="sr-only" id="receive-file" type="file" accept="image/png,image/jpeg,${publicationVideoAccept}" multiple>`}
      <p class="help-note" id="receive-progress" role="status" aria-live="polite"></p><p class="form-error" id="receive-error" role="alert"></p>
      <p class="help-note">Um vídeo ou até dez imagens PNG/JPEG. Nada será publicado ao receber o arquivo. Arquivos preparados aguardam revisão por até 15 minutos.</p></section>
      ${!local?`<section class="panel"><h2>Usar no celular</h2><button class="btn" id="install-share-app">Adicionar à tela inicial</button><p class="help-note">${apple?'No iPhone, use Compartilhar → Adicionar à Tela de Início no Safari. O recebimento direto do WhatsApp ainda não está disponível no iPhone; salve em Fotos/Arquivos e use Escolher arquivo.':'No Chrome Android, instale a Central e depois compartilhe o vídeo com UniFEF Comunica. O recebimento depende do suporte do navegador.'}</p></section>`:''}
      <section class="panel"><h2>Aguardando revisão</h2><div id="local-received"></div><div id="received-list"></div></section>`);
    const message=document.querySelector('#receive-error'),progress=document.querySelector('#receive-progress');
    const busy=value=>{document.querySelectorAll('#receive-shared,#receive-file,#discard-shared').forEach(button=>button.disabled=value);};
    const failure=error=>{if(active()){message.textContent=error.message;progress.textContent='';busy(false);}};
    const uploadProgress=percent=>{if(active())progress.textContent=percent===100?'Upload concluído. Preparando o arquivo…':`Enviando arquivo: ${percent}%`;};
    const complete=async received=>{if(!validShareId(received?.id))throw Error('O recebimento não foi confirmado.');if(local)await discardLocalShare(local);if(active())ctx.go('publications/new/incoming/'+received.id);};
    document.querySelector('#receive-shared')?.addEventListener('click',async()=>{
      busy(true);message.textContent='';progress.textContent='Preparando o arquivo…';
      try{const pending=await loadLocalShare(local,person.id);if(!active())return;
        await complete(await ctx.api('/incoming-media',{method:'POST',body:pending.body,headers:{'Content-Type':pending.contentType},onProgress:uploadProgress}));
      }catch(error){failure(error);}
    },{signal});
    document.querySelector('#discard-shared')?.addEventListener('click',async()=>{try{await discardLocalShare(local);if(active())ctx.go('receive');}catch(error){failure(error);}},{signal});
    document.querySelector('#receive-file')?.addEventListener('change',async event=>{
      const files=[...event.target.files];if(!files.length)return;busy(true);message.textContent='';
      try{const body=new FormData();files.forEach(file=>body.append('files',file));await complete(await ctx.api('/incoming-media',{method:'POST',body,onProgress:uploadProgress}));}
      catch(error){failure(error);}
    },{signal});
    document.querySelector('#install-share-app')?.addEventListener('click',async()=>{
      if(installPrompt){const prompt=installPrompt;installPrompt=null;await prompt.prompt();}
      else toast(apple?'No Safari, toque em Compartilhar → Adicionar à Tela de Início.':'No Chrome Android, abra o menu ⋮ e escolha Instalar aplicativo ou Adicionar à tela inicial.');
    },{signal});
    if(!local)try{const pending=await findLocalShare(person.id);if(active()&&pending)document.querySelector('#local-received').innerHTML=`<p><a class="btn small" href="#/receive/local/${pending}">Abrir arquivo recebido neste celular</a></p>`;}catch{/* File picker remains available without private browser storage. */}
    if(!active())return;
    const list=document.querySelector('#received-list');
    const received=await ctx.api('/incoming-media');if(!active())return;
    list.innerHTML=received.length?received.map(item=>`<div class="actions space-top"><strong>${h(item.title)}</strong><a class="btn small" href="#/publications/new/incoming/${h(item.id)}">Revisar arquivo</a><button class="btn text small" data-discard-incoming="${h(item.id)}">Descartar</button></div>`).join(''):empty('Nenhum arquivo aguardando','Os arquivos recebidos por você aparecerão aqui.');
    list.querySelectorAll('[data-discard-incoming]').forEach(button=>button.addEventListener('click',async()=>{try{await ctx.api('/incoming-media/'+button.dataset.discardIncoming,{method:'DELETE'});if(active())await render('receive');}catch(error){failure(error);}},{signal}));
  }
  return{render,cleanup};
}
