import {h,icon,field} from './ui.js';

export const initialPasswordAttributes=runtime=>`required minlength="${runtime?.localDemo?4:8}" maxlength="72" autocomplete="new-password"`;
const brand=className=>`<div class="${className}"><img class="brand-logo brand-symbol" src="/assets/brand/unifef-symbol-transparent.svg" alt="UNIFEF" width="44" height="44"><span class="brand-copy"><strong>Centro Universitário de Fernandópolis</strong><small>Gestão de publicações</small></span></div>`;

export function loginPage(runtime,message=''){
  const setup=runtime?.needsSetup;
  return `<div class="login-shell"><aside class="login-aside">
    ${brand('brand')}
    <div class="login-intro"><h2>Comunicação<br><em>em sintonia.</em></h2><p>Publicações e aprovações em um só lugar.</p></div>
    <footer>Centro Universitário de Fernandópolis</footer>
    </aside><main class="login-main"><form class="login-form ${setup?'setup-form':''}" id="login-form" aria-labelledby="login-title">
    ${brand('login-mobile-brand')}
    <div class="login-form-heading"><h1 id="login-title">${setup?'Prepare sua central':'Acesse sua conta'}</h1>${setup?'<p>Crie o primeiro acesso da Direção.</p>':''}</div>
    ${setup?`<div class="form-grid">${field('Seu nome','name','text','','required maxlength="150" autocomplete="name"')}${field('E-mail','email','email','','required maxlength="254" autocomplete="email"')}</div>`:''}
    <div data-login-credentials>${field('Usuário','username','text','','required minlength="3" maxlength="100" autocomplete="username" autocapitalize="none" spellcheck="false"')}
    <div class="field"><label for="password">Senha</label><div class="login-password"><input id="password" name="password" type="password" ${setup?initialPasswordAttributes(runtime):'required autocomplete="current-password"'}><button class="password-toggle" type="button" data-password-toggle aria-label="Mostrar senha" aria-controls="password" aria-pressed="false">Mostrar</button></div></div>
    ${setup&&!runtime?.localDemo?'<p class="login-password-help">Use pelo menos 8 caracteres.</p>':''}
    </div>${setup?'':'<section data-login-factor hidden><p>Use o código do seu autenticador ou um código de recuperação.</p><div class="field"><label for="otp">Código de acesso</label><input id="otp" name="otp" maxlength="32" autocomplete="one-time-code" autocapitalize="none" spellcheck="false"></div><button class="btn text" type="button" data-mfa-back>Voltar para usuário e senha</button></section>'}
    <p class="form-error" role="alert">${h(message)}</p>
    <button class="btn primary" type="submit">${setup?'Criar meu acesso e começar':'Entrar'} ${icon('arrow')}</button>
    ${setup?'':'<button class="btn text" type="button" data-password-help>Esqueci minha senha</button>'}
    <p class="login-assistance">${setup?'Este acesso será responsável pela gestão inicial da central.':'Precisa de acesso? Procure a Direção.'}</p>
    <div class="login-note">${runtime?.localDemo?`${icon('shield')}<span>Ambiente de demonstração<br>Nenhum conteúdo é enviado ao Instagram.</span>`:'Acesso pessoal · Permissões gerenciadas pela instituição'}</div>
    </form></main></div>`;
}

export function loginMfaStep(form){
  const factor=form.querySelector('[data-login-factor]'),credentials=form.querySelector('[data-login-credentials]'),title=form.querySelector('#login-title');
  const reset=()=>{if(!factor)return;factor.hidden=true;credentials.hidden=false;form.dataset.mfaRequired='false';form.elements.otp.required=false;form.elements.otp.value='';form.elements.password.value='';form.elements.password.type='password';const toggle=form.querySelector('[data-password-toggle]');if(toggle){toggle.textContent='Mostrar';toggle.setAttribute('aria-label','Mostrar senha');toggle.setAttribute('aria-pressed','false');}title.textContent='Acesse sua conta';form.elements.password.focus();};
  form.querySelector('[data-mfa-back]')?.addEventListener('click',reset);
  return{required(){if(!factor)return;credentials.hidden=true;factor.hidden=false;form.dataset.mfaRequired='true';form.elements.otp.required=true;form.elements.otp.focus();title.textContent='Confirme seu acesso';},reset};
}

export function bindLoginPassword(form){
  const input=form.querySelector('#password'),button=form.querySelector('[data-password-toggle]');
  button.addEventListener('click',()=>{
    const visible=input.type==='password';
    input.type=visible?'text':'password';
    button.textContent=visible?'Ocultar':'Mostrar';
    button.setAttribute('aria-label',visible?'Ocultar senha':'Mostrar senha');
    button.setAttribute('aria-pressed',String(visible));
  });
}

