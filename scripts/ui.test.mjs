import test from 'node:test';
import assert from 'node:assert/strict';
import {overall,h,preview,status,userAssignment,mediaThumbnail,formatName,videoOrientation,bindVideoMetadata,imageFrameRatio,bindImageMetadata,isVideo} from '../src/main/resources/static/assets/ui.js';
import {instagramAuthorizationUrl,instagramReturnMessage,consumeInstagramReturn,instagramConnectionStatus,instagramConnectionDetails} from '../src/main/resources/static/assets/meta.js';
import {publicationModes,publicationCandidates,publicationConfirmation,instagramPublicationPermalink,publicationReceipt,publicationDelivery,publicationEditorMode,publicationEditorFormat,publicationNextStep} from '../src/main/resources/static/assets/publication-controls.js';
import {auditDefaultDates,auditPeriodDates,auditQuery,auditPeople,auditPersonOptions,auditRows,auditModule} from '../src/main/resources/static/assets/audit.js';
import {overviewPage} from '../src/main/resources/static/assets/overview.js';
import {filterProfiles,profileInitials,profileRegistryRows,profileRegistryPage,profileRegistrationAllowed,profileRegistryForm} from '../src/main/resources/static/assets/profiles.js';
import {directoryView,userDirectoryQuery,userDirectoryPage} from '../src/main/resources/static/assets/users-directory.js';
import {loginPage,initialPasswordAttributes} from '../src/main/resources/static/assets/login.js';
import {invitationLink,invitationForm,userInvitationModule} from '../src/main/resources/static/assets/user-invitations.js';
import {consumeActivationToken,isActivationRoute,activationForm,accountActivationModule} from '../src/main/resources/static/assets/account-activation.js';
import {consumePasswordRecoveryToken,isPasswordRecoveryRoute,passwordRecoveryForm,accountPasswordRecoveryModule} from '../src/main/resources/static/assets/password-recovery.js';
import {recoveryLink,recoveryIssueForm,userPasswordRecoveryModule} from '../src/main/resources/static/assets/user-password-recovery.js';
import {accountPage,myAccountModule} from '../src/main/resources/static/assets/my-account.js';
import {notificationItems} from '../src/main/resources/static/assets/notifications.js';
import {reconciliationEvidence} from '../src/main/resources/static/assets/real-reconciliation.js';
import {publicationUploadError,publicationVideoAccept,publicationVideoType,publicationProblemText} from '../src/main/resources/static/assets/publication-controls.js';
const publication=statuses=>({destinations:statuses.map(status=>({status}))});

test('listagem da equipe é padrão e contas técnicas exigem seleção explícita',()=>{
  assert.equal(userDirectoryQuery(),'/users?size=100&directory=TEAM');
  assert.equal(userDirectoryQuery('TECHNICAL'),'/users?size=100&directory=TECHNICAL');
  assert.equal(directoryView('ALL'),'TEAM');
  const html=userDirectoryPage({role:'MANAGEMENT'},[]);
  assert.match(html,/value="TEAM" selected/);assert.match(html,/Nenhum usuário cadastrado/);
  assert.ok(!html.includes('paulo.candido'));
  assert.match(userDirectoryPage({role:'MANAGEMENT'},[],[],'TECHNICAL'),/value="TECHNICAL" selected/);
  for(const person of [null,{role:'MARKETING'},{role:'COORDINATION'}])assert.equal(userDirectoryPage(person,[]),'');
});

test('conta técnica mantém gestão e situação reais, com dados escapados',()=>{
  const person={id:'"/><script>',name:'<img onerror=x>',username:'<owner>',role:'MANAGEMENT',active:false,courseIds:[]};
  const html=userDirectoryPage({role:'MANAGEMENT'},[person],[],'TECHNICAL');
  assert.match(html,/Gerenciar/);assert.match(html,/Acesso revogado/);
  assert.match(html,/&lt;owner&gt;/);assert.ok(!html.includes('<script>'));assert.ok(!html.includes('<img'));
});

test('Reels aceita arquivos acima de 50 MB até 1 GB e conserva o limite das imagens',()=>{
  for(const size of [60*1024*1024,256*1024*1024,1_000_000_000]){
    assert.equal(publicationUploadError('REEL',{name:'camera.MP4',type:'video/mp4',size}),null);
  }
  for(const size of [0,1_000_000_001,NaN,Infinity]){
    assert.match(publicationUploadError('REEL',{name:'camera.mp4',size}),/1 GB/);
  }
  assert.match(publicationUploadError('REEL',{name:'file.exe',size:100}),/MP4/);
  assert.equal(publicationUploadError('POST',{name:'photo.png',type:'image/png',size:8*1024*1024}),null);
  assert.match(publicationUploadError('POST',{type:'image/png',size:8*1024*1024+1}),/8 MB/);
});
test('Reels aceita os formatos de câmera e gravação que serão convertidos ao salvar',()=>{
  for(const extension of ['MP4','MOV','m4v','AVI','mkv','webm','wmv']){
    const file={name:'camera.'+extension,type:'application/octet-stream',size:80*1024*1024};
    assert.equal(publicationUploadError('REEL',file),null);
    assert.ok(publicationVideoAccept.includes('.'+extension.toLowerCase()));
    assert.ok(isVideo({contentType:publicationVideoType(file)}));
  }
  assert.ok(publicationUploadError('REEL',{name:'playlist.m3u8',size:1024}));
  assert.ok(publicationUploadError('REEL',{name:'clip.avi',size:1_000_000_001}));
});
test('prévia do original que o navegador não reproduz orienta salvar para converter',()=>{
  const html=preview({format:'REEL',media:[{url:'blob:local',contentType:'video/x-msvideo',file:{name:'camera.avi'}}]});
  assert.ok(html.includes('data-convert-on-save="true"'));
  const events={},label={textContent:''};
  const video={readyState:0,dataset:{convertOnSave:'true'},addEventListener:(event,fn)=>{events[event]=fn;}};
  bindVideoMetadata({querySelectorAll:()=>[video],querySelector:()=>label});events.error();
  assert.ok(label.textContent.includes('após salvar'));assert.ok(label.textContent.includes('convertido automaticamente'));
});

test('minha conta exibe identidade sem campos para escolher papel ou permissões',()=>{
  const person={name:'<Pessoa>',username:'ana',email:'ana@example.invalid',role:'MARKETING',courseIds:[]};
  const html=accountPage(person,[],{localDemo:false});
  assert.ok(html.includes('&lt;Pessoa&gt;'));assert.ok(html.includes('ana@example.invalid'));
  assert.ok(html.includes('name="currentPassword"'));assert.ok(html.includes('autocomplete="current-password"'));assert.ok(html.includes('autocomplete="new-password"'));
  assert.ok(!html.includes('name="role"'));assert.ok(!html.includes('name="canPublish"'));assert.ok(!html.includes('id="emergency-key"'));
});
test('minha conta mostra apenas os cursos vinculados e a chave somente para Direção',()=>{
  const p={name:'Pessoa',username:'pessoa',email:'p@example.invalid',role:'COORDINATION',courseIds:['a']};
  const html=accountPage(p,[{id:'a',name:'Curso A'},{id:'b',name:'Curso B'}],{localDemo:true});
  assert.ok(html.includes('Curso A'));assert.ok(!html.includes('Curso B'));assert.ok(html.includes('minlength="4"'));
  assert.ok(accountPage({...p,role:'MANAGEMENT'},[],{}).includes('Chave de emergência'));
});
test('minha conta descarta consulta atrasada depois da navegação',async()=>{
  let resolve,views=[];const person={id:'1',role:'COORDINATION'};
  const module=myAccountModule({me:()=>person,active:()=>true,view:h=>views.push(h),api:()=>new Promise(r=>{resolve=r;})});
  const pending=module.render();module.cleanup();resolve({content:[]});await pending;assert.equal(views.length,0);
});
test('avisos apresentam mensagens escapadas, ação clara e paginação sem total inventado',()=>{
  const html=notificationItems({items:[{key:'a'.repeat(32),publicationId:'id',title:'<Conteúdo>',username:'curso',message:'Pedido para aprovar'}],hasMore:true});
  assert.ok(html.includes('&lt;Conteúdo&gt;'));assert.ok(html.includes('@curso'));assert.ok(html.includes('Marcar como lido'));assert.ok(html.includes('carregar os próximos'));
  assert.ok(notificationItems({items:[],hasMore:false}).includes('Nenhum aviso novo'));
});
test('aviso operacional não é apresentado como perfil Instagram',()=>{
  const html=notificationItems({items:[{key:'b'.repeat(32),publicationId:null,title:'Proteção dos dados',username:'',message:'Backup atrasado'}],hasMore:false});
  assert.ok(html.includes('Backup atrasado'));assert.ok(!html.includes('@'));
});
test('reconciliação pede conferência humana e não sugere novo envio',()=>{
  const proof={username:'curso',format:'REEL',publishedAt:'2026-10-30T12:00:00Z',caption:'<Legenda>',permalink:'https://www.instagram.com/reel/TESTE/'};
  const html=reconciliationEvidence(proof);assert.ok(html.includes('&lt;Legenda&gt;'));assert.ok(html.includes('name="reviewed" required'));assert.ok(html.includes('pattern="CONFIRMAR"'));
  assert.ok(html.includes('Não publica nem repete'));assert.ok(html.includes('noopener noreferrer'));
  assert.throws(()=>reconciliationEvidence({...proof,permalink:'https://outro.example/TESTE/'}));
});

