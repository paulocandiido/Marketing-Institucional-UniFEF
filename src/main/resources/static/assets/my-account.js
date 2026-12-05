import {bindAccountSecurity} from './account-security.js';
import {h,heading,field,modal,toast,roleName,date} from './ui.js';
import {initialPasswordAttributes,bindLoginPassword} from './login.js';
import {recoveryLink} from './user-password-recovery.js';

export function accountPage(person,courses,runtime){
  const linked=courses.filter(c=>(person.courseIds||[]).includes(c.id)).map(c=>c.name);
  return heading('Minha conta','')+`<div class="account-grid"><section class="panel"><h2>Seus dados</h2><dl class="account-data"><dt>Nome</dt><dd>${h(person.name)}</dd><dt>Usuário</dt><dd>${h(person.username)}</dd><dt>E-mail</dt><dd>${h(person.email)}</dd><dt>Área</dt><dd>${h(roleName(person.role))}</dd>${person.role==='COORDINATION'?`<dt>Cursos</dt><dd>${h(linked.join(', ')||'Nenhum curso vinculado')}</dd>`:''}</dl><p class="muted">Correções de dados e cursos: procure a Direção.</p>${person.role==='MANAGEMENT'?'<button class="btn" id="emergency-key">Chave de emergência</button><button class="btn text" id="data-protection">Proteção dos dados</button>':''}</section><section class="panel"><h2>Trocar minha senha</h2><form id="change-password-form">${field('Senha atual','currentPassword','password','','required maxlength="72" autocomplete="current-password"')}<div class="field"><label for="password">Nova senha</label><div class="login-password"><input id="password" name="password" type="password" ${initialPasswordAttributes(runtime)}><button class="password-toggle" type="button" data-password-toggle aria-label="Mostrar senha" aria-controls="password" aria-pressed="false">Mostrar</button></div></div>${field('Confirme a nova senha','passwordConfirmation','password','','required maxlength="72" autocomplete="new-password"')}<p class="muted">A troca encerra as sessões e invalida os links de recuperação anteriores.</p><p class="form-error" role="alert"></p><button class="btn primary" type="submit">Salvar nova senha</button></form></section></div>`;
}

export function myAccountModule(ctx){
  let generation=0;
  function cleanup(){generation++;}
  async function render(){
    const viewer=ctx.me(),request=++generation;
    const courses=viewer.role==='COORDINATION'?(await ctx.api('/courses?size=100')).content:[];
    if(request!==generation||ctx.me()?.id!==viewer.id||!ctx.active())return;
    ctx.view(accountPage(viewer,courses,ctx.runtime()));
    bindAccountSecurity(ctx,document.querySelector('.account-grid')).catch(error=>toast(error.message));
    const form=document.querySelector('#change-password-form');bindLoginPassword(form);
    form.onsubmit=async event=>{
      event.preventDefault();const button=form.querySelector('[type="submit"]'),error=form.querySelector('.form-error');if(button.disabled)return;error.textContent='';
      if(form.elements.password.value!==form.elements.passwordConfirmation.value){error.textContent='As senhas não conferem.';return;}
      button.disabled=true;
      try{await ctx.api('/me/password',{method:'POST',body:{currentPassword:form.elements.currentPassword.value,password:form.elements.password.value,passwordConfirmation:form.elements.passwordConfirmation.value}});
        for(const name of ['currentPassword','password','passwordConfirmation'])form.elements[name].value='';ctx.changedPassword();}
      catch(failure){if(request===generation&&ctx.active())error.textContent=failure.message;}
      finally{button.disabled=false;}
    };
    document.querySelector('#emergency-key')?.addEventListener('click',()=>{
      let issued=null;
      const dialog=modal('Chave de emergência da Direção',`<p>Guarde este link em um lugar privado, fora da Central. Ele permite recuperar sua própria conta caso nenhuma pessoa da Direção consiga entrar.</p><p>Vale por até um ano, para um único uso. Gerar outro ou trocar a senha invalida o anterior. A chave não reativa acesso revogado.</p>${field('Confirme sua senha atual','emergencyCurrentPassword','password','','required maxlength="72" autocomplete="current-password"')}`,async f=>{
        issued=await ctx.api('/me/recovery-key',{method:'POST',body:{currentPassword:f.elements.emergencyCurrentPassword.value}});f.elements.emergencyCurrentPassword.value='';
      },'Gerar chave pessoal');
      dialog.addEventListener('close',()=>{if(issued&&ctx.me()?.id===viewer.id)showEmergency(issued);issued=null;},{once:true});
    });
    document.querySelector('#data-protection')?.addEventListener('click',async()=>{
      try{const health=await ctx.api('/operations/health');if(ctx.me()?.id!==viewer.id)return;
        const mb=n=>{const unit=Number(n)<1048576?1024:1048576;return (Number(n)/unit).toLocaleString('pt-BR',{maximumFractionDigits:1})+(unit===1024?' KB':' MB');};
        modal('Proteção dos dados',`<p>Mídias armazenadas: <strong>${h(mb(health.storage.usedBytes))}</strong> de ${h(mb(health.storage.limitBytes))}.</p>${health.storage.nearingLimit?'<p class="help-note">O armazenamento está perto do limite. Planeje mais espaço antes de novos envios.</p>':''}<p>Backup: <strong>${h(health.backup.message)}</strong></p>${health.backup.lastSuccess?`<p>Último backup: ${h(date(health.backup.lastSuccess))}.</p>`:''}${(health.workers||[]).map(w=>`<p>Agendador ${w.name==='REAL'?'Instagram':'de simulação'}: <strong>${h({OK:'Em funcionamento',DISABLED:'Desativado neste ambiente',STALE:'Sem confirmação recente',FAILED:'Falha no processamento',DELAYED:'Envios em atraso'}[w.state]||w.state)}</strong>${w.overdue?' · '+w.overdue+' envio(s) em atraso':''}</p>`).join('')}`,null);
      }catch(error){toast(error.message);}
    });
  }
  function showEmergency(issued){
    let link=recoveryLink(issued.recoveryPath,window.location.origin);
    const dialog=modal('Guarde sua chave de emergência',`<p>O link será mostrado somente nesta operação. Guarde-o em um gerenciador de senhas ou outro local privado.</p><p>Válido até ${h(date(issued.expiresAt))}, enquanto seu acesso e sua senha permanecerem válidos.</p><button class="btn primary" type="button" data-copy-emergency>Copiar link de emergência</button><div class="field" data-emergency-manual hidden><label for="emergency-link">Selecione e copie</label><input id="emergency-link" readonly autocomplete="off"></div>`,null);
    const button=dialog.querySelector('[data-copy-emergency]');button.onclick=async()=>{try{await navigator.clipboard.writeText(link);button.textContent='Link copiado';}catch{const box=dialog.querySelector('[data-emergency-manual]');box.hidden=false;const input=box.querySelector('input');input.value=link;input.focus();input.select();}};
    dialog.addEventListener('close',()=>{link=null;if(dialog.contains(button))dialog.replaceChildren();},{once:true});
  }
  return {render,cleanup};
}
