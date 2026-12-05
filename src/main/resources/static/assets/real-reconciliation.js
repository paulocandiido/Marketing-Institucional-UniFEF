import {h,modal,date,toast,field,formatName} from './ui.js';
import {instagramPublicationPermalink} from './publication-controls.js';

export function reconciliationEvidence(proof){
  const url=instagramPublicationPermalink(proof.permalink);if(!url)throw Error('Comprovante inválido.');
  return `<p>Confira visualmente se esta publicação é o conteúdo que ficou sem confirmação.</p><p><strong>@${h(proof.username)}</strong> · ${h(formatName(proof.format))} · ${h(date(proof.publishedAt))}</p><p class="caption-text">${h(proof.caption||'Sem legenda no Instagram.')}</p><p><a class="btn" href="${h(url)}" target="_blank" rel="noopener noreferrer">Abrir no Instagram</a></p><label class="check"><input type="checkbox" name="reviewed" required> Conferi a mídia, a legenda e o perfil no Instagram.</label>${field('Digite CONFIRMAR para vincular este comprovante','confirmation','text','','required pattern="CONFIRMAR" autocomplete="off"')}<p class="help-note">Esta ação registra um envio já realizado. Não publica nem repete o conteúdo.</p>`;
}
export async function reconcileReal(publication,destination,{api,updated,me}){
  const viewer=me();if(!viewer||!publication.canPublish)return;
  let candidates=[],warning='';
  try{candidates=await api(`/publications/destinations/${destination.id}/reconciliation/candidates`,{method:'POST',body:{revision:publication.revision}});}catch(error){warning=error.message;}
  if(me()?.id!==viewer.id)return;
  let proof=null;
  const dialog=modal('Conferir envio no Instagram',`<p>Destino: <strong>@${h(destination.username)}</strong>. O reenvio continuará bloqueado até existir um comprovante válido.</p>${warning?`<p class="help-note">${h(warning)}</p>`:''}${candidates.length?`<div class="field"><label for="candidate">Publicações recentes para conferir</label><select id="candidate"><option value="">Selecione a publicação ou informe outro ID</option>${candidates.map(c=>`<option value="${h(c.mediaId)}">${h(date(c.publishedAt))} · ${h(c.caption?.slice(0,70)||formatName(c.format))}</option>`).join('')}</select></div>`:'<p class="help-note">Nenhum candidato foi encontrado entre as publicações recentes consultadas. Isso não comprova que o envio falhou.</p>'}${field('ID da mídia retornado pela Meta','mediaId','text','','required pattern="[0-9]{1,100}" maxlength="100" autocomplete="off"')}`,async form=>{
    proof=await api(`/publications/destinations/${destination.id}/reconciliation/inspect`,{method:'POST',body:{revision:publication.revision,mediaId:form.elements.mediaId.value}});
  },'Conferir comprovante');
  dialog.querySelector('#candidate')?.addEventListener('change',event=>{dialog.querySelector('[name="mediaId"]').value=event.target.value;});
  dialog.addEventListener('close',()=>{
    if(!proof||me()?.id!==viewer.id)return;
    modal('Vincular publicação já realizada',reconciliationEvidence(proof),async form=>{
      if(!form.elements.reviewed.checked)throw Error('Confira o conteúdo antes de continuar.');
      await api(`/publications/destinations/${destination.id}/reconciliation`,{method:'POST',body:{revision:publication.revision,mediaId:proof.mediaId,confirmation:form.elements.confirmation.value}});
      toast('Comprovante verificado e vinculado. Nenhuma publicação foi repetida.');await updated();
    },'Vincular comprovante');
  },{once:true});
}
