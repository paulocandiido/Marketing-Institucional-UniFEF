import test from 'node:test';
import assert from 'node:assert/strict';
import {filterEditorTargets,updateVisibleTargets,editorTargetRows} from '../src/main/resources/static/assets/editor-targets.js';
import {overviewPage} from '../src/main/resources/static/assets/overview.js';
import {publicationCandidates,publicationNextStep} from '../src/main/resources/static/assets/publication-controls.js';

const targets=[
  {id:'sistemas',displayName:'Sistemas de Informação',username:'curso.sistemas',type:'COURSE'},
  {id:'administracao',displayName:'Administração',username:'curso.adm',type:'COURSE'},
  {id:'oficial',displayName:'FEF Institucional',username:'instituicaofef',type:'INSTITUTIONAL'}
];

test('busca destinos por acentos, palavras e @ sem incluir perfis fora dos resultados',()=>{
  const selected=new Map();
  assert.deepEqual(filterEditorTargets(targets,selected,{query:'  SISTEMAS informacao '}).map(t=>t.id),['sistemas']);
  assert.deepEqual(filterEditorTargets(targets,selected,{query:'administracao'}).map(t=>t.id),['administracao']);
  assert.deepEqual(filterEditorTargets(targets,selected,{query:'@instituicaofef'}).map(t=>t.id),['oficial']);
  assert.deepEqual(filterEditorTargets(targets,selected,{query:'inexistente'}),[]);
});

test('Direção acompanha publicações sem pedidos de aprovação na política atual',()=>{
  const html=overviewPage({name:'João',role:'MANAGEMENT'},{content:[{id:'p',title:'Conteúdo institucional',format:'POST',destinations:[{username:'fef',status:'DRAFT',canApprove:false}]}]});
  assert.ok(html.includes('Conteúdo institucional')&&html.includes('Publicações recentes'));
  assert.ok(!html.includes('Ver aprovações')&&!html.includes('Para aprovar')&&!html.includes('Nova publicação'));
});

test('editor diferencia curso de origem, outro curso e institucional sem exigir Direção',()=>{
  const rows=[{...targets[0],courseId:'si'},{...targets[1],courseId:'adm'},targets[2]];
  const selected=new Map(rows.map(t=>[t.id,{caption:'',requestApproval:false}]));
  const html=editorTargetRows(rows,selected,'COORDINATION',{sourceCourseId:'si'});
  assert.equal((html.match(/Outro curso:/g)||[]).length,1);
  assert.equal((html.match(/O Marketing receberá/g)||[]).length,2);
  assert.ok(!html.includes('Aprovação da Direção'));
});

test('rascunho da Coordenação precisa chegar ao Marketing antes de poder confirmar',()=>{
  const p={originRole:'COORDINATION',canSubmit:true,destinations:[{status:'DRAFT',requiredApprover:'NONE',approval:'NOT_REQUIRED'}]};
  assert.deepEqual(publicationCandidates(p),[]);
  p.destinations[0].status='REQUESTED';
  assert.equal(publicationNextStep(p,{role:'MARKETING'}),'Encaminhar solicitação');
  p.destinations[0].status='READY';
  assert.equal(publicationCandidates(p).length,1);
});

test('selecionar resultados não inclui o institucional oculto nem perde personalizações existentes',()=>{
  const existing={caption:'Legenda preservada',requestApproval:true};
  const selected=new Map([['sistemas',existing]]);
  const visible=filterEditorTargets(targets,selected,{query:'curso.'});
  assert.equal(updateVisibleTargets(selected,visible,true),true);
  assert.deepEqual([...selected.keys()],['sistemas','administracao']);
  assert.equal(selected.get('sistemas'),existing);
  assert.deepEqual(selected.get('administracao'),{caption:'',requestApproval:false});
  assert.equal(updateVisibleTargets(selected,visible,true),false);
});

test('desmarcar resultados conserva destinos e aprovações opcionais fora da busca',()=>{
  const selected=new Map(targets.map(t=>[t.id,{caption:t.id,requestApproval:true}]));
  const before=selected.get('oficial');
  const visible=filterEditorTargets(targets,selected,{query:'administracao'});
  updateVisibleTargets(selected,visible,false);
  assert.deepEqual([...selected.keys()],['sistemas','oficial']);
  assert.equal(selected.get('oficial'),before);
  assert.equal(updateVisibleTargets(selected,[],false),false);
});

test('revisar selecionados combina a busca e mantém a ordem e o conteúdo da seleção',()=>{
  const selected=new Map([['oficial',{caption:'Oficial',requestApproval:true}],['sistemas',{caption:'Curso',requestApproval:false}]]);
  const snapshot=JSON.stringify([...selected]);
  assert.deepEqual(filterEditorTargets(targets,selected,{selectedOnly:true}).map(t=>t.id),['sistemas','oficial']);
  assert.deepEqual(filterEditorTargets(targets,selected,{selectedOnly:true,query:'administracao'}),[]);
  assert.deepEqual(filterEditorTargets(targets,selected,{selectedOnly:true,query:'sistemas'}).map(t=>t.id),['sistemas']);
  assert.equal(JSON.stringify([...selected]),snapshot);
});

test('linhas escapam conteúdo e preservam a aprovação institucional e os papéis',()=>{
  const rows=[{id:'" onfocus="x',displayName:'<script>curso</script>',username:'a&b',type:'COURSE'},targets[2]];
  const selected=new Map(rows.map(t=>[t.id,{caption:'<img src=x>',requestApproval:true}]));
  const marketing=editorTargetRows(rows,selected,'MARKETING',{institutionalApprovalRequired:true});
  assert.ok(!marketing.includes('<script>')&&!marketing.includes('<img src=x>'));
  assert.ok(marketing.includes('&lt;script&gt;curso&lt;/script&gt;')&&marketing.includes('&lt;img src=x&gt;'));
  assert.ok(marketing.includes('Aprovação da Direção'));
  assert.equal((marketing.match(/data-optional=/g)||[]).length,1);
  assert.ok(marketing.includes('data-optional="&quot; onfocus=&quot;x" checked'));
  const coordinator=editorTargetRows(rows,selected,'COORDINATION');
  assert.ok(!coordinator.includes('data-optional='));
  assert.ok(coordinator.includes('Outro curso: o Marketing solicitará aprovação'));
  assert.ok(!coordinator.includes('Aprovação da Direção'));
});