test('recuperação monta somente link local da rota correta e origem HTTP(S)',()=>{
  const path='/#/recover-password?token='+'x'.repeat(43);
  assert.equal(recoveryLink(path,'https://central.example.invalid'), 'https://central.example.invalid'+path);
  for(const bad of ['//#/recover-password?token='+'x'.repeat(43),'https://outro.example.invalid', '/#/activate?token='+'x'.repeat(43)])assert.throws(()=>recoveryLink(bad,'https://central.example.invalid'));
  assert.throws(()=>recoveryLink(path,'javascript:alert(1)'));
  assert.throws(()=>recoveryLink(path,'https://user:password@central.example.invalid'));
});
test('recuperação remove segredo do fragmento e rejeita duplicação ou token inválido',()=>{
  for(const suffix of ['x'.repeat(43),'curto','x'.repeat(43)+'&token='+'y'.repeat(43)]){
    const location={hash:'#/recover-password?token='+suffix,pathname:'/',search:''};let rewritten=null;
    const token=consumePasswordRecoveryToken(location,{state:null,replaceState:(_state,_title,url)=>{rewritten=url;}});
    assert.equal(rewritten,'/#/recover-password');assert.equal(token,suffix==='x'.repeat(43)?suffix:null);
  }
  assert.ok(isPasswordRecoveryRoute('#/recover-password?token=x'));
  assert.ok(!isPasswordRecoveryRoute('#/recover-password-extra'));assert.ok(!isPasswordRecoveryRoute('#/activate'));
});
test('formulário de recuperação pede nova senha sem conceder área ou publicar',()=>{
  const html=passwordRecoveryForm({name:'<script>',username:'pessoa&teste'},{localDemo:false});
  assert.ok(html.includes('Redefina sua senha'));assert.ok(html.includes('Salvar nova senha'));
  assert.ok(html.includes('&lt;script&gt;'));assert.ok(html.includes('pessoa&amp;teste'));
  assert.ok(html.includes('name="passwordConfirmation"'));assert.ok(html.includes('minlength="8"'));
  assert.ok(!html.includes('name="role"'));assert.ok(!html.includes('name="canPublish"'));assert.ok(!html.includes('type="email"'));
});
test('emissão informa duração e sessões sem pedir senha ao gestor',()=>{
  const html=recoveryIssueForm({name:'<Ana>',username:'ana'});
  assert.ok(html.includes('&lt;Ana&gt;'));assert.ok(html.includes('uma hora'));assert.ok(html.includes('sessões antigas'));
  assert.ok(!html.includes('<input'));assert.ok(!html.includes('type="password"'));
});
test('somente Direção pode iniciar emissão na interface, para conta ativa já ativada',()=>{
  let calls=0;
  for(const role of ['MARKETING','COORDINATION'])userPasswordRecoveryModule({me:()=>({role}),api:()=>{calls++;}}).issue({active:true,activationPending:false});
  const module=userPasswordRecoveryModule({me:()=>({role:'MANAGEMENT'}),api:()=>{calls++;}});
  module.issue({active:false});module.issue({active:true,activationPending:true});assert.equal(calls,0);
});
test('resposta atrasada de recuperação não sobrescreve outra página',async()=>{
  const oldDocument=globalThis.document;globalThis.document={querySelector:()=>null};
  let resolve,views=[];
  const module=accountPasswordRecoveryModule({me:()=>null,active:()=>true,view:html=>views.push(html),api:()=>new Promise(r=>{resolve=r;})});
  try{const pending=module.render('x'.repeat(43));module.cleanup();resolve({name:'Ana',username:'ana'});await pending;assert.equal(views.length,1);}
  finally{globalThis.document=oldDocument;}
});
test('login oferece orientação de recuperação apenas para central já preparada',()=>{
  assert.ok(loginPage({needsSetup:false}).includes('Esqueci minha senha'));
  assert.ok(!loginPage({needsSetup:true}).includes('Esqueci minha senha'));
});
test('troca na interface confirma senha, limpa campos e pede login normal',async()=>{
  const oldDocument=globalThis.document,button={disabled:false},error={textContent:''};
  const input={value:'nova-senha-ficticia-teste',type:'password'},confirmation={value:'diferente'};
  const toggle={addEventListener:()=>{}};
  const form={elements:{password:input,passwordConfirmation:confirmation},querySelector:selector=>selector==='[type="submit"]'?button:selector==='.form-error'?error:selector==='#password'?input:toggle};
  const back={addEventListener:()=>{}};globalThis.document={querySelector:selector=>selector==='#activation-form'?form:back};
  let views=[],writes=[];
  const module=accountPasswordRecoveryModule({me:()=>null,runtime:()=>({localDemo:false}),active:()=>true,view:html=>views.push(html),openLogin:()=>{},
    api:async(path,options)=>{if(path.endsWith('/inspect'))return {name:'Pessoa',username:'pessoa'};writes.push({path,body:options.body});}});
  try{
    await module.render('x'.repeat(43));await form.onsubmit({preventDefault:()=>{}});assert.equal(writes.length,0);assert.equal(error.textContent,'As senhas não conferem.');
    confirmation.value=input.value;await form.onsubmit({preventDefault:()=>{}});
    assert.equal(writes.length,1);assert.equal(writes[0].path,'/password-recovery');assert.equal(writes[0].body.token,'x'.repeat(43));
    assert.equal(input.value,'');assert.equal(confirmation.value,'');assert.ok(views.at(-1).includes('Senha redefinida'));assert.ok(views.at(-1).includes('sessões anteriores foram encerradas'));
  }finally{globalThis.document=oldDocument;}
});

