package com.mkservice.mkoperation.integration.meta;

/** Contains only a locally defined category, never an upstream response or request URL. */
public final class MetaGatewayException extends RuntimeException {
    public enum Reason { AUTHORIZATION, UNAVAILABLE, INVALID_RESPONSE }
    private final Reason reason;

    public MetaGatewayException(Reason reason) {
        super(switch (reason) {
            case AUTHORIZATION -> "A autorização do Instagram precisa ser renovada.";
            case UNAVAILABLE -> "O Instagram está temporariamente indisponível. Tente novamente mais tarde.";
            case INVALID_RESPONSE -> "Não foi possível validar a resposta do Instagram.";
        });
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
