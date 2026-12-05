package com.mkservice.mkoperation.integration.meta;

import java.time.Instant;
import java.util.Set;

/** Does not expose any publishing operation. */
public interface MetaGateway {
    Grant exchangeCode(String code);
    Identity identity(String accessToken);
    Grant refresh(String accessToken);

    record Grant(String accessToken, Instant issuedAt, Instant expiresAt, Set<String> scopes) {
        public Grant { scopes = Set.copyOf(scopes); }

        @Override
        public String toString() {
            return "Grant[accessToken=REDACTED, issuedAt=" + issuedAt + ", expiresAt=" + expiresAt + ", scopes=" + scopes + "]";
        }
    }

    record Identity(String userId, String username, String accountType) { }
}