test('convite usa somente caminho local de ativação e origem HTTP(S) sem credenciais',()=>{
  const path='/#/activate?token='+'x'.repeat(43);
  assert.equal(invitationLink(path,'https://central.example.invalid'), 'https://central.example.invalid'+path);
  for(const wrong of ['https://outro.example.invalid', '//outro.example.invalid','/#/activate?token=curto'])assert.throws(()=>invitationLink(wrong,'https://central.example.invalid'));
  assert.throws(()=>invitationLink(path,'javascript:alert(1)'));
  assert.throws(()=>invitationLink(path,'https://person:credential@example.invalid'));
});
test('token de ativação sai imediatamente da URL sem ser movido para a consulta HTTP',()=>{
  const location={hash:'#/activate?token='+'x'.repeat(43),pathname:'/',search:''};let replaced='';
  const history={state:null,replaceState:(_state,_title,value)=>{replaced=value;}};
  assert.equal(consumeActivationToken(location,history),'x'.repeat(43));assert.equal(replaced,'/#/activate');
  assert.ok(!replaced.includes('token'));assert.ok(isActivationRoute('#/activate'));
  assert.ok(!isActivationRoute('#/publications/activate'));
});
test('links incompletos ou com tokens duplicados não selecionam uma conta',()=>{
  for(const hash of ['#/activate','#/activate?token=bad','#/activate?token='+'x'.repeat(43)+'&token='+'y'.repeat(43)]){
    assert.equal(consumeActivationToken({hash,pathname:'/',search:''},{replaceState:()=>{}}),null);
  }
  assert.equal(consumeActivationToken({hash:'#/login'},{replaceState:()=>assert.fail('Não deve alterar outra rota')}),null);
});
test('cadastro por convite não pede senha à Direção e apresenta somente cursos ativos',()=>{
  const html=invitationForm([{id:'a',name:'Ativo <img>',active:true},{id:'b',name:'Inativo',active:false}]);
  assert.ok(!html.includes('name="password"'));assert.ok(html.includes('Ativo &lt;img&gt;'));
  assert.ok(!html.includes('Inativo'));assert.ok(html.includes('name="canPublish"'));
  assert.ok(html.includes('value="MANAGEMENT"'));assert.ok(html.includes('value="COORDINATION"'));
});
test('usuário de acesso aceita nome e sobrenome com espaço no formulário',()=>{
  const html=invitationForm();
  const input=html.match(/<input[^>]*name="username"[^>]*>/)?.[0];
  assert.ok(input);
  const pattern=new RegExp('^(?:'+input.match(/pattern="([^"]+)"/)[1]+')$','v');
  for(const name of ['Guilherme Moraes','  Guilherme   Moraes  ','paulo.candido','user_123-test'])assert.ok(pattern.test(name));
  for(const name of ['Nome\tSobrenome','Nome\nSobrenome','<script>','a'.repeat(101)])assert.ok(!pattern.test(name));
  assert.ok(input.includes('maxlength="100"'));
  assert.ok(input.includes('autocapitalize="none"'));
});
test('ativação confirma senha, escapa identidade e não permite escolher área ou permissões',()=>{
  const html=activationForm({name:'<script>teste</script>',username:'<img>'},{localDemo:false});
  assert.ok(html.includes('&lt;script&gt;'));assert.ok(!html.includes('<script>'));
  assert.ok(html.includes('passwordConfirmation'));assert.ok(html.includes('autocomplete="new-password"'));
  assert.ok(html.includes('minlength="8"'));assert.ok(!html.includes('name="role"'));assert.ok(!html.includes('name="canPublish"'));
});
test('Marketing e Coordenação não iniciam emissão de convites na interface',()=>{
  for(const role of ['MARKETING','COORDINATION']){
    let calls=0;const module=userInvitationModule({me:()=>({role}),api:()=>{calls++;},refreshUsers:()=>{}});
    module.create([]);module.reissue('id');assert.equal(calls,0);
  }
});
test('resposta atrasada de ativação não substitui a página depois de sair do fluxo',async()=>{
  let resolve,html='';const response=new Promise(done=>{resolve=done;});
  const module=accountActivationModule({me:()=>null,runtime:()=>({}),active:()=>true,view:value=>{html=value;},api:()=>response});
  const task=module.render('x'.repeat(43));module.cleanup();resolve({name:'Pessoa',username:'pessoa'});await task;
  assert.ok(!html.includes('activation-form'));assert.ok(!html.includes('Pessoa'));
});

test('login pessoal preserva campos e autocomplete sem oferecer seleção de área ou criação de acesso',()=>{
  const html=loginPage({localDemo:true,needsSetup:false});
  assert.ok(html.includes('name="username"'));assert.ok(html.includes('autocomplete="username"'));
  assert.ok(html.includes('type="password" required autocomplete="current-password"'));
  assert.ok(!html.includes('name="role"'));assert.ok(!html.includes('name="email"'));
  assert.ok(!html.includes('Criar meu acesso'));assert.ok(html.includes('Nenhum conteúdo é enviado ao Instagram.'));
  assert.ok(html.includes('type="button" data-password-toggle'));assert.ok(html.includes('aria-pressed="false"'));
});
test('primeiro acesso conserva campos de cadastro e política vigente de senha por ambiente',()=>{
  const production=loginPage({needsSetup:true,localDemo:false}),demo=loginPage({needsSetup:true,localDemo:true});
  assert.ok(production.includes('name="name"'));assert.ok(production.includes('name="email"'));
  assert.ok(production.includes('minlength="8" maxlength="72" autocomplete="new-password"'));
  assert.ok(demo.includes('minlength="4" maxlength="72" autocomplete="new-password"'));
  assert.ok(!demo.includes('Use pelo menos 8 caracteres.'));
  assert.ok(initialPasswordAttributes({localDemo:false}).includes('minlength="8"'));
});
test('ativação, recuperação e troca de senha usam mínimo de oito nas três áreas',()=>{
  for(const role of ['MANAGEMENT','MARKETING','COORDINATION']){
    const person={name:'Pessoa',username:'pessoa teste',email:'pessoa@example.invalid',role,courseIds:[]};
    for(const html of [activationForm(person,{localDemo:false}),passwordRecoveryForm(person,{localDemo:false}),accountPage(person,[],{localDemo:false})]){
      const password=html.match(/<input[^>]*name="password"[^>]*>/)?.[0];
      assert.ok(password?.includes('minlength="8"'));
      assert.ok(password.includes('maxlength="72"'));
      assert.ok(!html.includes('minlength="12"'));
    }
  }
});
test('mensagem de erro do login é apresentada como texto e não como HTML executável',()=>{
  const html=loginPage({needsSetup:false},'<img src=x onerror=alert(1)>');
  assert.ok(html.includes('&lt;img src=x onerror=alert(1)&gt;'));
  assert.ok(!html.includes('<img src=x'));assert.ok(html.includes('role="alert"'));
});

