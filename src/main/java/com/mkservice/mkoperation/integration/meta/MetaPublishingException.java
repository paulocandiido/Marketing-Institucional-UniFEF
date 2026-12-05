package com.mkservice.mkoperation.integration.meta;

/** Fixed categories and bounded numeric codes only; never provider text, bodies or request URLs. */
public final class MetaPublishingException extends RuntimeException {
    public enum Reason { REJECTED, AUTHORIZATION, UNAVAILABLE, UNKNOWN_OUTCOME }
    private final Reason reason;
    private final Integer providerCode;
    private final Integer providerSubcode;

    public MetaPublishingException(Reason reason) {
        this(reason,null,null);
    }

    public MetaPublishingException(Reason reason,Integer code,Integer subcode) {
        super(message(reason,bounded(code),bounded(subcode)));
        this.reason=reason;this.providerCode=bounded(code);this.providerSubcode=bounded(subcode);
    }
    private static String message(Reason reason,Integer code,Integer subcode) {
        String detail=code==null?"":" (Meta "+code+(subcode==null?"":"/"+subcode)+")";
        if(reason==Reason.REJECTED&&Integer.valueOf(9004).equals(code)) {
            return "O Instagram não conseguiu baixar a mídia pelo link temporário"+detail+". A conexão da conta pode continuar ativa; confira o acesso externo ao arquivo antes de reenviar.";
        }
        return switch (reason) {
            case REJECTED -> "O Instagram recusou a operação"+detail+". Confira o perfil, a mídia e a configuração.";
            case AUTHORIZATION -> "A Meta não autorizou a operação"+detail+". Confira a permissão de publicação e a autorização da conta.";
            case UNAVAILABLE -> "Não foi possível comunicar com o Instagram"+detail+". Tente novamente após conferir a situação.";
            case UNKNOWN_OUTCOME -> "O Instagram pode ter recebido a publicação, mas o resultado não foi confirmado. Reconcilie antes de tentar novamente.";
        };
    }

    public Reason reason() { return reason; }
    public Integer providerCode(){return providerCode;}
    public Integer providerSubcode(){return providerSubcode;}
    public String diagnosticCode(String fallback){return providerCode==null?fallback:"META_API_"+providerCode+(providerSubcode==null?"":"_"+providerSubcode);}
    private static Integer bounded(Integer value){return value!=null&&value>=0?value:null;}
}
