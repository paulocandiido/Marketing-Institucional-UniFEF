import {modal,toast} from './ui.js';

export function editorProtection(){
  let dirty=false,saving=false,dispose=()=>{},pending=null;
  const unload=event=>{if(dirty){event.preventDefault();event.returnValue='';}};
  function clear(){dirty=false;saving=false;dispose();dispose=()=>{};window.removeEventListener('beforeunload',unload);}
  function track(form){
    clear();const change=event=>{if(!['target-search','preview-target'].includes(event.target.id))dirty=true;};
    const click=event=>{if(event.target.closest('[data-media-move],[data-media-remove],[data-format],#select-all,#select-none,[data-library-pick]'))dirty=true;};
    form.addEventListener('input',change);form.addEventListener('change',change);form.addEventListener('click',click);
    window.addEventListener('beforeunload',unload);
    dispose=()=>{form.removeEventListener('input',change);form.removeEventListener('change',change);form.removeEventListener('click',click);};
  }
  function mayLeave(){
    if(saving){toast('Aguarde a conclusão do salvamento antes de trocar de tela.');return Promise.resolve(false);}
    if(!dirty)return Promise.resolve(true);if(pending)return pending;
    pending=new Promise(resolve=>{
      let leave=false;
      const dialog=modal('Sair sem salvar?','<p>Existem alterações neste rascunho que ainda não foram salvas.</p>',async()=>{leave=true;clear();},'Sair sem salvar');
      dialog.querySelector('.modal-footer [data-close]').textContent='Continuar editando';
      dialog.addEventListener('close',()=>{pending=null;resolve(leave);},{once:true});
    });return pending;
  }
  return {track,clear,mayLeave,setSaving:value=>{saving=value;},markDirty:()=>{dirty=true;}};
}