test('próximo passo distingue solicitação da Coordenação e encaminhamento pelo Marketing',()=>{
  const p={canSubmit:true,destinations:[{status:'DRAFT',requiredApprover:'COORDINATION'}]};
  assert.equal(publicationNextStep(p,{role:'COORDINATION'}),'Enviar ao Marketing');
  assert.equal(publicationNextStep(p,{role:'MARKETING'}),'Solicitar aprovações dos destinos');
  assert.equal(publicationNextStep({...p,canSubmit:false,destinations:[{status:'REQUESTED'}]},{role:'COORDINATION'}),'Aguardar encaminhamento do Marketing');
});
test('próximo passo usa a competência de aprovação informada pelo servidor',()=>{
  const p={destinations:[{status:'PENDING_APPROVAL',requiredApprover:'MANAGEMENT',canApprove:false}]};
  assert.equal(publicationNextStep(p,{role:'MARKETING'}),'Aguardar aprovação da Direção');
  assert.equal(publicationNextStep(p,{role:'MANAGEMENT'}),'Aguardar aprovação da Direção');
  p.destinations[0].canApprove=true;
  assert.equal(publicationNextStep(p,{role:'MANAGEMENT'}),'Revisar pedido de aprovação');
  p.destinations[0]={status:'PENDING_APPROVAL',requiredApprover:'COORDINATION',canApprove:false};
  assert.equal(publicationNextStep(p,{role:'COORDINATION'}),'Aguardar aprovação da Coordenação');
});
test('próximo passo separa envio real de simulação e não concede permissão ao leitor',()=>{
  const p={format:'POST',media:[{}],canPublish:true,simulationEnabled:true,destinations:[{status:'DRAFT',approval:'NOT_REQUIRED'}]};
  assert.equal(publicationNextStep(p,{role:'MARKETING',canPublish:true}),'Conferir e simular');
  assert.equal(publicationNextStep({...p,realPublishingEnabled:true},{role:'MARKETING',canPublish:true}),'Conferir e publicar');
  assert.equal(publicationNextStep({...p,canPublish:false},{role:'MARKETING',canPublish:false}),'Aguardar Marketing habilitado para enviar');
  assert.equal(publicationNextStep({...p,canPublish:false},{role:'MANAGEMENT'}),'Aguardar envio do Marketing');
  assert.equal(publicationNextStep({...p,simulationEnabled:false},{role:'MARKETING',canPublish:true}),'Envio indisponível neste ambiente');
});
test('próximo passo conserva destinos pendentes e não promete envio do formato desabilitado',()=>{
  const p={format:'POST',media:[{}],canPublish:true,realPublishingEnabled:true,destinations:[
    {status:'READY',approval:'APPROVED'},{status:'PENDING_APPROVAL',approval:'PENDING',requiredApprover:'MANAGEMENT'}]};
  assert.equal(publicationNextStep(p,{role:'MARKETING',canPublish:true}),'Conferir destinos liberados');
  assert.equal(publicationNextStep({...p,format:'REEL',destinations:[p.destinations[0]]},{role:'MARKETING',canPublish:true}),'Envio indisponível neste ambiente');
});
test('resultado desconhecido e falhas pedem verificação mesmo com outros destinos concluídos',()=>{
  const p={canPublish:true,simulationEnabled:true,destinations:[{status:'SIMULATED'},{status:'UNKNOWN'}]};
  assert.equal(publicationNextStep(p,{role:'MARKETING'}),'Verificar resultado antes de reenviar');
  p.destinations[1].status='FAILED';
  assert.equal(publicationNextStep(p,{role:'MARKETING'}),'Consultar problemas do envio');
  assert.equal(publicationNextStep({destinations:[{status:'PUBLISHED'},{status:'SIMULATED'}]},{}),'');
});
test('agenda e suspensão não são apresentadas como nova publicação imediata',()=>{
  assert.equal(publicationNextStep({destinations:[{status:'SCHEDULED'}]},{}),'Aguardar horário agendado');
  assert.equal(publicationNextStep({canPublish:true,simulationEnabled:true,destinations:[{status:'SUSPENDED',approval:'APPROVED'}]},{}),'Revisar suspensão');
  assert.equal(publicationNextStep({destinations:[{status:'SENDING'}]},{}),'Acompanhar envio em andamento');
});

test('perfis permitem busca por nome, @ e curso combinada com o tipo',()=>{
  const rows=[{id:'a',displayName:'Administração',username:'curso.admin',type:'COURSE',courseId:'c'},
    {id:'b',displayName:'FEF',username:'institucional',type:'INSTITUTIONAL'}];
  assert.deepEqual(filterProfiles(rows,'administracao','COURSE').map(p=>p.id),['a']);
  assert.deepEqual(filterProfiles(rows,'@curso.admin').map(p=>p.id),['a']);
  assert.deepEqual(filterProfiles(rows,'negócios','COURSE',[{id:'c',name:'Escola de Negócios'}]).map(p=>p.id),['a']);
  assert.deepEqual(filterProfiles(rows,'curso.admin','INSTITUTIONAL'),[]);
  assert.equal(profileInitials('Sistemas de Informação — exemplo'),'SI');
  assert.equal(profileInitials('Administração — exemplo'),'A');
});
test('Marketing cadastra perfis sem receber gerenciamento ou conexão da Direção',()=>{
  const rows=[{id:'a',displayName:'Curso',username:'curso',type:'COURSE',active:true,connectionStatus:'NOT_CONNECTED'}];
  const marketing=profileRegistryPage({role:'MARKETING'},{first:true,last:true},{enabled:false},{simulationEnabled:true});
  assert.ok(marketing.includes('Cadastrar perfil'));assert.ok(!marketing.includes('Meta ainda'));
  assert.ok(!profileRegistryRows(rows,false).includes('data-connection'));
  assert.ok(!profileRegistryRows(rows,false).includes('data-profile='));
  const direction=profileRegistryPage({role:'MANAGEMENT'},{first:true,last:true},{enabled:true},{});
  assert.ok(direction.includes('Cadastrar perfil'));assert.ok(profileRegistryRows(rows,true).includes('data-connection'));
  assert.equal(profileRegistryPage({role:'COORDINATION'},{},{},{}),'');
});

test('cadastro de perfis de curso e oficial é independente da permissão de publicar',()=>{
  for(const person of [{role:'MANAGEMENT'},{role:'MARKETING',canPublish:false},{role:'MARKETING',canPublish:true}]){
    assert.equal(profileRegistrationAllowed(person),true);
    const html=profileRegistryForm(person,null,[{id:'course-id',name:'Sistemas de Informação'}]);
    assert.ok(html.includes('value="COURSE"'));assert.ok(html.includes('value="INSTITUTIONAL"'));
    assert.ok(html.includes('value="course-id"'));assert.ok(html.includes('Sistemas de Informação'));
    assert.ok(html.includes('name="username"'));assert.ok(html.includes('name="displayName"'));
    assert.ok(!html.includes('name="active"'));assert.ok(!html.includes('password'));assert.ok(!html.includes('token'));
  }
  for(const person of [null,{}, {role:'COORDINATION'}]){
    assert.equal(profileRegistrationAllowed(person),false);
    assert.equal(profileRegistryForm(person,null,[]),'');
    assert.equal(profileRegistryPage(person,{},{},{}),'');
  }
});

test('formulário de alteração continua exclusivo da Direção e escapa dados do cadastro',()=>{
  const profile={username:'<perfil>',displayName:'<script>x</script>',active:true};
  assert.equal(profileRegistryForm({role:'MARKETING'},profile,[]),'');
  assert.equal(profileRegistryForm({role:'COORDINATION'},profile,[]),'');
  const edit=profileRegistryForm({role:'MANAGEMENT'},profile,[]);
  assert.ok(edit.includes('name="active"'));assert.ok(!edit.includes('name="type"'));assert.ok(!edit.includes('name="courseId"'));
  assert.ok(edit.includes('&lt;script&gt;'));assert.ok(!edit.includes('<script>'));
  const create=profileRegistryForm({role:'MARKETING'},null,[{id:'"/><script>',name:'<img onerror=x>'}]);
  assert.ok(!create.includes('<script>'));assert.ok(!create.includes('<img'));assert.ok(create.includes('&lt;img'));
});
test('lista de perfis preserva situação real e escapa nomes sem apresentar conexão falsa',()=>{
  const html=profileRegistryRows([{id:'a',displayName:'<script>x</script>',username:'<img>',type:'COURSE',active:true,connectionStatus:'NOT_CONNECTED'},
    {id:'b',displayName:'Inativo',username:'old',type:'COURSE',active:false,connectionStatus:'CONNECTED'}],false);
  assert.ok(html.includes('&lt;script&gt;'));assert.ok(html.includes('&lt;img&gt;'));assert.ok(!html.includes('<script>'));
  assert.ok(html.includes('Não conectado'));assert.ok(html.includes('Cadastro inativo'));assert.ok(!html.includes('>Conectado<'));
  assert.ok(profileRegistryRows([],false).includes('Nenhum perfil encontrado'));
});
test('paginação de perfis identifica a página e não limita o cadastro à primeira lista',()=>{
  const html=profileRegistryPage({role:'MARKETING'},{number:1,first:false,last:false},{enabled:true},{});
  assert.ok(html.includes('Busca nesta página · 2'));assert.ok(html.includes('id="profiles-previous"'));
  assert.ok(html.includes('id="profiles-next"'));
});

