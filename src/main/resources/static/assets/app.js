import {requestReauthentication,needsReauthentication} from './account-security.js';
import {h,icon,roleName,central,initials,pill,toast,heading,empty,modal,field,userAssignment} from './ui.js';
import {auditModule} from './audit.js';
import {userInvitationModule} from './user-invitations.js';
import {userPasswordRecoveryModule} from './user-password-recovery.js';
import {accountPasswordRecoveryModule,consumePasswordRecoveryToken,isPasswordRecoveryRoute} from './password-recovery.js';
import {accountActivationModule,consumeActivationToken,isActivationRoute} from './account-activation.js';
import {myAccountModule} from './my-account.js';
import {notificationModule} from './notifications.js';
import {overviewPage} from './overview.js';
import {loginPage,bindLoginPassword,initialPasswordAttributes,loginMfaStep} from './login.js';
import {openRecoveryRequest} from './password-recovery-request.js';
import {filterProfiles,profileRegistryRows,profileRegistryPage,profileRegistryForm} from './profiles.js';
import {directoryView,userDirectoryQuery,userDirectoryPage} from './users-directory.js';
import {publicationModule} from './publications.js';
import {shareIntakeModule,registerShareReceiver,clearLocalShares} from './share-intake.js';
import {consumeInstagramReturn,instagramConnectionStatus,instagramConnectionModule} from './meta.js';
const app=document.querySelector('#app');let me=null,runtime=null,csrf=null,pageData={},poll=null,events=null;
let activationToken=consumeActivationToken(window.location,window.history);
let recoveryToken=consumePasswordRecoveryToken(window.location,window.history);
let instagramReturn=consumeInstagramReturn(window.location,window.history);
async function refreshCsrf(){csrf=await(await fetch('/api/auth/csrf',{credentials:'same-origin',cache:'no-store'})).json();}
async function api(path,options={},quietUnauthorized=false){const headers=new Headers(options.headers||{});if(options.body&&!(options.body instanceof FormData)&&!(options.body instanceof URLSearchParams)&&!(options.body instanceof Blob)&&typeof options.body!=='string'){options.body=JSON.stringify(options.body);headers.set('Content-Type','application/json');}if(options.method&&options.method!=='GET'){if(!csrf)await refreshCsrf();headers.set(csrf.headerName,csrf.token);}const response=options.onProgress&&(options.body instanceof FormData||options.body instanceof Blob)?await uploadRequest('/api'+path,{...options,headers}):await fetch('/api'+path,{...options,headers,credentials:'same-origin',cache:'no-store'});if(response.status===401&&path!=='/auth/login'&&!quietUnauthorized){if(me)clearLocalShares();me=null;stopPoll();login('Sua sessão foi encerrada. Entre novamente.');throw Error('Sua sessão foi encerrada.');}if(response.status===403&&!options.reauthTried){const failureBody=await response.clone().json().catch(()=>({}));if(needsReauthentication(response.status,failureBody)){if(await requestReauthentication(api))return api(path,{...options,headers,reauthTried:true},quietUnauthorized);throw Error('Operação cancelada.');}}if(!response.ok){let detail,code;try{const b=await response.json();detail=b.detail||b.title;code=b.code;}catch{}const failure=Error(detail||`Não foi possível concluir a operação (${response.status}).`);failure.status=response.status;failure.code=code;throw failure;}if(response.status===204)return null;const responseText=await response.text();return responseText?JSON.parse(responseText):null;}
function uploadRequest(path,options){return new Promise((resolve,reject)=>{
  const xhr=new XMLHttpRequest();xhr.open(options.method||'POST',path);xhr.withCredentials=true;xhr.timeout=1800000;
  options.headers.forEach((value,key)=>xhr.setRequestHeader(key,value));
  xhr.upload.onprogress=event=>{if(event.lengthComputable)options.onProgress(Math.round(event.loaded/event.total*100));};
  xhr.onload=()=>resolve(new Response(xhr.status===204?null:xhr.responseText,{status:xhr.status,headers:{'Content-Type':xhr.getResponseHeader('Content-Type')||'application/json'}}));
  xhr.onerror=()=>reject(Error('A conexão falhou durante o upload. Confira o resultado na Central antes de tentar novamente.'));
  xhr.ontimeout=()=>reject(Error('O upload excedeu o tempo de espera. Confira o resultado na Central antes de tentar novamente.'));xhr.send(options.body);
});}
function stopPoll(){notifications.cleanup();if(events){events.close();events=null;}if(poll)clearInterval(poll);poll=null,events=null;}
async function start(){try{runtime=await api('/runtime');try{me=await api('/me',{},true);}catch{me=null;}if(isActivationRoute(location.hash)){await renderActivation();return;}if(isPasswordRecoveryRoute(location.hash)){await renderRecovery();return;}if(me){shell();await route();if(!me)return;if(instagramReturn){toast(instagramReturn);instagramReturn=null;}startPoll();}else{login(instagramReturn||'');instagramReturn=null;}}catch(e){app.innerHTML=`<div class="loading"><img class="brand-logo" src="/assets/brand/unifef-color.png" alt="UNIFEF" width="176" height="45"><h2>Não foi possível abrir a central</h2><p>${h(e.message)}</p><button class="btn" id="retry">Tentar novamente</button></div>`;document.querySelector('#retry').onclick=start;}}
function passwordAttributes(){return initialPasswordAttributes(runtime);}
function login(message=''){shareIntake.cleanup();account.cleanup();activation.cleanup();activationToken=null;recovery.cleanup();recoveryToken=null;stopPoll();document.querySelector('#modal')?.close();publications.reset();audit.cleanup();const setup=runtime?.needsSetup;app.innerHTML=loginPage(runtime,message);bindLoginPassword(document.querySelector('#login-form'));const loginForm=document.querySelector('#login-form'),mfa=loginMfaStep(loginForm);document.querySelector('[data-password-help]')?.addEventListener('click',()=>openRecoveryRequest({api,runtime:()=>runtime,active:()=>!me&&loginForm.isConnected}));document.querySelector('#login-form').onsubmit=async e=>{e.preventDefault();const form=e.target;const button=e.submitter;button.disabled=true;form.querySelector('.form-error').textContent='';const values=Object.fromEntries(new FormData(form));try{if(setup&&runtime.needsSetup){await api('/local-setup',{method:'POST',body:{...values,role:'MANAGEMENT'}});runtime.needsSetup=false;}await refreshCsrf();await api('/auth/login',{method:'POST',body:new URLSearchParams({username:values.username,password:values.password,otp:values.otp||''}),headers:{'Content-Type':'application/x-www-form-urlencoded'}});form.elements.password.value='';await refreshCsrf();me=await api('/me');location.hash=location.hash.startsWith('#/receive')?location.hash:'#/overview';shell();await route();startPoll();}catch(error){if(error.code==='MFA_REQUIRED')mfa.required();else form.querySelector('.form-error').textContent=error.message;}finally{values.password='';values.otp='';if(form.elements.otp)form.elements.otp.value='';button.disabled=false;}};}
function navItems(){return me.role==='MANAGEMENT'?[['overview','Visão geral','grid'],...(runtime?.institutionalApprovalRequired===true?[['approvals','Aprovações','approval']]:[['publications','Publicações','posts']]),['users','Usuários e permissões','users'],['courses','Cursos','course'],['profiles','Perfis Instagram','profiles'],['publications/agenda','Agenda','clock'],['publications/report','Relatório','posts'],['audit','Atividade','clock']]:me.role==='MARKETING'?[['overview','Visão geral','grid'],['publications','Publicações','posts'],['profiles','Perfis Instagram','profiles']]:[['publications','Minhas solicitações','posts'],['approvals','Para aprovar','approval'],['published','Publicados do curso','check']];}
function shell(){
  activation.cleanup();activationToken=null;recovery.cleanup();recoveryToken=null;
  const home=me.role==='COORDINATION'?'publications':'overview';
  app.innerHTML=`<div class="app-shell"><aside class="sidebar" id="app-sidebar"><a class="brand" href="#/${home}" aria-label="UniFEF Comunica — início"><img class="brand-logo brand-symbol" src="/assets/brand/unifef-symbol-transparent.svg" alt="UNIFEF" width="44" height="44"> UniFEF Comunica</a><div class="institution">Gestão de publicações</div><div class="central-label">${h(central(me.role))}</div><nav class="nav" aria-label="Navegação da central">${navItems().map(([path,label,glyph])=>`<a class="nav-link" href="#/${path}" data-nav="${path}">${icon(glyph)}${h(label)}</a>`).join('')}</nav><div class="sidebar-bottom"><strong>UNIFEF</strong>Centro Universitário<br>de Fernandópolis</div></aside><button class="nav-backdrop" aria-label="Fechar menu de navegação" tabindex="-1" hidden></button><div class="main-shell"><header class="topbar"><div class="breadcrumb"><button class="mobile-menu" aria-label="Abrir menu de navegação" aria-controls="app-sidebar" aria-expanded="false">${icon('menu')}</button><span class="topline-tag">UNIFEF</span><span class="separator" aria-hidden="true">/</span><strong>${h(central(me.role))}</strong></div><div class="person"><button class="notification-button" id="open-notifications" aria-label="Avisos">${icon('bell')}<span class="notice-count" data-notice-count hidden></span></button><button class="account-button" id="open-account" aria-label="Minha conta"><span class="avatar" aria-hidden="true">${h(initials(me.name))}</span><div><div class="person-name" title="${h(me.name)}">${h(me.name)}</div><div class="person-role">${h(roleName(me.role))}</div></div></button><button class="logout" title="Sair" aria-label="Sair">${icon('logout')}</button></div></header>${runtime.simulationEnabled?'<div class="workspace-banner"><span class="dot"></span>Simulação — sem envio ao Instagram</div>':''}<main class="content" id="content"></main></div></div>`;
  document.querySelector('#open-account').onclick=()=>{location.hash='#/account';};document.querySelector('#open-notifications').onclick=()=>notifications.open();notifications.refresh();
  document.querySelector('.logout').onclick=async()=>{if(!await publications.mayLeave())return;try{await api('/auth/logout',{method:'POST'});}finally{await clearLocalShares();me=null;csrf=null;location.hash='';login();}};
  document.querySelector('.mobile-menu').onclick=()=>setNavigationOpen(!document.querySelector('.sidebar').classList.contains('open'));
  document.querySelector('.nav-backdrop').onclick=()=>{setNavigationOpen(false);document.querySelector('.mobile-menu').focus();};
  setNavigationOpen(false);
}
function setNavigationOpen(open){
  const sidebar=document.querySelector('.sidebar');if(!sidebar)return;
  const mobile=window.matchMedia('(max-width:720px)').matches,isOpen=mobile&&open;
  sidebar.classList.toggle('open',isOpen);sidebar.inert=mobile&&!isOpen;
  document.querySelector('.main-shell').inert=isOpen;
  document.querySelector('.mobile-menu').setAttribute('aria-expanded',String(isOpen));
  document.querySelector('.nav-backdrop').hidden=!isOpen;
  if(isOpen)(sidebar.querySelector('.nav-link.active')||sidebar.querySelector('.nav-link'))?.focus();
}
function startPoll(){stopPoll();notifications.refresh();let ticks=0;events=new EventSource('/api/session/events');events.addEventListener('access-revoked',()=>{clearLocalShares();me=null;document.querySelector('#modal')?.close();login('Sua sessão foi encerrada. Entre novamente ou procure a Direção.');});poll=setInterval(async()=>{try{const fresh=await api('/me');if(!me)return;if(fresh.id!==me.id||fresh.role!==me.role){me=fresh;document.querySelector('#modal')?.close();location.hash='#/overview';shell();await route();}else{me=fresh;}if(++ticks%10===0)notifications.refresh();}catch{}},3000);}
function setContent(html){document.querySelector('#content').innerHTML=html;}
const notifications=notificationModule({api,me:()=>me,go:path=>{location.hash='#'+path;}});
const account=myAccountModule({api,me:()=>me,runtime:()=>runtime,view:setContent,active:()=>location.hash==='#/account',changedPassword:()=>{clearLocalShares();me=null;csrf=null;history.replaceState(history.state,'',location.pathname+location.search+'#/login');login('Senha alterada. Entre novamente com sua nova senha.');}});
const publications=publicationModule({api,me:()=>me,setContent,go:path=>{location.hash='#/'+path;},runtime:()=>runtime});
const shareIntake=shareIntakeModule({api,me:()=>me,setContent,go:path=>{location.hash='#/'+path;}});
const audit=auditModule({api,me:()=>me,setContent,active:()=>location.hash==='#/audit'});
const instagramConnections=instagramConnectionModule({api,me:()=>me,refreshProfiles:()=>profiles()});
const userInvitations=userInvitationModule({api,me:()=>me,refreshUsers:users});
const userRecovery=userPasswordRecoveryModule({api,me:()=>me,runtime:()=>runtime});
const activation=accountActivationModule({api,me:()=>me,runtime:()=>runtime,active:()=>isActivationRoute(location.hash),view:html=>{app.innerHTML=html;},
  signOut:async()=>{await api('/auth/logout',{method:'POST'});await clearLocalShares();me=null;csrf=null;stopPoll();},
  openLogin:()=>{activationToken=null;activation.cleanup();if(me){location.hash=me.role==='COORDINATION'?'#/publications':'#/overview';shell();route();startPoll();}else{history.replaceState(history.state,'',location.pathname+location.search+'#/login');login();}}
});
const recovery=accountPasswordRecoveryModule({api,me:()=>me,runtime:()=>runtime,active:()=>isPasswordRecoveryRoute(location.hash),view:html=>{app.innerHTML=html;},
  signOut:async()=>{await api('/auth/logout',{method:'POST'});await clearLocalShares();me=null;csrf=null;stopPoll();},
  openLogin:()=>{recoveryToken=null;recovery.cleanup();if(me){location.hash=me.role==='COORDINATION'?'#/publications':'#/overview';shell();route();startPoll();}else{history.replaceState(history.state,'',location.pathname+location.search+'#/login');login();}}
});
async function renderRecovery(){activation.cleanup();activationToken=null;stopPoll();document.querySelector('#modal')?.close();publications.cleanup();audit.cleanup();shareIntake.cleanup();await recovery.render(recoveryToken);}
async function renderActivation(){recovery.cleanup();recoveryToken=null;stopPoll();document.querySelector('#modal')?.close();publications.cleanup();audit.cleanup();shareIntake.cleanup();await activation.render(activationToken);}

