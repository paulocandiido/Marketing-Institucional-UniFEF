import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {storeLocalShare,loadLocalShare,discardLocalShare,cleanupLocalShares,validShareId,validMultipart,findLocalShare,MAX_SHARED_BODY,SHARE_TTL} from '../src/main/resources/static/assets/share-local.js';
import {shareIntakeModule,isAppleMobile} from '../src/main/resources/static/assets/share-intake.js';
import {publicationVideoType,publicationVideoAccept,publicationUploadError} from '../src/main/resources/static/assets/publication-controls.js';

function storage(){
  const records=new Map();
  const file=name=>({kind:'file',getFile:async()=>{if(!records.has(name))throw Error('not found');const record=records.get(name);return new File(record.parts,name,{lastModified:record.modified});},createWritable:async()=>{
    const parts=[];const writer=new WritableStream({write:value=>parts.push(value),close:()=>records.set(name,{parts,modified:Date.now()})});
    writer.write=async value=>parts.push(value);writer.close=async()=>records.set(name,{parts,modified:Date.now()});return writer;
  }});
  const dir={getDirectoryHandle:async()=>dir,getFileHandle:async(name,options)=>{if(!records.has(name)){if(!options?.create)throw Error('not found');records.set(name,{parts:[],modified:Date.now()});}return file(name);},removeEntry:async name=>records.delete(name),async *entries(){for(const name of [...records.keys()])if(records.has(name))yield[name,file(name)];}};
  Object.defineProperty(globalThis,'navigator',{configurable:true,value:{storage:{getDirectory:async()=>dir}}});return records;
}
function request(text='media',headers={}){return new Request('https://example.test/share-inbox',{method:'POST',body:text,headers:{'Content-Type':'multipart/form-data; boundary=abc',...headers}});}
async function change(records,id,patch){const record=records.get(id+'.json');const data=JSON.parse(await new Blob(record.parts).text());records.set(id+'.json',{...record,parts:[JSON.stringify({...data,...patch})]});}
test('Photos on iPhone can select a video with no known filename extension',()=>{
  assert.ok(publicationVideoAccept.includes('video/*'));
  for(const name of ['FullSizeRender','video.HEVC','IMG_0023.MOV']){const file={name,type:'video/quicktime',size:100000};assert.ok(publicationVideoType(file));assert.equal(publicationUploadError('REEL',file),null);}
  assert.equal(publicationUploadError('REEL',{name:'clip.MOV',type:'',size:100}),null);
  assert.ok(publicationUploadError('REEL',{name:'not-video',type:'text/plain',size:100}));
});
test('Apple guidance includes iPad desktop mode',()=>{
  assert.equal(isAppleMobile({userAgent:'iPhone'}),true);assert.equal(isAppleMobile({platform:'MacIntel',maxTouchPoints:5}),true);
  assert.equal(isAppleMobile({platform:'MacIntel',maxTouchPoints:0}),false);assert.equal(isAppleMobile({userAgent:'Android'}),false);
});
test('temporary browser handoff streams the original and binds an authenticated owner',async()=>{
  const records=storage();const id=await storeLocalShare(request(), 'owner');assert.ok(validShareId(id));assert.equal(records.size,2);
  const pending=await loadLocalShare(id,'owner');assert.equal(await pending.body.text(),'media');assert.ok(validMultipart(pending.contentType));
  await assert.rejects(loadLocalShare(id,'other'),/outra conta/);assert.equal(records.size,0);
});
test('anonymous handoff can be explicitly accepted after login and is not automatically uploaded',async()=>{
  storage();const id=await storeLocalShare(request());const pending=await loadLocalShare(id,'logged-in-owner');assert.equal(pending.ownerId,null);assert.equal(await pending.body.text(),'media');await discardLocalShare(id);
});
test('expired or incomplete local media is unavailable; logout removes originals',async()=>{
  const records=storage();let id=await storeLocalShare(request());await change(records,id,{expiresAt:Date.now()-1});
  await assert.rejects(loadLocalShare(id,'owner'),/expirou/);assert.equal(records.size,0);
  id=await storeLocalShare(request());await change(records,id,{size:900});await assert.rejects(loadLocalShare(id,'owner'),/incompleto/);
  await cleanupLocalShares(true);assert.equal(records.size,0);
});
test('parallel shares cannot bypass single pending handoff quota',async()=>{
  const records=storage();const results=await Promise.allSettled([storeLocalShare(request('one')),storeLocalShare(request('two'))]);
  assert.equal(results.filter(result=>result.status==='fulfilled').length,1);assert.equal(records.size,2);await cleanupLocalShares(true);
});
test('fresh orphan bodies block another share and old orphans are cleaned',async()=>{
  const records=storage(),id=crypto.randomUUID();records.set(id+'.body',{parts:['orphan'],modified:Date.now()});
  await assert.rejects(storeLocalShare(request()),/aguardando/);records.get(id+'.body').modified=Date.now()-SHARE_TTL-1;
  const received=await storeLocalShare(request());assert.equal(records.has(id+'.body'),false);await discardLocalShare(received);
});
test('invalid content type, cross-site and oversized streams fail without keeping partial media',async()=>{
  const records=storage();await assert.rejects(storeLocalShare(request('data',{'Sec-Fetch-Site':'cross-site'})),/aplicativo/);
  await assert.rejects(storeLocalShare(request('data',{'Content-Type':'text/plain'})),/arquivo/);
  const body=new ReadableStream({start(controller){controller.enqueue({byteLength:MAX_SHARED_BODY+1});controller.close();}});
  await assert.rejects(storeLocalShare({headers:new Headers({'Content-Type':'multipart/form-data; boundary=abc'}),body}),/1 GB/);assert.equal(records.size,0);
});
test('service worker only handles local share POST and never mutates a protected API',async()=>{
  storage();const handlers=new Map(),network=[];globalThis.self={location:{origin:'https://example.test'},addEventListener:(name,callback)=>handlers.set(name,callback),clients:{claim:async()=>{}}};
  const originalFetch=globalThis.fetch;globalThis.fetch=async(url,options)=>{network.push({url,options});return Response.json({id:'owner'});};
  try{
    await import('../src/main/resources/static/share-worker.js');
    let response;handlers.get('fetch')({request:request(),respondWith:value=>response=value});response=await response;
    assert.equal(response.status,303);assert.match(response.headers.get('Location'),/#\/receive\/local\/[a-f0-9-]+$/);assert.equal(network.length,1);assert.equal(network[0].url,'/api/me');assert.equal(network[0].options.method,undefined);
    let intercepted=false;handlers.get('fetch')({request:new Request('https://example.test/api/publications'),respondWith:()=>intercepted=true});assert.equal(intercepted,false);
  }finally{globalThis.fetch=originalFetch;delete globalThis.self;}
});
function dom(){const nodes=new Map();for(const id of ['receive-error','receive-progress','receive-file','install-share-app','received-list','local-received'])nodes.set('#'+id,{textContent:'',innerHTML:'',disabled:false,events:{},addEventListener(name,callback){this.events[name]=callback;},querySelectorAll:()=>[]});globalThis.document={querySelector:key=>nodes.get(key),querySelectorAll:()=>[]};return nodes;}
test('receiving page makes no automatic upload and does not leak an old async result after navigation',async()=>{
  storage();dom();let resolve;const calls=[],person={id:'owner',name:'Ana',username:'ana',role:'MARKETING'};
  const module=shareIntakeModule({me:()=>person,setContent:()=>{},api:path=>{calls.push(path);return new Promise(done=>resolve=done);}});
  const rendering=module.render('receive');await new Promise(setImmediate);assert.deepEqual(calls,['/incoming-media']);module.cleanup();resolve([{title:'Old data',id:crypto.randomUUID()}]);await rendering;
  assert.equal(document.querySelector('#received-list').innerHTML,'');delete globalThis.document;
});
test('pending local handoff is recoverable only for its owner',async()=>{
  storage();const id=await storeLocalShare(request(),'owner');assert.equal(await findLocalShare('other'),null);assert.equal(await findLocalShare('owner'),id);await discardLocalShare(id);
});
test('manifest accepts media without preselected destinations and uses multipart POST',async()=>{
  const manifest=JSON.parse(await readFile(new URL('../src/main/resources/static/manifest.webmanifest',import.meta.url),'utf8'));
  assert.equal(manifest.share_target.method,'POST');assert.equal(manifest.share_target.enctype,'multipart/form-data');assert.equal(manifest.share_target.action,'/share-inbox');assert.ok(manifest.share_target.params.files[0].accept.includes('video/quicktime'));
});