test('visão da Direção mostra apenas pedidos que a pessoa pode aprovar',()=>{
  const html=overviewPage({name:'João',role:'MANAGEMENT'},{content:[
    {id:'allowed',title:'Pedido autorizado',format:'POST',destinations:[{username:'fef',status:'PENDING_APPROVAL',canApprove:true}]},
    {id:'other',title:'Conteúdo sem decisão pendente',format:'STORY',destinations:[{username:'curso',status:'READY',canApprove:false}]}
  ]},{institutionalApprovalRequired:true});
  assert.ok(html.includes('Pedido autorizado'));assert.ok(!html.includes('Conteúdo sem decisão pendente'));
  assert.ok(!html.includes('Nova publicação'));assert.ok(html.includes('#/approvals/allowed'));
  assert.equal(overviewPage({name:'Guilherme',role:'COORDINATION'},{content:[]}), '');
});
test('agenda considera cada destino e distingue simulação sem incluir falhas ou datas inválidas',()=>{
  const html=overviewPage({name:'Ana',role:'MARKETING'},{content:[{id:'p',title:'Evento',format:'POST',destinations:[
    {username:'curso.tarde',status:'SCHEDULED',scheduledAt:'2026-10-30T18:00:00Z',executionMode:'REAL'},
    {username:'curso.cedo',status:'SCHEDULED',scheduledAt:'2026-10-30T15:00:00Z',executionMode:'SIMULATION'},
    {username:'curso.falho',status:'FAILED',scheduledAt:'2026-10-30T12:00:00Z'},
    {username:'curso.invalido',status:'SCHEDULED',scheduledAt:'invalid'}
  ]}]});
  const agenda=html.slice(html.indexOf('<aside'));
  assert.ok(agenda.indexOf('@curso.cedo')<agenda.indexOf('@curso.tarde'));
  assert.ok(agenda.includes('Simulação agendada'));assert.ok(agenda.includes('Envio agendado'));
  assert.ok(!agenda.includes('curso.falho'));assert.ok(!agenda.includes('curso.invalido'));
});
test('visão geral escapa conteúdo externo e não apresenta totais incompletos como globais',()=>{
  const html=overviewPage({name:'<script> Nome',role:'MARKETING'},{content:[{id:'x/"',title:'<img onerror=x>',format:'POST',destinations:[{username:'<script>',status:'DRAFT'}]}]});
  assert.ok(!html.includes('<script>'));assert.ok(!html.includes('<img onerror'));
  assert.ok(html.includes('&lt;img'));assert.ok(html.includes('#/publications/x%2F%22'));
  assert.ok(!html.includes('conteúdos na central'));
});
test('visão vazia orienta a próxima ação e sinaliza quando há outras páginas',()=>{
  const empty=overviewPage({name:'Ana',role:'MARKETING'},{content:[]});
  assert.ok(empty.includes('Nenhuma publicação'));assert.ok(!empty.includes('Envios agendados'));
  assert.equal((empty.match(/Nova publicação<\/a>/g)||[]).length,1);
  const partial=overviewPage({name:'João',role:'MANAGEMENT'},{content:[],hasNext:true});
  assert.ok(!partial.includes('Nenhuma aprovação pendente'));assert.ok(!partial.includes('Nenhum envio agendado'));
  assert.ok(partial.includes('Publicações recentes'));assert.ok(partial.includes('Ver todas'));assert.ok(partial.includes('Sem agendamentos entre as mais recentes'));
});
test('início vazio oferece atalhos conforme o papel sem conceder ações de criação à Direção',()=>{
  const direction=overviewPage({name:'Paulo',role:'MANAGEMENT'},{content:[]});
  for(const path of ['users','courses','profiles'])assert.ok(direction.includes(`href="#/${path}"`));
  assert.ok(!direction.includes('publications/new'));assert.ok(!direction.includes('<table'));
  const marketing=overviewPage({name:'Ana',role:'MARKETING'},{content:[]});
  assert.ok(marketing.includes('publications/new'));assert.ok(!marketing.includes('href="#/users"'));assert.ok(!marketing.includes('href="#/courses"'));
});

test('Post identifica formato pela quantidade de fotos inclusive ao remover slides',()=>{
  const mode=publicationEditorMode();
  assert.equal(publicationEditorFormat(mode,0),'POST');
  assert.equal(publicationEditorFormat(mode,1),'POST');
  assert.equal(publicationEditorFormat(mode,2),'CAROUSEL');
  assert.equal(publicationEditorFormat(mode,10),'CAROUSEL');
  assert.equal(publicationEditorFormat(mode,1),'POST');
});
test('edição de Post e carrossel usa a mesma opção preservando Story e Reel',()=>{
  assert.equal(publicationEditorMode('POST'),publicationEditorMode('CAROUSEL'));
  assert.equal(publicationEditorFormat(publicationEditorMode('CAROUSEL'),3),'CAROUSEL');
  assert.equal(publicationEditorFormat(publicationEditorMode('CAROUSEL'),1),'POST');
  assert.equal(publicationEditorFormat(publicationEditorMode('STORY'),1),'STORY');
  assert.equal(publicationEditorFormat(publicationEditorMode('REEL'),1),'REEL');
});

