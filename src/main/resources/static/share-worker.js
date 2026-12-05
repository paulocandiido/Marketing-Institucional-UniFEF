import {storeLocalShare} from './assets/share-local.js';

// Deliberately no cache, offline fallback, API replay, background sync or automatic server upload.
self.addEventListener('activate',event=>event.waitUntil(self.clients.claim()));
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url);
  if(url.origin!==self.location.origin||url.pathname!=='/share-inbox'||event.request.method!=='POST')return;
  event.respondWith((async()=>{
    try{
      let owner=null;
      try{const response=await fetch('/api/me',{credentials:'same-origin',cache:'no-store'});if(response.ok)owner=(await response.json()).id;}catch{}
      const id=await storeLocalShare(event.request,owner);
      return Response.redirect(new URL('/#/receive/local/'+id,self.location.origin),303);
    }catch{
      return Response.redirect(new URL('/#/receive/error',self.location.origin),303);
    }
  })());
});
