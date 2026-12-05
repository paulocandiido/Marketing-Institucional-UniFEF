// Private browser storage for the original handoff only. No API responses or session credentials are cached.
export const SHARE_TTL=15*60*1000,MAX_SHARED_BODY=1_005_000_000;
const folderName='unifef-share-v1',uuid=/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
export function validShareId(value){return typeof value==='string'&&uuid.test(value);}
export function validMultipart(value){return typeof value==='string'&&value.length<=200&&/^multipart\/form-data;\s*boundary=(?:"[A-Za-z0-9'()+_,.\/:=? -]{1,100}"|[A-Za-z0-9'()+_,.\/:=?-]{1,100})$/i.test(value);}
async function directory(){if(!globalThis.navigator?.storage?.getDirectory)throw Error('Este navegador não oferece recebimento direto. Selecione o arquivo na Central.');return(await navigator.storage.getDirectory()).getDirectoryHandle(folderName,{create:true});}
async function remove(dir,id){for(const suffix of ['.json','.body'])try{await dir.removeEntry(id+suffix);}catch{}}
async function metadata(dir,id){if(!validShareId(id))throw Error('Compartilhamento inválido.');const file=await(await dir.getFileHandle(id+'.json')).getFile();if(file.size>4096)throw Error('Compartilhamento inválido.');const data=JSON.parse(await file.text());if(data.id!==id||!validMultipart(data.contentType)||!Number.isFinite(data.expiresAt))throw Error('Compartilhamento inválido.');return data;}
export async function cleanupLocalShares(all=false){
  const dir=await directory();
  for await(const [name,handle]of dir.entries()){
    const id=name.replace(/\.(json|body)$/,'');if(!validShareId(id)||handle.kind!=='file')continue;
    try{const item=await metadata(dir,id);if(all||item.expiresAt<=Date.now())await remove(dir,id);}
    catch{const file=await handle.getFile();if(all||file.lastModified<Date.now()-SHARE_TTL)await remove(dir,id);}
  }
}
let pendingWrite=Promise.resolve();
export function storeLocalShare(request,ownerId=null){
  const receive=()=>store(request,ownerId);
  const operation=globalThis.navigator?.locks?navigator.locks.request('unifef-share-write',receive):pendingWrite.then(receive);
  pendingWrite=operation.catch(()=>{});return operation;
}
async function store(request,ownerId){
  const contentType=request.headers.get('Content-Type');if(!validMultipart(contentType)||!request.body)throw Error('Compartilhe um arquivo de imagem ou vídeo.');
  if(request.headers.get('Sec-Fetch-Site')==='cross-site')throw Error('Abra o compartilhamento pelo aplicativo do celular.');
  await cleanupLocalShares();const dir=await directory();
  for await(const [name]of dir.entries())if(validShareId(name.replace(/\.(json|body)$/,'')))throw Error('Já existe um arquivo recebido aguardando revisão. Abra a Central para usá-lo ou descartá-lo.');
  const id=crypto.randomUUID(),file=await dir.getFileHandle(id+'.body',{create:true});let count=0;
  try{
    const writer=await file.createWritable();
    await request.body.pipeThrough(new TransformStream({transform(chunk,controller){count+=chunk.byteLength;if(count>MAX_SHARED_BODY)throw Error('O compartilhamento excede 1 GB.');controller.enqueue(chunk);}})).pipeTo(writer);
    if(count===0)throw Error('O compartilhamento chegou vazio.');
    const data={id,ownerId:typeof ownerId==='string'?ownerId:null,contentType,expiresAt:Date.now()+SHARE_TTL,size:count};
    const handle=await dir.getFileHandle(id+'.json',{create:true}),output=await handle.createWritable();await output.write(JSON.stringify(data));await output.close();return id;
  }catch(error){await remove(dir,id);throw error;}
}
export async function loadLocalShare(id,userId){
  const dir=await directory();const data=await metadata(dir,id);
  if(data.expiresAt<=Date.now()||(data.ownerId&&data.ownerId!==userId)){await remove(dir,id);throw Error('O compartilhamento expirou ou pertence a outra conta. Compartilhe novamente.');}
  const body=await(await dir.getFileHandle(id+'.body')).getFile();if(body.size!==data.size||body.size>MAX_SHARED_BODY)throw Error('Compartilhamento incompleto. Compartilhe novamente.');return{...data,body};
}
export async function discardLocalShare(id){if(validShareId(id))await remove(await directory(),id);}
export async function findLocalShare(userId){
  await cleanupLocalShares();const dir=await directory();
  for await(const [name]of dir.entries())if(name.endsWith('.json')){
    const id=name.slice(0,-5);try{const item=await metadata(dir,id);if(!item.ownerId||item.ownerId===userId)return id;}catch{}
  }
  return null;
}