test('Reel tem player sem autoplay e legenda abaixo do vídeo',()=>{
  const html=preview({format:'REEL',media:[{url:'/api/publications/a/media/b',contentType:'video/mp4'}],caption:'Legenda <teste>',destinations:[{username:'curso.sistemas'}]});
  assert.ok(html.includes('Prévia de Reel'));assert.ok(html.includes('<video'));
  assert.ok(html.includes('controls playsinline preload="metadata"'));assert.ok(!html.includes('autoplay'));
  assert.ok(html.indexOf('Legenda &lt;teste&gt;')>html.indexOf('</video>'));
  assert.ok(!html.includes('<img'));
  assert.ok(!mediaThumbnail({url:'/private.mp4',contentType:'video/mp4'}).includes('<img'));
  assert.equal(formatName('REEL'),'Reels');
});
test('orientação é identificada pelos metadados do vídeo sem mudar seu enquadramento',()=>{
  assert.equal(videoOrientation(640,360),'Horizontal · 640 × 360');
  assert.equal(videoOrientation(360,640),'Vertical · 360 × 640');
  assert.equal(videoOrientation(640,640),'Quadrado · 640 × 640');
  assert.ok(videoOrientation(0,0).startsWith('Identificando'));
  const events={},label={textContent:''};
  const video={readyState:0,videoWidth:640,videoHeight:360,addEventListener:(event,fn)=>{events[event]=fn;}};
  bindVideoMetadata({querySelectorAll:()=>[video],querySelector:()=>label});
  events.loadedmetadata();assert.equal(label.textContent,'Horizontal · 640 × 360');
  assert.equal(video.videoWidth,640);assert.equal(video.videoHeight,360);
  events.error();assert.ok(label.textContent.includes('Não foi possível'));
});
test('Reel real exige capacidade própria e não herda habilitação dos outros formatos',()=>{
  const p={format:'REEL',media:[{contentType:'video/mp4'}],destinations:[{status:'READY',approval:'NOT_REQUIRED',username:'curso.a'}],canPublish:true,simulationEnabled:true,realPublishingEnabled:true,realStoryEnabled:true,realCarouselEnabled:true};
  assert.deepEqual(publicationModes(p),['SIMULATION']);
  assert.deepEqual(publicationModes({...p,realReelEnabled:true}),['SIMULATION','REAL']);
  assert.deepEqual(publicationModes({...p,realReelEnabled:true},{schedule:true}),['SIMULATION']);
  const confirm=publicationConfirmation({...p,realReelEnabled:true},{mode:'REAL'});
  assert.equal(confirm.title,'Publicar no Instagram');assert.ok(!confirm.body.includes('Use imagens JPEG'));assert.ok(!confirm.body.includes('help-note'));
});
test('histórico distingue quem criou de quem enviou e não inventa publicação real',()=>{
  const result=publicationDelivery({creatorName:'Criador diferente',destinations:[
    {username:'curso.a',status:'SIMULATED',executionMode:'SIMULATION',simulationId:'receipt',publisherName:'Ana',completedAt:'2026-01-15T15:00:00Z'},
    {username:'curso.b',status:'PUBLISHED',executionMode:'REAL',metaMediaId:'123',publisherName:'Joana',completedAt:'2026-01-15T16:00:00Z'},
    {username:'curso.falho',status:'FAILED',executionMode:'REAL',publisherName:'Outro nome'}
  ]});
  assert.ok(result.includes('@curso.a'));assert.ok(result.includes('Simulado por Ana'));
  assert.ok(result.includes('@curso.b'));assert.ok(result.includes('Publicado por Joana'));
  assert.ok(!result.includes('Criador diferente'));assert.ok(!result.includes('curso.falho'));
  const legacy=publicationDelivery({creatorName:'Criador diferente',destinations:[{username:'curso.a',status:'SIMULATED',executionMode:'SIMULATION',simulationId:'receipt'}]});
  assert.ok(legacy.includes('Responsável não registrado'));assert.ok(!legacy.includes('Criador diferente'));
});
test('histórico escapa perfil e publicador sem executar conteúdo externo',()=>{
  const result=publicationDelivery({destinations:[{username:'<img onerror=x>',status:'SIMULATED',executionMode:'SIMULATION',simulationId:'receipt',publisherName:'<script>x</script>',completedAt:'invalid'}]});
  assert.ok(result.includes('&lt;img'));assert.ok(result.includes('&lt;script&gt;'));
  assert.ok(!result.includes('<script>'));assert.ok(!result.includes('Invalid Date'));
});
test('solicitações mostram perfis pendentes e falhos sem atribuir uma publicação inexistente',()=>{
  const result=publicationDelivery({destinations:[
    {username:'curso.pendente',status:'REQUESTED',publisherName:'Não publicou'},
    {username:'<img onerror=x>',status:'FAILED',executionMode:'REAL',publisherName:'Não publicou'}
  ]},{includePending:true});
  assert.ok(result.includes('@curso.pendente'));assert.ok(result.includes('&lt;img'));
  assert.ok(!result.includes('Não publicou'));assert.ok(!result.includes('Publicado por'));assert.ok(!result.includes('Simulado por'));
});
test('atuação da coordenação mostra somente seus cursos e escapa nomes externos',()=>{
  const result=userAssignment({role:'COORDINATION',courseIds:['own']},[{id:'own',name:'<img onerror=x>'},{id:'other',name:'Outro curso privado'}]);
  assert.ok(result.includes('&lt;img'));assert.ok(!result.includes('<img'));
  assert.ok(!result.includes('Outro curso privado'));assert.ok(result.includes('Solicitações e aprovações'));
});
test('período de atividade segue Brasília inclusive antes da meia-noite UTC e mudança de ano',()=>{
  assert.deepEqual(auditDefaultDates(new Date('2026-01-01T02:59:59Z')),{from:'2025-12-02',to:'2025-12-31'});
  assert.deepEqual(auditDefaultDates(new Date('2026-01-01T03:00:00Z')),{from:'2025-12-03',to:'2026-01-01'});
});
test('auditoria escapa pessoas e itens sem renderizar detalhes privados',()=>{
  const result=auditRows([{createdAt:'2026-01-15T03:00:00Z',actorName:'<img onerror=x>',actionLabel:'<script>x</script>',resourceLabel:'"A&B"',details:'private-marker'}]);
  assert.ok(result.includes('&lt;img'));assert.ok(result.includes('&lt;script&gt;'));
  assert.ok(result.includes('&quot;A&amp;B&quot;'));assert.ok(!result.includes('private-marker'));
  assert.ok(result.includes('15/01/2026'));assert.ok(result.includes('00:00'));
});
test('atalhos de atividade cobrem hoje e sete dias em Brasília na virada do mês',()=>{
  const now=new Date('2026-03-01T02:30:00Z');
  assert.deepEqual(auditPeriodDates('TODAY',now),{from:'2026-02-28',to:'2026-02-28'});
  assert.deepEqual(auditPeriodDates('WEEK',now),{from:'2026-02-22',to:'2026-02-28'});
  assert.deepEqual(auditPeriodDates('MONTH',now),auditDefaultDates(now));
});
test('atividade agrupa o dia de Brasília preservando cada evento e o responsável',()=>{
  const entries=[
    {createdAt:'2026-01-16T03:10:00Z',actorName:'Ana',actionLabel:'Conteúdo criado',resourceLabel:'Publicação: Semana Acadêmica'},
    {createdAt:'2026-01-16T03:00:00Z',actorName:'Joao',actionLabel:'Entrou no sistema',resourceLabel:'Acesso à Central UNIFEF'},
    {createdAt:'2026-01-16T02:59:00Z',actorName:'Ana',actionLabel:'Conteúdo revisado',resourceLabel:'Publicação: Semana Acadêmica'}
  ];
  const html=auditRows(entries,new Date('2026-01-16T15:00:00Z'));
  assert.equal((html.match(/class="audit-day"/g)||[]).length,2);
  assert.equal((html.match(/class="audit-event"/g)||[]).length,3);
  assert.match(html,/Hoje · 16\/01\/2026/);assert.match(html,/15\/01\/2026/);
  assert.match(html,/23:59/);assert.match(html,/Responsável: <\/span>Joao/);
  assert.match(html,/Publicação: Semana Acadêmica/);assert.ok(!html.includes('Acesso à Central UNIFEF'));
  assert.ok(html.indexOf('Conteúdo criado')<html.indexOf('Entrou no sistema'));
});
test('filtros de auditoria paginam sem propagar campos arbitrários',()=>{
  const path=auditQuery({from:'2026-01-01',to:'2026-01-15',category:'ACCESS',role:'MANAGEMENT',details:'private',directory:'ALL'},2);
  const params=new URLSearchParams(path.split('?')[1]);
  assert.equal(params.get('page'),'2');assert.equal(params.get('size'),'20');assert.equal(params.get('category'),'ACCESS');
  assert.ok(!params.has('role'));assert.ok(!params.has('details'));
  assert.equal(params.get('directory'),'TEAM');
});
test('filtro de pessoa usa actorId e acompanha categoria, datas e paginação',()=>{
  const filters={from:'2026-10-01',to:'2026-10-31',category:'PUBLICATION',actorId:'person-id'};
  for(const page of [0,1,2]){
    const params=new URLSearchParams(auditQuery(filters,page).split('?')[1]);
    assert.equal(params.get('actorId'),'person-id');assert.equal(params.get('category'),'PUBLICATION');
    assert.equal(params.get('from'),filters.from);assert.equal(params.get('page'),String(page));
  }
  assert.ok(!new URLSearchParams(auditQuery({...filters,actorId:''}).split('?')[1]).has('actorId'));
});
test('seletor de pessoas inclui páginas seguintes e acesso revogado sem reter dados privados',async()=>{
  const paths=[];
  const people=await auditPeople(async path=>{
    paths.push(path);
    return paths.length===1?{last:false,content:[{id:'b',name:'Bruna',username:'bruna',active:false,email:'private-marker'}]}:{last:true,content:[{id:'a',name:'Ana',username:'ana',active:true}]};
  });
  assert.equal(paths.length,2);assert.match(paths[1],/page=1&size=100/);
  assert.ok(paths.every(path=>new URLSearchParams(path.split('?')[1]).get('directory')==='TEAM'));
  assert.deepEqual(people.map(person=>person.id),['a','b']);assert.ok(!JSON.stringify(people).includes('private-marker'));
  const html=auditPersonOptions(people,'b');
  assert.match(html,/Todas as pessoas/);assert.match(html,/value="b" selected/);
  assert.match(html,/Bruna \(bruna\) — acesso revogado/);
  assert.ok(!html.includes('email'));
});
test('seletor distingue homônimos, escapa rótulos e preserva filtro cuja pessoa ficou indisponível',()=>{
  const html=auditPersonOptions([{id:'1',name:'Ana',username:'ana.um'},{id:'2',name:'Ana',username:'ana.dois'},{id:'3',name:'<img onerror=x>',username:'<script>'}],'missing');
  assert.match(html,/Ana \(ana.um\)/);assert.match(html,/Ana \(ana.dois\)/);
  assert.ok(!html.includes('<img'));assert.match(html,/&lt;script&gt;/);
  assert.match(html,/value="missing" selected>Pessoa selecionada indisponível/);
});
test('carregamento de pessoas para ao sair e não consulta páginas seguintes',async()=>{
  let calls=0;
  const people=await auditPeople(async()=>{calls++;return {last:false,content:[{id:'private'}]};},()=>false);
  assert.equal(people,null);assert.equal(calls,1);
});
test('consulta de atividade fora da Direção não faz chamada de rede',async()=>{
  for(const role of ['MARKETING','COORDINATION']){
    let calls=0,html='';const module=auditModule({me:()=>({role}),api:()=>{calls++;},setContent:value=>{html=value;},active:()=>true});
    await module.render();assert.equal(calls,0);assert.ok(html.includes('exclusiva da Direção'));
  }
});
test('resposta atrasada de auditoria não reaparece depois de sair da tela ou perder a sessão',async()=>{
  const previous=globalThis.document;
  try{
    for(const reason of ['navigation','logout','new-request']){
      let role='MANAGEMENT',active=true,outputReads=0,resolve;
      const form={},refresh={};
      globalThis.document={querySelector:selector=>selector==='#audit-filters'?form:selector==='#audit-refresh'?refresh:(outputReads++,null)};
      const module=auditModule({me:()=>role?{role}:null,active:()=>active,setContent:()=>{},api:path=>path.startsWith('/users?')?Promise.resolve({content:[],last:true}):new Promise(done=>{resolve=done;})});
      const pending=module.render();
      if(reason==='navigation')active=false;
      if(reason==='logout')role=null;
      if(reason==='new-request')module.cleanup();
      resolve({content:[{actorName:'privado'}],hasNext:false});await pending;assert.equal(outputReads,0);
    }
  }finally{globalThis.document=previous;}
});
const readyPost=(changes={})=>({canPublish:true,simulationEnabled:true,realPublishingEnabled:false,format:'POST',media:[{id:'media'}],destinations:[{id:'destination',accountId:'course-account',username:'curso.teste',displayName:'Curso de teste',status:'READY',approval:'NOT_REQUIRED',executionMode:'SIMULATION'}],...changes});
test('sucesso parcial fica visível quando outros destinos falham',()=>assert.equal(overall(publication(['SIMULATED','FAILED'])),'PARTIAL'));
test('resultado desconhecido tem prioridade e exige reconciliação',()=>assert.equal(overall(publication(['SIMULATED','UNKNOWN'])),'UNKNOWN'));
test('sucesso agregado exige todos os destinos concluídos',()=>assert.equal(overall(publication(['SIMULATED','SIMULATED'])),'SIMULATED'));
test('agendamento e rascunho permanecem distintos',()=>{assert.equal(overall(publication(['SCHEDULED'])),'SCHEDULED');assert.equal(overall(publication(['DRAFT'])),'DRAFT');});
test('solicitação enviada aguarda Marketing e não aparece como rascunho',()=>{assert.equal(overall(publication(['REQUESTED'])),'REQUESTED');assert.match(status('REQUESTED'),/Aguardando Marketing/);});
test('conteúdo do usuário não produz HTML executável',()=>assert.equal(h('<img onerror="x">'), '&lt;img onerror=&quot;x&quot;&gt;'));
test('legenda do Post fica depois da mídia',()=>{const html=preview({format:'POST',caption:'Legenda de teste',media:[{url:'/imagem.png'}]});assert.ok(html.indexOf('Legenda de teste')>html.indexOf('ig-media'));assert.ok(html.includes('ig-caption'));});
test('Story usa enquadramento vertical e texto de revisão separado',()=>{const html=preview({format:'STORY',caption:'Texto de revisão',media:[]});assert.ok(html.includes('story-preview'));assert.ok(html.includes('story-caption'));assert.ok(!html.includes('ig-caption'));});
test('carrossel preserva indicadores e navegação da prévia',()=>{const html=preview({format:'CAROUSEL',caption:'',media:[{url:'/1.png'},{url:'/2.png'}]},1);assert.ok(html.includes('2/2'));assert.ok(html.includes('data-preview-step'));});
test('enquadramento acompanha a imagem dentro dos limites sem forçar quadrado',()=>{
  assert.equal(imageFrameRatio(1200,800),1.5);assert.equal(imageFrameRatio(600,1200),.8);
  assert.equal(imageFrameRatio(2400,600),1.91);assert.equal(imageFrameRatio(600,600),1);
  assert.equal(imageFrameRatio(1200,800,'STORY'),9/16);assert.equal(imageFrameRatio(0,0),1);
  const events={},message={hidden:true},frame={dataset:{imageFrame:'POST',imageSource:'/synthetic-fit.png'},style:{},querySelector:s=>s==='img'?image:message};
  const image={complete:true,naturalWidth:1200,naturalHeight:800,getAttribute:()=>'/synthetic-fit.png',addEventListener:(event,handler)=>{events[event]=handler;}};
  bindImageMetadata({querySelectorAll:()=>[frame]});assert.equal(frame.style.aspectRatio,'1.5');
  assert.equal(image.naturalWidth,1200);events.error();assert.equal(message.hidden,false);
});
test('carrossel usa enquadramento da primeira imagem e escapa seus endereços',()=>{
  const html=preview({format:'CAROUSEL',media:[{url:'/first.png?x="bad"'},{url:'/second.png'}]},1);
  assert.ok(html.includes('data-image-source="/first.png?x=&quot;bad&quot;"'));
  assert.ok(html.includes('src="/second.png"'));assert.ok(html.includes('2/2'));
});