async function route(){if(isPasswordRecoveryRoute(location.hash)){if(location.hash!=='#/recover-password')recoveryToken=consumePasswordRecoveryToken(window.location,window.history);await renderRecovery();return;}if(isActivationRoute(location.hash)){const incoming=consumeActivationToken(window.location,window.history);if(incoming)activationToken=incoming;await renderActivation();return;}activation.cleanup();activationToken=null;recovery.cleanup();recoveryToken=null;if(!me){login();return;}if(!document.querySelector('#content')){shell();startPoll();}publications.cleanup();audit.cleanup();shareIntake.cleanup();const path=(location.hash||'#/overview').replace(/^#\//,'');const root=path.split('/')[0];if(me.role==='COORDINATION'&&!['publications','approvals','published','account'].includes(root)){location.hash='#/publications';return;}if(root!=='account')account.cleanup();setNavigationOpen(false);document.querySelectorAll('[data-nav]').forEach(a=>{const active=a.dataset.nav===root||a.dataset.nav===path;a.classList.toggle('active',active);if(active)a.setAttribute('aria-current','page');else a.removeAttribute('aria-current');});try{if(root==='account')await account.render();else if(root==='receive')await shareIntake.render(path);else if(root==='overview')await overview();else if(root==='profiles')await profiles();else if(root==='users')await users();else if(root==='audit')await audit.render();else if(root==='courses')await coursePage();else if(root==='publications'||root==='approvals'||root==='published')await publications.render(path);else location.hash='#/overview';}catch(e){if(me)setContent(`<div class="error-state"><h2>Não foi possível abrir esta página</h2><p class="muted">${h(e.message)}</p><a class="btn" href="#/overview">Voltar ao início</a></div>`);}}
async function overview(){
  const viewer=me;
  const result=await api('/publications?size=100');
  if(!me||me.id!==viewer.id||me.role!==viewer.role||!['','#/overview'].includes(location.hash))return;
  setContent(overviewPage(me,result,runtime));
}
async function users(view='TEAM'){
  const viewer=me,selected=directoryView(view);
  if(viewer?.role!=='MANAGEMENT')return;
  const generation=pageData.userDirectoryGeneration=(pageData.userDirectoryGeneration||0)+1;
  const [people,registeredCourses]=await Promise.all([api(userDirectoryQuery(selected)),api('/courses?size=100')]);
  if(generation!==pageData.userDirectoryGeneration||!me||me.id!==viewer.id||me.role!=='MANAGEMENT'||location.hash!=='#/users')return;
  const rows=people.content,courses=registeredCourses.content;
  pageData.userDirectoryView=selected;
  pageData.users=rows;pageData.courses=courses;
  setContent(userDirectoryPage(me,rows,courses,selected));
  document.querySelector('#user-directory').onchange=event=>{void users(event.target.value).catch(error=>{if(me)toast(error.message);});};
  document.querySelector('#new-user').onclick=newUser;
  document.querySelector('#user-search').oninput=e=>document.querySelectorAll('[data-search]').forEach(row=>row.classList.toggle('hidden',!row.dataset.search.includes(e.target.value.toLowerCase())));
  document.querySelectorAll('[data-user]').forEach(button=>button.onclick=()=>editUser(rows.find(u=>u.id===button.dataset.user)));
}
function newUser(){userInvitations.create(pageData.courses);}
function editUser(user){const management=me.role==='MANAGEMENT';const dialog=modal(user.name,`<p class="muted">${h(roleName(user.role))} · ${h(user.username)}</p>${user.activationPending?'<p class="muted">Aguardando primeiro acesso.</p>':''}${user.activationPending&&user.active?'<button class="btn small" type="button" data-reissue>Gerar novo link de ativação</button>':''}${management&&user.active&&!user.activationPending?'<button class="btn small" type="button" data-password-recovery>Recuperar senha</button>':''}${user.role==='MARKETING'?`<label class="check"><input type="checkbox" name="canPublish" ${user.canPublish?'checked':''}> Publicação e agendamento</label><p class="muted">Sem essa permissão, a pessoa continua com acesso.</p>`:''}${management&&user.role==='COORDINATION'?`<label>Cursos vinculados</label><div class="checkbox-group">${pageData.courses.map(c=>`<label class="check"><input type="checkbox" name="course" value="${c.id}" ${user.courseIds.includes(c.id)?'checked':''}>${h(c.name)}</label>`).join('')}</div>`:''}${management?`<p class="muted">Desativar o acesso encerra as sessões.</p><label class="check"><input type="checkbox" name="active" ${user.active?'checked':''}> Acesso ao sistema ativo</label>`:''}`,async form=>{if(user.role==='MARKETING')await api(`/users/${user.id}/publishing-permissions`,{method:'PATCH',body:{canPublish:form.elements.canPublish.checked}});if(management&&user.role==='COORDINATION')await api(`/users/${user.id}/courses`,{method:'PUT',body:{courseIds:[...form.querySelectorAll('[name=course]:checked')].map(c=>c.value)}});if(management&&form.elements.active.checked!==user.active)await api(`/users/${user.id}/status`,{method:'PATCH',body:{active:form.elements.active.checked}});toast('Permissões atualizadas.');await users();});dialog.querySelector('[data-reissue]')?.addEventListener('click',()=>userInvitations.reissue(user.id));dialog.querySelector('[data-password-recovery]')?.addEventListener('click',()=>userRecovery.issue(user));}
async function coursePage(){const rows=(await api('/courses?size=100')).content;setContent(heading('Cursos','',`<button class="btn primary" id="new-course">${icon('plus')}Novo curso</button>`)+`${rows.length?`<section class="panel flush"><table class="data-table"><thead><tr><th>Curso</th><th>Situação</th></tr></thead><tbody>${rows.map(c=>`<tr><td><div class="primary-cell"><span class="avatar square">${icon('course')}</span><strong>${h(c.name)}</strong></div></td><td>${pill(c.active?'Ativo':'Inativo',c.active?'green':'')}</td></tr>`).join('')}</tbody></table></section>`:`<section class="panel">${empty('Nenhum curso cadastrado','','','course')}</section>`}`);document.querySelector('#new-course').onclick=()=>modal('Novo curso',field('Nome do curso','name','text','','required maxlength="150"'),async form=>{await api('/courses',{method:'POST',body:{name:form.elements.name.value}});toast('Curso cadastrado.');await coursePage();},'Cadastrar curso');}
async function profiles(){
  const viewer=me;
  const page=pageData.profilePage||0;
  const [registered,courses,configuration]=await Promise.all([
    api('/instagram-accounts?size=100&sort=type,desc&sort=displayName,asc&page='+page),api('/courses?size=100'),
    api('/meta/instagram/config').catch(error=>{if(error.status===404)return{enabled:false};throw error;})
  ]);
  if(!me||me.id!==viewer.id||me.role!==viewer.role||location.hash!=='#/profiles')return;
  const rows=registered.content,management=me.role==='MANAGEMENT',enabled=configuration.enabled===true;
  pageData.profiles=rows;pageData.courses=courses.content;
  setContent(profileRegistryPage(me,registered,configuration,runtime));
  let query='',type='ALL';
  const draw=()=>{
    const selected=filterProfiles(rows,query,type,courses.content);
    document.querySelector('#profile-rows').innerHTML=profileRegistryRows(selected,management,courses.content,!rows.length&&registered.first!==false&&registered.last!==false);
    document.querySelector('#profile-count').textContent=`${selected.length} ${selected.length===1?'perfil exibido':'perfis exibidos'}`;
    if(!management)return;
    document.querySelectorAll('[data-profile]').forEach(button=>button.onclick=()=>profileForm(rows.find(profile=>profile.id===button.dataset.profile)));
    document.querySelectorAll('[data-connection]').forEach(button=>button.onclick=async()=>{
      button.disabled=true;
      try{await instagramConnections.open(rows.find(profile=>profile.id===button.dataset.connection),enabled);}
      catch(error){if(me)toast(error.message);}
      finally{button.disabled=false;}
    });
  };
  document.querySelector('#new-profile')?.addEventListener('click',()=>profileForm());
  document.querySelector('#profile-search').oninput=event=>{query=event.target.value;draw();};
  document.querySelectorAll('[data-profile-type]').forEach(button=>button.onclick=()=>{
    type=button.dataset.profileType;
    document.querySelectorAll('[data-profile-type]').forEach(other=>{other.classList.toggle('active',other===button);other.setAttribute('aria-pressed',String(other===button));});draw();
  });
  document.querySelector('#profiles-previous')?.addEventListener('click',()=>{pageData.profilePage=Math.max(0,(registered.number||0)-1);profiles();});
  document.querySelector('#profiles-next')?.addEventListener('click',()=>{pageData.profilePage=(registered.number||0)+1;profiles();});
  draw();
}
function profileForm(profile){
  const body=profileRegistryForm(me,profile,pageData.courses);
  if(!body)return;
  const viewerId=me.id,viewerRole=me.role;
  const dialog=modal(profile?'Gerenciar perfil':'Cadastrar perfil',body,async form=>{
    if(!me||me.id!==viewerId||me.role!==viewerRole)throw Error('Sua sessão mudou. Abra o cadastro novamente.');
    const values=Object.fromEntries(new FormData(form));
    if(profile){
      const updated=await api(`/instagram-accounts/${profile.id}`,{method:'PUT',body:{username:values.username,displayName:values.displayName,version:profile.version}});
      if(form.elements.active.checked!==profile.active)await api(`/instagram-accounts/${profile.id}/status`,{method:'PATCH',body:{active:form.elements.active.checked,version:updated.version}});
    }else await api('/instagram-accounts',{method:'POST',body:{...values,courseId:values.type==='COURSE'?values.courseId:null}});
    toast('Perfil salvo.');await profiles();
  });
  const type=dialog.querySelector('#type');
  if(type)type.onchange=()=>dialog.querySelector('#profile-course').classList.toggle('hidden',type.value==='INSTITUTIONAL');
}
let acceptedHash=location.hash;window.addEventListener('hashchange',async()=>{const destination=location.hash;if(!await publications.mayLeave()){history.replaceState(history.state,'',location.pathname+location.search+acceptedHash);return;}acceptedHash=destination;await route();});registerShareReceiver();start();

window.matchMedia('(max-width:720px)').addEventListener('change',()=>setNavigationOpen(false));
document.addEventListener('keydown',event=>{if(event.key==='Escape'&&document.querySelector('.sidebar.open')){setNavigationOpen(false);document.querySelector('.mobile-menu')?.focus();}});


