import {modal} from './ui.js';
export function recoveryRequestMarkup(){
  return '<p>Procure a Direção para receber um link de recuperação. Após conferir sua identidade, ela poderá enviá-lo ao seu e-mail cadastrado ou entregá-lo diretamente.</p><p class="help-note">O link vale por uma hora e permite que você escolha sua própria senha.</p><p class="muted">Se você faz parte da Direção e guardou sua chave de emergência, pode usá-la para recuperar sua conta.</p>';
}
export function openRecoveryRequest(){
  return modal('Recuperar senha',recoveryRequestMarkup(),null);
}