test('autorização navega somente para o endpoint HTTPS oficial do Instagram',()=>{
  const official='https://www.instagram.com/oauth/authorize?client_id=123&state=local-test-state';
  assert.equal(instagramAuthorizationUrl(official),official);
  for(const address of [
    'https://www.instagram.com.evil.example/oauth/authorize',
    'https://www.instagram.com@evil.example/oauth/authorize',
    'https://user:password@www.instagram.com/oauth/authorize',
    'https://www.instagram.com:444/oauth/authorize',
    'http://www.instagram.com/oauth/authorize',
    'https://www.instagram.com/accounts/login',
    'https://www.instagram.com/oauth/authorize#other',
    '//www.instagram.com/oauth/authorize',
    'javascript:alert(1)',
    ''
  ])assert.throws(()=>instagramAuthorizationUrl(address),/endereço de autorização/);
});

test('retorno OAuth aceita somente resultados conhecidos e nunca reflete texto externo',()=>{
  assert.equal(instagramReturnMessage('?instagram_connection=connected'),'Conexão concluída.');
  assert.match(instagramReturnMessage('?instagram_connection=cancelled'),/cancelada/);
  assert.match(instagramReturnMessage('?instagram_connection=failed'),/Tente novamente/);
  assert.equal(instagramReturnMessage('?instagram_connection=%3Cimg%20onerror=x%3E'),null);
  assert.equal(instagramReturnMessage('?instagram_connection=__proto__'),null);
  assert.equal(instagramReturnMessage('?instagram_connection=connected&instagram_connection=failed'),null);
  assert.equal(instagramReturnMessage('?error_description=segredo'),null);
});

