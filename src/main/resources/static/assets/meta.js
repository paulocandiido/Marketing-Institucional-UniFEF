import {h,pill,date,modal,toast} from './ui.js';

const connectionStates={
  NOT_CONNECTED:['Não conectado',''],
  CONNECTED:['Conectado','green'],
  EXPIRED:['Autorização expirada','orange'],
  REAUTH_REQUIRED:['Reconectar ao Instagram','orange'],
  DISABLED:['Conexão indisponível','']
};
const returnMessages={
  connected:'Conexão concluída.',
  cancelled:'A conexão com o Instagram foi cancelada.',
  failed:'Não foi possível concluir a conexão. Tente novamente.'
};

export function instagramAuthorizationUrl(value){
  let url;
  try{url=new URL(value);}catch{throw Error('O endereço de autorização do Instagram é inválido.');}
  if(url.origin!=='https://www.instagram.com'||url.pathname!=='/oauth/authorize'||url.username||url.password||url.hash){
    throw Error('O endereço de autorização do Instagram é inválido.');
  }
  return url.href;
}

export function instagramReturnMessage(search){
  const values=new URLSearchParams(search).getAll('instagram_connection');
  return values.length===1&&Object.hasOwn(returnMessages,values[0])?returnMessages[values[0]]:null;
}

export function consumeInstagramReturn(location,history){
  const url=new URL(location.href),message=instagramReturnMessage(url.search);
  if(url.searchParams.has('instagram_connection')){
    url.searchParams.delete('instagram_connection');
    history.replaceState(null,'',url.pathname+url.search+url.hash);
  }
  return message;
}

export function instagramConnectionStatus(status,active=true){
  return active?pill(...(connectionStates[status]||connectionStates.NOT_CONNECTED)):pill('Cadastro inativo','');
}

export function instagramConnectionDetails(connection){
  const expires=connection.expiresAt&&Number.isFinite(Date.parse(connection.expiresAt))?date(connection.expiresAt):null;
  const verified=connection.lastVerifiedAt&&Number.isFinite(Date.parse(connection.lastVerifiedAt))?date(connection.lastVerifiedAt):null;
  return `${instagramConnectionStatus(connection.status)}${connection.username?`<p>Perfil autorizado: <strong>@${h(connection.username)}</strong></p>`:''}${expires?`<p>Autorização válida até ${h(expires)}.</p>`:''}${verified?`<p>Última verificação: ${h(verified)}.</p>`:''}`;
}

export function instagramConnectionModule({api,me,refreshProfiles}){
  async function open(profile,enabled){
    if(me()?.role!=='MANAGEMENT')return;
    const connection=await api(`/instagram-accounts/${profile.id}/connection`);
    if(me()?.role!=='MANAGEMENT')return;
    const canConnect=enabled&&profile.active;
    const canDisconnect=Boolean(connection.instagramUserId);
    const body=`<p><strong>@${h(profile.username)}</strong></p>${instagramConnectionDetails(connection)}${enabled?`<p>No login do Instagram, autorize o perfil <strong>@${h(profile.username)}</strong>.</p>`:'<p>Conexão indisponível.</p>'}${!profile.active?'<p>Ative o cadastro do perfil antes de conectar.</p>':''}${connection.canRefresh||canDisconnect?`<div class="actions">${enabled&&connection.canRefresh?'<button class="btn" type="button" data-refresh-connection>Renovar autorização</button>':''}${canDisconnect?'<button class="btn text danger" type="button" data-disconnect-connection>Desconectar</button>':''}</div>`:''}`;
    const dialog=modal('Conexão com o Instagram',body,canConnect?async()=>{
      const result=await api(`/instagram-accounts/${profile.id}/connection/authorize`,{method:'POST',body:{version:profile.version}});
      window.location.assign(instagramAuthorizationUrl(result.authorizationUrl));
    }:null,canDisconnect?'Autorizar novamente':'Conectar ao Instagram');
    dialog.querySelector('[data-refresh-connection]')?.addEventListener('click',async event=>{
      const buttons=[...dialog.querySelectorAll('[type="submit"],[data-refresh-connection],[data-disconnect-connection]')];
      buttons.forEach(button=>{button.disabled=true;});
      dialog.querySelector('.modal-error').textContent='';
      try{
        await api(`/instagram-accounts/${profile.id}/connection/refresh`,{method:'POST',body:{}});
        if(me()?.role!=='MANAGEMENT')return;
        await refreshProfiles();
        await open(profile,enabled);
        toast('Autorização renovada.');
      }catch(error){if(me()?.role==='MANAGEMENT'&&dialog.open)dialog.querySelector('.modal-error').textContent=error.message;}
      finally{buttons.forEach(button=>{button.disabled=false;});}
    });
    dialog.querySelector('[data-disconnect-connection]')?.addEventListener('click',()=>{
      modal('Desconectar perfil',`<p>Desconectar <strong>@${h(profile.username)}</strong>? Para voltar a usá-lo, será necessário autorizar novamente.</p>`,async()=>{
        await api(`/instagram-accounts/${profile.id}/connection`,{method:'DELETE'});
        toast('Perfil desconectado deste ambiente.');
        await refreshProfiles();
      },'Desconectar');
    });
  }
  return {open};
}
