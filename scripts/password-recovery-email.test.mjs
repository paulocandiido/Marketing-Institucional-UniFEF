import test from 'node:test';
import assert from 'node:assert/strict';
import {loginPage,loginMfaStep} from '../src/main/resources/static/assets/login.js';
import {recoveryRequestMarkup} from '../src/main/resources/static/assets/password-recovery-request.js';
import {recoveryIssueForm,userPasswordRecoveryModule} from '../src/main/resources/static/assets/user-password-recovery.js';
test('login has no optional verification toggle and MFA remains hidden until password succeeds',()=>{
  const html=loginPage({needsSetup:false});assert.ok(!html.includes('<details'));assert.ok(!html.includes('Código de verificação'));
  assert.match(html,/<section data-login-factor hidden>/);assert.match(html,/data-password-help/);
  const setup=loginPage({needsSetup:true});assert.ok(!setup.includes('data-login-factor'));
});
test('MFA challenge is a separate step and back erases password and code',()=>{
  const factor={hidden:true},credentials={hidden:false},title={textContent:'Acesse sua conta'},back={addEventListener:(event,callback)=>back.click=callback};
  const form={dataset:{},elements:{otp:{value:'',required:false,focus(){}},password:{value:'secret',focus(){}}},querySelector:key=>({'[data-login-factor]':factor,'[data-login-credentials]':credentials,'#login-title':title,'[data-mfa-back]':back})[key]};
  const step=loginMfaStep(form);step.required();assert.equal(factor.hidden,false);assert.equal(credentials.hidden,true);assert.equal(form.elements.otp.required,true);assert.equal(title.textContent,'Confirme seu acesso');
  form.elements.otp.value='123456';back.click();assert.equal(form.elements.password.value,'');assert.equal(form.elements.otp.value,'');assert.equal(factor.hidden,true);assert.equal(credentials.hidden,false);assert.equal(form.elements.otp.required,false);
});
test('login recovery only directs the person to Direction, without a public request form',()=>{
  const html=recoveryRequestMarkup();assert.match(html,/Procure a Direção/);assert.match(html,/uma hora/);
  assert.ok(!html.includes('<input'));assert.ok(!html.includes('<form'));assert.match(html,/chave de emergência/);
});
test('Direction can choose registered email or copy, and cannot enter another recipient',()=>{
  const person={name:'Pessoa',username:'pessoa',email:'<destino>@example.invalid'};
  const enabled=recoveryIssueForm(person,true);assert.match(enabled,/value="email"/);assert.match(enabled,/value="copy"/);assert.match(enabled,/&lt;destino&gt;@example.invalid/);
  assert.ok(!enabled.includes('<input'));assert.ok(!enabled.includes('type="password"'));
  const disabled=recoveryIssueForm(person);assert.ok(!disabled.includes('name="delivery"'));assert.doesNotMatch(disabled,/Enviar ao e-mail/);
  assert.match(disabled,/Confirme a identidade/);assert.match(disabled,/uso único/);assert.match(disabled,/uma hora/);
});

for(const delivery of ['email','copy'])test(`Direction submits the ${delivery} action and reports its actual result`,async()=>{
  const oldDocument=globalThis.document,oldWindow=globalThis.window;let current;
  function dialog(){const handlers=[];return {open:false,isConnected:true,form:{elements:{delivery:{value:delivery}}},error:{textContent:''},copy:{},
    setAttribute(){},querySelector:key=>key==='form'?current.form:key==='.modal-error'?current.error:current.copy,querySelectorAll:()=>[],
    replaceWith:next=>{current=next;},contains:()=>true,addEventListener:(name,callback)=>{if(name==='close')handlers.push(callback);},
    showModal(){this.open=true;},close(){this.open=false;for(const callback of handlers)callback();}};}
  current=dialog();globalThis.document={querySelector:()=>current,createElement:dialog};globalThis.window={location:{origin:'https://central.example.invalid'}};
  const calls=[];const person={id:'target',name:'Pessoa',username:'pessoa',email:'pessoa@example.invalid',active:true};
  try{
    userPasswordRecoveryModule({me:()=>({id:'direction',role:'MANAGEMENT'}),runtime:()=>({passwordRecoveryEmailEnabled:true}),api:async(path,options)=>{calls.push({path,options});return {recoveryPath:'/#/recover-password?token='+'x'.repeat(43),expiresAt:'2026-11-08T18:00:00Z'};}}).issue(person);
    const editing=current;await editing.form.onsubmit({preventDefault(){},submitter:{disabled:false},target:editing.form});
    assert.equal(calls.length,1);assert.equal(calls[0].path,`/users/target/password-recovery${delivery==='email'?'/email':''}`);
    assert.deepEqual(calls[0].options.body,{});assert.match(current.innerHTML,delivery==='email'?/Envio solicitado/:/Link de recuperação pronto/);
    if(delivery==='email')assert.ok(!current.innerHTML.includes('token='));
  }finally{globalThis.document=oldDocument;globalThis.window=oldWindow;}
});
