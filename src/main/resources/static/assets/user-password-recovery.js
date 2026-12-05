import {h,modal,date} from './ui.js';

export function recoveryLink(path,origin){
  const base=new URL(origin);
  if(!['http:','https:'].includes(base.protocol)||base.username||base.password||!/^\/#\/recover-password\?token=[A-Za-z0-9_-]{43}$/.test(path))throw Error('Link de recuperação inválido.');
  return base.origin+path;
}

export function recoveryIssueForm(user,emailEnabled=false){
  return `<p>Recuperação de <strong>${h(user.name)}</strong> · ${h(user.username)}</p>
    <p>Confirme a identidade antes de entregar. O link tem uso único e vale por uma hora; um novo substitui o anterior.</p>
    ${emailEnabled?`<div class="field"><label for="recovery-delivery">Como entregar</label><select id="recovery-delivery" name="delivery"><option value="email">Enviar ao e-mail cadastrado</option><option value="copy">Copiar link</option></select></div><p class="muted">E-mail cadastrado: ${h(user.email)}</p>`:''}
    <p class="muted">A senha só muda ao usar o link. A troca encerra as sessões antigas.</p>`;
}

export function userPasswordRecoveryModule(ctx){
  function showIssued(issued){
    let link=recoveryLink(issued.recoveryPath,window.location.origin);
    const dialog=modal('Link de recuperação pronto',`<p>Entregue somente à pessoa que solicitou a recuperação.</p><p class="muted">Válido até ${h(date(issued.expiresAt))}.</p><button type="button" class="btn primary" data-copy-recovery>Copiar link de recuperação</button><div class="field space-top" data-manual-recovery hidden><label for="recovery-link">Selecione e copie o link</label><input id="recovery-link" readonly autocomplete="off" spellcheck="false"></div><p class="help-note">Copie o link antes de fechar.</p>`,null);
    const button=dialog.querySelector('[data-copy-recovery]');
    button.onclick=async()=>{
      try{await navigator.clipboard.writeText(link);button.textContent='Link copiado';}
      catch{const box=dialog.querySelector('[data-manual-recovery]');box.hidden=false;const input=box.querySelector('input');input.value=link;input.focus();input.select();}
    };
    dialog.addEventListener('close',()=>{link=null;if(dialog.contains(button))dialog.replaceChildren();},{once:true});
  }
  function issue(user){
    if(ctx.me()?.role!=='MANAGEMENT'||!user.active||user.activationPending)return;
    const viewer=ctx.me().id,emailEnabled=ctx.runtime?.()?.passwordRecoveryEmailEnabled===true;let issued=null,sent=false;
    const dialog=modal('Recuperar senha',recoveryIssueForm(user,emailEnabled),async form=>{
      const email=emailEnabled&&form.elements.delivery.value==='email';
      const response=await ctx.api(`/users/${user.id}/password-recovery${email?'/email':''}`,{method:'POST',body:{}});
      if(email)sent=true;else issued=response;
    },emailEnabled?'Continuar':'Gerar link');
    dialog.addEventListener('close',()=>{
      if(ctx.me()?.id===viewer&&ctx.me()?.role==='MANAGEMENT'){
        if(issued)showIssued(issued);
        else if(sent)modal('Envio solicitado','<p>Solicitação registrada. Oriente a pessoa a conferir o e-mail cadastrado e a caixa de spam.</p>',null);
      }
      issued=null;sent=false;
    },{once:true});
  }
  return {issue};
}
