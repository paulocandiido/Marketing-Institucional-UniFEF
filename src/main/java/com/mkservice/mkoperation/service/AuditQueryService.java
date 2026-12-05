package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.dto.AuditDtos.*;
import com.mkservice.mkoperation.repository.AuditQueryStore;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import com.mkservice.mkoperation.security.CurrentActor;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static java.util.Map.entry;

@Service
@Transactional(readOnly=true)
public class AuditQueryService {
    private static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
    private static final Map<String,String> CATEGORIES=Map.of("ACCESS","USER","COURSE","COURSE","INSTAGRAM","INSTAGRAM_ACCOUNT","PUBLICATION","PUBLICATION");
    private static final Map<String,String> ACTIONS=Map.ofEntries(
            entry("INITIAL_MANAGEMENT_CREATED","Acesso inicial da Direção criado"),entry("LOGIN_SUCCEEDED","Entrou no sistema"),
            entry("USER_CREATED","Pessoa cadastrada"),entry("USER_STATUS_CHANGED","Acesso alterado"),entry("USER_ACCESS_REVOKED","Acesso revogado"),entry("USER_ACCESS_RESTORED","Acesso reativado"),
            entry("USER_ACTIVATION_LINK_ISSUED","Link de ativação gerado"),entry("USER_ACTIVATION_LINK_REISSUED","Novo link de ativação gerado"),entry("USER_ACCOUNT_ACTIVATED","Acesso ativado pela pessoa"),
            entry("PUBLISHING_PERMISSIONS_CHANGED","Permissões de publicação alteradas"),entry("COURSE_CREATED","Curso cadastrado"),
            entry("USER_COURSE_LINKED","Pessoa vinculada ao curso"),entry("USER_COURSE_UNLINKED","Vínculo com curso retirado"),
            entry("LOCAL_DEMO_INITIALIZED","Ambiente local preparado"),entry("INSTAGRAM_ACCOUNT_REGISTERED","Perfil cadastrado"),entry("INSTAGRAM_ACCOUNT_UPDATED","Perfil atualizado"),entry("INSTAGRAM_ACCOUNT_STATUS_CHANGED","Disponibilidade do perfil alterada"),
            entry("INSTAGRAM_AUTHORIZATION_STARTED","Conexão com Instagram iniciada"),entry("INSTAGRAM_AUTHORIZATION_FAILED","Conexão com Instagram não concluída"),entry("INSTAGRAM_AUTHORIZATION_CANCELLED","Conexão com Instagram cancelada"),
            entry("INSTAGRAM_CONNECTED","Perfil conectado ao Instagram"),entry("INSTAGRAM_DISCONNECTED","Perfil desconectado"),entry("INSTAGRAM_AUTHORIZATION_REFRESHED","Conexão com Instagram renovada"),entry("INSTAGRAM_REAUTHORIZATION_REQUIRED","Perfil precisa ser reconectado"),
            entry("PASSWORD_RECOVERY_LINK_ISSUED","Link de recuperação de senha gerado"),entry("USER_PASSWORD_RECOVERED","Senha recuperada"),
            entry("PASSWORD_RECOVERY_EMAIL_ISSUED","Recuperação por e-mail solicitada"),entry("PASSWORD_RECOVERY_EMAIL_SENT","E-mail de recuperação encaminhado"),entry("PASSWORD_RECOVERY_EMAIL_FAILED","E-mail de recuperação não enviado"),
            entry("USER_PASSWORD_CHANGED","Senha alterada pela própria pessoa"),entry("MANAGEMENT_RECOVERY_KEY_ISSUED","Chave de emergência pessoal gerada"),entry("REAL_PUBLICATION_RECONCILED","Comprovante conferido e vinculado"),
            entry("PUBLICATION_DUPLICATED","Conteúdo duplicado como rascunho"),entry("PUBLICATION_REVIEW_COMMENTED","Comentário de revisão registrado"),entry("MFA_ENABLED","Segundo fator ativado"),entry("MFA_DISABLED","Segundo fator desativado"),
            entry("SHARED_MEDIA_RECEIVED","Arquivo recebido para revisão"),entry("SHARED_MEDIA_DISCARDED","Arquivo recebido descartado"),
            entry("PUBLICATION_CREATED","Conteúdo criado"),entry("PUBLICATION_REVISED","Conteúdo revisado"),entry("PUBLICATION_REQUESTED","Publicação solicitada ao Marketing"),
            entry("APPROVALS_REQUESTED","Aprovações encaminhadas"),entry("DESTINATION_APPROVED","Destino aprovado"),entry("DESTINATION_REJECTED","Destino reprovado"),
            entry("DESTINATION_SCHEDULE_CONFIRMED","Envio ou agendamento autorizado"),entry("PUBLICATION_SUSPENDED","Envio suspenso"),
            entry("SIMULATION_CONFIRMED","Simulação autorizada"),entry("SIMULATION_SCHEDULED","Simulação agendada"),entry("SIMULATION_RECONCILED","Resultado da simulação conferido"),entry("DESTINATION_SIMULATION_ATTEMPTED","Tentativa de simulação executada"),entry("SCHEDULED_DESTINATION_BLOCKED","Simulação agendada bloqueada"),
            entry("REAL_PUBLICATION_AUTHORIZED","Envio real autorizado"),entry("REAL_PUBLICATION_CLAIMED","Preparação no Instagram iniciada"),
            entry("REAL_PUBLICATION_CONFIRMED","Destino publicado no Instagram"),entry("REAL_PUBLICATION_FAILED","Envio real falhou"),
            entry("REAL_PUBLICATION_UNKNOWN","Resultado real precisa de conferência"),entry("REAL_PUBLICATION_SUSPENDED","Envio real suspenso"),entry("REAL_PUBLICATION_BLOCKED","Envio real bloqueado")
    );
    private final CurrentActor actor;
    private final AuditQueryStore store;
    public AuditQueryService(CurrentActor actor,AuditQueryStore store){this.actor=actor;this.store=store;}
    public AuditPage list(LocalDate from,LocalDate to,String category,UUID actorId,UserDirectoryView directory,int page,int size){
        actor.requireManagement();
        LocalDate end=to==null?LocalDate.now(ZONE):to;
        if(end.getYear()<1||end.getYear()>9999||from!=null&&(from.getYear()<1||from.getYear()>9999)){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Informe datas entre os anos 1 e 9999.");
        }
        LocalDate start=from==null?end.minusDays(29):from;
        String chosen=category==null?"ALL":category.strip().toUpperCase(Locale.ROOT);
        if(page<0||page>10000||size<1||size>50||start.isAfter(end)||ChronoUnit.DAYS.between(start,end)>365
                ||!chosen.equals("ALL")&&!CATEGORIES.containsKey(chosen)){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Confira a categoria, a página e o período de até 366 dias.");
        }
        var rows=store.find(start.atStartOfDay(ZONE).toInstant(),end.plusDays(1).atStartOfDay(ZONE).toInstant(),CATEGORIES.get(chosen),actorId,directory,page,size);
        return new AuditPage(rows.stream().limit(size).map(row->new Entry(row.id(),row.createdAt(),row.actorName(),ACTIONS.getOrDefault(row.action(),"Atividade registrada"),row.resourceLabel())).toList(),page,size,rows.size()>size,start,end);
    }
}