test('resultado OAuth é removido da URL sem perder a rota ou outros filtros',()=>{
  const calls=[],history={replaceState:(...args)=>calls.push(args)};
  const message=consumeInstagramReturn({href:'http://localhost/?page=2&instagram_connection=cancelled#/profiles'},history);
  assert.match(message,/cancelada/);
  assert.deepEqual(calls,[[null,'','/?page=2#/profiles']]);
  calls.length=0;
  assert.equal(consumeInstagramReturn({href:'http://localhost/?instagram_connection=untrusted#/profiles'},history),null);
  assert.deepEqual(calls,[[null,'','/#/profiles']]);
  calls.length=0;
  consumeInstagramReturn({href:'http://localhost/#/profiles'},history);
  assert.equal(calls.length,0);
});

test('estado e detalhes de conexão não transformam dados externos em HTML executável',()=>{
  const html=instagramConnectionDetails({status:'CONNECTED',username:'<img src=x onerror=alert(1)>',expiresAt:'invalid',lastVerifiedAt:null});
  assert.ok(html.includes('Conectado'));
  assert.ok(html.includes('&lt;img'));
  assert.ok(!html.includes('<img'));
  assert.ok(!html.includes('Invalid Date'));
  assert.ok(instagramConnectionStatus('CONNECTED',false).includes('Cadastro inativo'));
  assert.ok(instagramConnectionStatus('<script>').includes('Não conectado'));
  assert.ok(!instagramConnectionStatus('<script>').includes('<script>'));
});

test('publicação real não aparece sem habilitação e só oferece Post imediato',()=>{
  assert.deepEqual(publicationModes(readyPost()),['SIMULATION']);
  assert.deepEqual(publicationModes(readyPost({simulationEnabled:false,realPublishingEnabled:true})),['REAL']);
  assert.deepEqual(publicationModes(readyPost({realPublishingEnabled:true}),{schedule:true}),['SIMULATION']);
  assert.deepEqual(publicationModes(readyPost({realPublishingEnabled:true,format:'STORY'})),['SIMULATION']);
  assert.deepEqual(publicationModes(readyPost({realPublishingEnabled:true,canPublish:false})),[]);
});
test('confirmação real deixa explícita a publicação e não oferece controles de simulação',()=>{
  const post=readyPost({realPublishingEnabled:true});
  post.destinations.push({accountId:'official',username:'fef.teste',status:'PENDING_APPROVAL',approval:'PENDING'});
  const view=publicationConfirmation(post,{mode:'REAL'});
  assert.equal(view.mode,'REAL');
  assert.equal(view.chosen.length,1);
  assert.equal(view.title,'Publicar no Instagram');
  assert.doesNotMatch(view.body,/publicará de verdade|destino\(s\) elegíveis|Use imagens JPEG/);
  assert.match(view.body,/@curso.teste/);
  assert.doesNotMatch(view.body,/@fef.teste|data-outcome|datetime-local|Testar falhas/);
  assert.equal(view.submitLabel,'Publicar');
  assert.match(view.body,/pattern="CONFIRMAR"/);
  assert.throws(()=>publicationConfirmation(post,{mode:'REAL',schedule:true}));
});

test('falha de download tem texto curto e conserva outros diagnósticos',()=>{
  assert.equal(publicationProblemText({code:'META_API_9004_2207052',message:'Mensagem histórica longa'}),'O Instagram não conseguiu baixar a mídia desta tentativa.');
  assert.equal(publicationProblemText({code:'META_RESULT_UNKNOWN',message:'Resultado desconhecido. Não reenviar.'}),'Resultado desconhecido. Não reenviar.');
});
test('Story e carrossel reais só aparecem com capacidade explícita do backend',()=>{
  const story=readyPost({realPublishingEnabled:true,realStoryEnabled:true,format:'STORY'});
  assert.deepEqual(publicationModes(story),['SIMULATION','REAL']);
  assert.match(publicationConfirmation(story,{mode:'REAL'}).body,/texto de revisão não acompanha o Story/);
  const carousel=readyPost({realPublishingEnabled:true,realCarouselEnabled:true,format:'CAROUSEL',media:[{id:'1'},{id:'2'}]});
  assert.deepEqual(publicationModes(carousel),['SIMULATION','REAL']);
  assert.match(publicationConfirmation(carousel,{mode:'REAL'}).body,/Imagem 1 na ordem de envio/);
  assert.deepEqual(publicationModes({...carousel,media:[{id:'1'}]}),['SIMULATION']);
  assert.deepEqual(publicationModes({...story,canPublish:false}),[]);
});
test('agendamento real exige capacidade própria e confirmação antecipada explícita',()=>{
  const scheduled=readyPost({realPublishingEnabled:true,realSchedulingEnabled:true});
  assert.deepEqual(publicationModes(scheduled,{schedule:true}),['SIMULATION','REAL']);
  const view=publicationConfirmation(scheduled,{mode:'REAL',schedule:true});
  assert.equal(view.title,'Agendar no Instagram');
  assert.equal(view.submitLabel,'Agendar');
  assert.match(view.body,/datetime-local/);assert.match(view.body,/pattern="CONFIRMAR" required/);
  assert.doesNotMatch(view.body,/data-outcome/);
  assert.throws(()=>publicationConfirmation({...scheduled,realSchedulingEnabled:false},{mode:'REAL',schedule:true}));
});
test('confirmação antiga continua simulação e reenvio respeita o modo de cada falha',()=>{
  const post=readyPost();
  const legacy=publicationConfirmation(post);
  assert.equal(legacy.mode,'SIMULATION');
  assert.match(legacy.body,/Simulação local, sem envio ao Instagram/);
  assert.match(legacy.body,/data-outcome/);
  post.destinations=[{status:'FAILED',executionMode:'REAL'},{status:'FAILED'},{status:'UNKNOWN',executionMode:'REAL'},{status:'PUBLISHED',executionMode:'REAL'}];
  assert.equal(publicationCandidates(post,{mode:'REAL',retry:true}).length,1);
  assert.equal(publicationCandidates(post,{mode:'SIMULATION',retry:true}).length,1);
});
test('status real exige todos os destinos publicados e preserva alertas de resultado desconhecido',()=>{
  assert.equal(overall(publication(['PUBLISHED','PUBLISHED'])),'PUBLISHED');
  assert.equal(overall(publication(['PUBLISHED','FAILED'])),'PARTIAL');
  assert.equal(overall(publication(['PUBLISHED','UNKNOWN'])),'UNKNOWN');
  assert.equal(overall(publication(['SENDING'])),'SENDING');
  assert.match(status('PUBLISHED'),/Publicado no Instagram/);
});
test('comprovante usa somente ID real e permalink HTTPS do Instagram',()=>{
  const receipt={status:'PUBLISHED',executionMode:'REAL',metaMediaId:'178900001',username:'curso.teste',publishedAt:'2026-10-27T12:00:00Z',permalink:'https://www.instagram.com/p/TESTE/'};
  const view=publicationReceipt(receipt);
  assert.match(view.body,/@curso.teste/);assert.match(view.body,/27\/10\/2026/);assert.match(view.body,/Abrir no Instagram/);
  assert.doesNotMatch(view.body,/178900001|Identificador|Publicação confirmada/);
  assert.match(view.body,/rel="noopener noreferrer"/);
  assert.equal(instagramPublicationPermalink('javascript:alert(1)'),null);
  assert.equal(instagramPublicationPermalink('https://instagram.com.evil.example/p/test/'),null);
  assert.equal(instagramPublicationPermalink('https://user:secret@www.instagram.com/p/test/'),null);
  assert.equal(instagramPublicationPermalink('http://www.instagram.com/p/test/'),null);
  assert.doesNotMatch(publicationReceipt({...receipt,permalink:null}).body,/<a /);
  assert.throws(()=>publicationReceipt({...receipt,status:'UNKNOWN'}));
  assert.throws(()=>publicationReceipt({...receipt,metaMediaId:'local-uuid'}));
});
