import test from 'node:test';
import assert from 'node:assert/strict';
import {workspaceQuery,workspaceLinks,workspaceEmpty,workspaceModule} from '../src/main/resources/static/assets/workspace.js';
import {publicationConfirmation} from '../src/main/resources/static/assets/publication-controls.js';
import {needsReauthentication} from '../src/main/resources/static/assets/account-security.js';
test('reautenticação reconhece o contrato do filtro e não repete uma negação comum',()=>{
  assert.equal(needsReauthentication(403,{title:'REAUTH_REQUIRED: Confirme sua identidade.'}),true);
  assert.equal(needsReauthentication(403,{detail:'REAUTH_REQUIRED: Confirme sua identidade.'}),true);
  assert.equal(needsReauthentication(403,{title:'Operação não autorizada.'}),false);
  assert.equal(needsReauthentication(401,{title:'REAUTH_REQUIRED: sessão encerrada'}),false);
});
test('busca inclui filtros e paginação sem perder caracteres de título ou perfil',()=>{
  const url=new URL('https://test.invalid'+workspaceQuery('agenda',{page:3,q:'A & B',profile:'@curso',from:'2026-10-01',to:'2026-10-31',format:'REEL',status:'SCHEDULED'}));
  assert.equal(url.searchParams.get('q'),'A & B');assert.equal(url.searchParams.get('page'),'3');assert.equal(url.searchParams.get('profile'),'@curso');assert.equal(url.searchParams.get('from'),'2026-10-01');assert.equal(url.searchParams.get('format'),'REEL');
});
test('Coordenação conserva suas três abas sem menu adicional de workspace',()=>{assert.equal(workspaceLinks({role:'COORDINATION'}),'');assert.ok(workspaceLinks({role:'MARKETING'}).includes('publications/agenda'));});
test('filtro ou página vazia não afirma que o cadastro inteiro está vazio',()=>{
  assert.ok(workspaceEmpty('approvals',{role:'COORDINATION'}).includes('Nenhum pedido para aprovar'));
  for(const state of [{q:'<script>'},{page:1},{status:'FAILED'}]){
    const html=workspaceEmpty('all',{role:'MARKETING'},state);
    assert.ok(html.includes('Nenhum resultado'));assert.ok(!html.includes('Nenhuma publicação ainda'));assert.ok(!html.includes('<script>'));
  }
});
test('listas vazias não dependem dos botões de paginação ausentes',async()=>{
  const previous={document:globalThis.document,window:globalThis.window,requestAnimationFrame:globalThis.requestAnimationFrame};
  try{
    globalThis.document={querySelector:key=>['#workspace-prev','#workspace-next'].includes(key)?null:{},querySelectorAll:()=>[]};
    globalThis.window={scrollTo(){}};globalThis.requestAnimationFrame=callback=>callback();
    for(const kind of ['all','requests','approvals','published','agenda','report']){
      let html='';
      const module=workspaceModule({me:()=>({id:'synthetic',role:kind==='requests'?'COORDINATION':'MANAGEMENT'}),api:async()=>({content:[],page:0,hasNext:false}),setContent:value=>{html=value;}});
      await module.list(kind);
      assert.ok(!html.includes('<table'));assert.ok(!html.includes('id="workspace-next"'));assert.ok(html.includes('id="workspace-filters"'));
      module.cleanup();
    }
  }finally{Object.assign(globalThis,previous);}
});

test('navegação de publicações identifica somente a consulta atual',()=>{
  for(const [active,path] of [['all','publications'],['agenda','publications/agenda'],['library','publications/library'],['report','publications/report']]){
    const html=workspaceLinks({role:'MARKETING'},active);
    assert.equal((html.match(/aria-current="page"/g)||[]).length,1);
    assert.ok(html.includes(`href="#/${path}" aria-current="page"`));
    assert.equal(workspaceLinks({role:'COORDINATION'},active),'');
  }
  assert.ok(!workspaceLinks({role:'MANAGEMENT'},'approvals').includes('aria-current="page"'));
});
test('conferência mostra cada legenda e a ordem das mídias sem executar HTML',()=>{
  const p={canPublish:true,simulationEnabled:true,format:'CAROUSEL',revision:3,caption:'geral',media:[{url:'/first.jpg'},{url:'/second.jpg'}],destinations:[{accountId:'1',username:'a',status:'READY',approval:'APPROVED',caption:'<script>teste</script>'},{accountId:'2',username:'b',status:'READY',approval:'NOT_REQUIRED',caption:'Legenda B'}]};
  const html=publicationConfirmation(p).body;assert.ok(html.includes('Legenda B'));assert.ok(html.includes('&lt;script&gt;teste&lt;/script&gt;'));assert.ok(!html.includes('<script>'));assert.ok(html.includes('Imagem 2 na ordem de envio'));assert.ok(html.includes('Versão 3'));
});
