import {h,field,modal,toast,date} from './ui.js';

const credentials=()=>field('Senha atual','currentPassword','password','','required maxlength="72" autocomplete="current-password"')+field('Código do autenticador ou código de recuperação','code','text','','maxlength="32" autocomplete="one-time-code" autocapitalize="none" spellcheck="false"');
export const needsReauthentication=(status,body)=>status===403&&String(body?.detail||body?.title||'').startsWith('REAUTH_REQUIRED:');
export function requestReauthentication(api){return new Promise(resolve=>{
  let accepted=false;
  const dialog=modal('Confirme sua identidade','<p>Confirme a senha e, se ativo, o código do segundo fator.</p>'+credentials(),async form=>{
    try{await api('/me/security/reauthenticate',{method:'POST',body:{currentPassword:form.elements.currentPassword.value,code:form.elements.code.value}});accepted=true;}
    finally{form.elements.currentPassword.value='';form.elements.code.value='';}
  },'Confirmar identidade');
  dialog.addEventListener('close',()=>{dialog.replaceChildren();resolve(accepted);},{once:true});
});}
export async function bindAccountSecurity(ctx,root){
  const viewer=ctx.me();const status=await ctx.api('/me/security');
  if(ctx.me()?.id!==viewer?.id||!root.isConnected)return;
  const section=document.createElement('section');section.className='panel';section.innerHTML=`<h2>Verificação em duas etapas</h2><p>${status.enabled?'Ativa.':status.available?'Use um aplicativo autenticador para proteger seu acesso.':'Configuração indisponível.'}</p>${status.available||status.enabled?`<button class="btn" data-mfa-manage>${status.enabled?'Desativar segundo fator':'Configurar segundo fator'}</button>`:''}<p class="help-note">Códigos de recuperação devem ser guardados em local privado, fora da Central. A troca de senha não desativa o segundo fator.</p>`;root.append(section);
  section.querySelector('[data-mfa-manage]')?.addEventListener('click',()=>{
    if(status.enabled){modal('Desativar segundo fator','<p>Confirme com a senha e um código novo. Depois será necessário entrar novamente.</p>'+credentials(),async form=>{
      try{await ctx.api('/me/security/disable',{method:'POST',body:{currentPassword:form.elements.currentPassword.value,code:form.elements.code.value}});ctx.changedPassword();}
      finally{form.elements.currentPassword.value='';form.elements.code.value='';}
    },'Desativar e sair');return;}
    let enrollment=null;
    const dialog=modal('Configurar segundo fator','<p>Você precisará de um aplicativo autenticador e de um lugar privado para guardar os códigos de recuperação.</p>'+field('Senha atual','currentPassword','password','','required maxlength="72" autocomplete="current-password"'),async form=>{
      try{enrollment=await ctx.api('/me/security/enrollment',{method:'POST',body:{currentPassword:form.elements.currentPassword.value}});}finally{form.elements.currentPassword.value='';}
    },'Continuar');
    dialog.addEventListener('close',()=>{if(enrollment)completeEnrollment(ctx,enrollment);enrollment=null;},{once:true});
  });
}
function completeEnrollment(ctx,enrollment){
  let issued=null;
  const dialog=modal('Adicione ao seu autenticador',`<p>No aplicativo autenticador, adicione uma conta por chave manual: <strong>${h(enrollment.issuer)}</strong>, usuário <strong>${h(enrollment.account)}</strong>.</p><p>Selecione código baseado em tempo, 6 dígitos, SHA-1 e intervalo de 30 segundos.</p><div class="field"><label for="mfa-secret">Chave privada de configuração</label><input id="mfa-secret" readonly autocomplete="off" value="${h(enrollment.secret)}"></div><p class="help-note">Não compartilhe esta chave. Configuração válida até ${h(date(enrollment.expiresAt))}.</p>${field('Código de 6 dígitos','code','text','','required inputmode="numeric" pattern="[0-9]{6}" maxlength="6" autocomplete="one-time-code"')}`,async form=>{
    try{issued=await ctx.api('/me/security/activate',{method:'POST',body:{code:form.elements.code.value}});}finally{form.elements.code.value='';}
  },'Ativar segundo fator');
  dialog.addEventListener('close',()=>{
    enrollment.secret='';if(!issued){dialog.replaceChildren();return;}
    ctx.changedPassword();
    const codes=modal('Guarde seus códigos de recuperação',`<p>Segundo fator ativado. Cada código permite um único acesso caso você perca o autenticador. Guarde-os antes de fechar esta janela.</p><pre class="recovery-codes">${issued.codes.map(h).join('\n')}</pre><p>Entre novamente com sua senha e um código novo do aplicativo.</p>`,null);
    issued.codes=[];issued=null;codes.addEventListener('close',()=>codes.replaceChildren(),{once:true});
  },{once:true});
}
