import {h,field,icon} from './ui.js';
import {initialPasswordAttributes,bindLoginPassword} from './login.js';

export const isPasswordRecoveryRoute=hash=>String(hash).split('?')[0]==='#/recover-password';
export function consumePasswordRecoveryToken(location,history){
  if(!isPasswordRecoveryRoute(location.hash))return null;
  const values=new URLSearchParams(location.hash.split('?')[1]||'').getAll('token');
  if(location.hash!=='#/recover-password')history.replaceState(history.state,'',location.pathname+location.search+'#/recover-password');
  return values.length===1&&/^[A-Za-z0-9_-]{43}$/.test(values[0])?values[0]:null;
}
const frame=content=>`<main class="activation-shell"><section class="activation-card"><div class="activation-brand"><img class="brand-logo brand-symbol" src="/assets/brand/unifef-symbol-transparent.svg" alt="UNIFEF" width="44" height="44"><span class="brand-copy"><strong>UniFEF Comunica</strong><small>Gestão de publicações</small></span></div>${content}</section></main>`;
export function passwordRecoveryForm(preview,runtime){
  return frame(`<form id="activation-form" class="login-form" aria-labelledby="activation-title"><h1 id="activation-title">Redefina sua senha</h1><p>Olá, ${h(preview.name)}. Seu usuário é <strong>${h(preview.username)}</strong>.</p>
    <div class="field"><label for="password">Nova senha</label><div class="login-password"><input type="password" id="password" name="password" ${initialPasswordAttributes(runtime)}><button class="password-toggle" type="button" data-password-toggle aria-label="Mostrar senha" aria-controls="password" aria-pressed="false">Mostrar</button></div></div>
    ${field('Confirme a senha','passwordConfirmation','password','','required maxlength="72" autocomplete="new-password"')}
    ${!runtime?.localDemo?'<p class="login-password-help">Use pelo menos 8 caracteres.</p>':''}
    <p class="form-error" role="alert"></p><button type="submit" class="btn primary">Salvar nova senha ${icon('arrow')}</button></form>`);
}
export function accountPasswordRecoveryModule(ctx){
  let generation=0;
  function cleanup(){generation++;}
  function returnButton(){document.querySelector('[data-activation-back]')?.addEventListener('click',ctx.openLogin);}
  async function render(token){
    const request=++generation,current=()=>generation===request&&ctx.active();
    if(ctx.me()){
      ctx.view(frame('<h1>Redefina sua senha</h1><p>Saia da conta atual para usar o link de recuperação. Sua nova senha só será aplicada após a confirmação.</p><button class="btn primary" data-activation-signout>Sair da conta atual</button><button class="btn text" data-activation-back>Voltar</button><p class="form-error" role="alert"></p>'));
      document.querySelector('[data-activation-signout]').onclick=async event=>{event.target.disabled=true;try{await ctx.signOut();if(current())await render(token);}catch(error){if(current())document.querySelector('.form-error').textContent=error.message;}};
      returnButton();return;
    }
    if(!token){ctx.view(frame('<h1>Abra seu link de recuperação</h1><p>Use o link recebido por e-mail ou entregue pela Direção. Se você atualizou esta página, abra o link recebido novamente.</p><button class="btn primary" data-activation-back>Voltar para o login</button>'));returnButton();return;}
    ctx.view(frame('<p>Conferindo seu link de recuperação…</p>'));
    try{
      const preview=await ctx.api('/password-recovery/inspect',{method:'POST',body:{token}});
      if(!current())return;
      ctx.view(passwordRecoveryForm(preview,ctx.runtime()));
      const form=document.querySelector('#activation-form');bindLoginPassword(form);
      form.onsubmit=async event=>{
        event.preventDefault();const button=form.querySelector('[type="submit"]'),error=form.querySelector('.form-error');if(button.disabled)return;error.textContent='';
        if(form.elements.password.value!==form.elements.passwordConfirmation.value){error.textContent='As senhas não conferem.';return;}
        button.disabled=true;
        try{
          await ctx.api('/password-recovery',{method:'POST',body:{token,password:form.elements.password.value,passwordConfirmation:form.elements.passwordConfirmation.value}});
          form.elements.password.value='';form.elements.passwordConfirmation.value='';token=null;
          if(!current())return;
          ctx.view(frame('<div class="activation-complete">'+icon('check')+'</div><h1>Senha redefinida</h1><p>As sessões anteriores foram encerradas. Entre com seu usuário e sua nova senha.</p><button class="btn primary" data-activation-back>Ir para o login</button>'));returnButton();
        }catch(failure){if(current())error.textContent=failure.message;}
        finally{button.disabled=false;}
      };
    }catch(error){if(current()){ctx.view(frame(`<h1>Não foi possível redefinir a senha</h1><p>${h(error.message)}</p><button class="btn primary" data-activation-back>Voltar para o login</button>`));returnButton();}}
  }
  return {render,cleanup};
}

