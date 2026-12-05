import {h,modal,toast} from './ui.js';

export function notificationItems(inbox){
  if(!inbox.items.length)return '<p class="muted">Nenhum aviso novo.</p>';
  return `<div class="notification-list">${inbox.items.map(item=>`<article class="notification-item"><strong>${h(item.message)}</strong><p>${h(item.title)}${item.username?` · @${h(item.username)}`:''}</p><div class="actions"><button class="btn small" type="button" data-notice-open="${h(item.key)}">Abrir conteúdo</button><button class="btn text small" type="button" data-notice-read="${h(item.key)}">Marcar como lido</button></div></article>`).join('')}</div>${inbox.hasMore?'<p class="help-note">Leia estes avisos para carregar os próximos.</p>':''}`;
}
export function notificationModule(ctx){
  let generation=0;
  function cleanup(){generation++;}
  async function refresh(){
    const viewer=ctx.me(),request=++generation;if(!viewer)return;
    try{const inbox=await ctx.api('/notifications');if(request!==generation||ctx.me()?.id!==viewer.id)return;
      const badge=document.querySelector('[data-notice-count]');if(badge){badge.textContent=inbox.items.length+(inbox.hasMore?'+':'');badge.hidden=!inbox.items.length;}
    }catch{/* Session handling belongs to the shared API client. */}
  }
  async function open(){
    const viewer=ctx.me();if(!viewer)return;
    try{
      const inbox=await ctx.api('/notifications');if(ctx.me()?.id!==viewer.id)return;
      const dialog=modal('Avisos',notificationItems(inbox),null);
      dialog.querySelectorAll('[data-notice-open],[data-notice-read]').forEach(button=>button.onclick=async()=>{
        const key=button.dataset.noticeOpen||button.dataset.noticeRead,item=inbox.items.find(i=>i.key===key);if(!item)return;
        button.disabled=true;
        try{await ctx.api('/notifications/'+key+'/read',{method:'POST'});if(ctx.me()?.id!==viewer.id)return;
          dialog.close();await refresh();if(button.dataset.noticeOpen)ctx.go(item.publicationId?'/publications/'+item.publicationId:item.title==='Conexão Instagram'?'/profiles':'/account');else await open();
        }catch(error){toast(error.message);button.disabled=false;}
      });
    }catch(error){toast(error.message);}
  }
  return {open,refresh,cleanup};
}
