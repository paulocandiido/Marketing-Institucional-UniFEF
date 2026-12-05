import {h,field,modal,toast,date} from './ui.js';

export function invitationLink(path,origin){
  const base=new URL(origin);
  if(!['http:','https:'].includes(base.protocol)||base.username||base.password||!/^\/#\/activate\?token=[A-Za-z0-9_-]{43}$/.test(path))throw Error('Link de ativação inválido.');
  return base.origin+path;
}

export function invitationForm(courses=[]){
  return `<div class="form-grid">${field('Nome completo','name','text','','required maxlength="150"')}${field('Usuário','username','text','','required pattern="[a-zA-Z0-9._ \\-]{3,100}" maxlength="100" autocomplete="off" autocapitalize="none" spellcheck="false"')}${field('E-mail','email','email','','required maxlength="254"')}<div class="field"><label for="role">Área</label><select id="role" name="role"><option value="MARKETING">Marketing</option><option value="COORDINATION">Coordenação</option><option value="MANAGEMENT">Direção</option></select></div></div>
    <div data-invite-publish><label class="check"><input type="checkbox" name="canPublish"> Publicação e agendamento</label></div>
    <div data-invite-courses hidden><label>Cursos da Coordenação</label><div class="checkbox-group">${courses.filter(c=>c.active).map(c=>`<label class="check"><input type="checkbox" name="course" value="${h(c.id)}">${h(c.name)}</label>`).join('')}</div></div>
    <p class="help-note">Entregue o link de ativação à pessoa cadastrada. Ela escolherá a senha em até 24 horas.</p>`;
}

export function userInvitationModule(ctx){
  function showIssued(issued){
    let link=invitationLink(issued.activationPath,window.location.origin);
    const dialog=modal('Link de ativação pronto',`<p>Entregue o link somente à pessoa cadastrada. Ela definirá a própria senha.</p><p class="muted">Válido até ${h(date(issued.expiresAt))}. Ao gerar outro, o anterior deixa de valer.</p><button type="button" class="btn primary" data-copy-link>Copiar link de ativação</button><div class="field space-top" data-manual-copy hidden><label for="invitation-link">Selecione e copie o link</label><input id="invitation-link" readonly autocomplete="off" spellcheck="false"></div><p class="help-note">Copie o link antes de fechar.</p>`,null);
    const button=dialog.querySelector('[data-copy-link]');
    button.onclick=async()=>{
      try{await navigator.clipboard.writeText(link);button.textContent='Link copiado';}
      catch{const box=dialog.querySelector('[data-manual-copy]');box.hidden=false;const input=box.querySelector('input');input.value=link;input.focus();input.select();}
    };
    dialog.addEventListener('close',()=>{link=null;if(dialog.contains(button))dialog.replaceChildren();},{once:true});
  }
  function issueDialog(title,body,issue){
    if(ctx.me()?.role!=='MANAGEMENT')return;
    const viewer=ctx.me().id;let issued=null;
    const dialog=modal(title,body,async form=>{
      issued=await issue(form);
      try{await ctx.refreshUsers();}catch(error){toast(error.message);}
    },'Gerar link de ativação');
    dialog.addEventListener('close',()=>{if(issued&&ctx.me()?.id===viewer&&ctx.me()?.role==='MANAGEMENT')showIssued(issued);issued=null;},{once:true});
    return dialog;
  }
  function create(courses){
    const dialog=issueDialog('Novo usuário',invitationForm(courses),async form=>{
      const values=Object.fromEntries(new FormData(form));
      const courseIds=values.role==='COORDINATION'?[...form.querySelectorAll('[name="course"]:checked')].map(c=>c.value):[];
      if(values.role==='COORDINATION'&&!courseIds.length)throw Error('Selecione ao menos um curso para a Coordenação.');
      return ctx.api('/users/invitations',{method:'POST',body:{name:values.name,username:values.username,email:values.email,role:values.role,courseIds,canPublish:values.role==='MARKETING'&&form.elements.canPublish.checked}});
    });
    if(!dialog)return;
    dialog.querySelector('[name="role"]').onchange=event=>{
      dialog.querySelector('[data-invite-publish]').hidden=event.target.value!=='MARKETING';
      dialog.querySelector('[data-invite-courses]').hidden=event.target.value!=='COORDINATION';
    };
  }
  function reissue(id){issueDialog('Gerar novo link','<p>O link anterior deixará de valer. A pessoa continuará com a área, os cursos e as permissões definidos pela Direção.</p>',()=>ctx.api(`/users/${id}/invitation`,{method:'POST',body:{}}));}
  return {create,reissue};
}
