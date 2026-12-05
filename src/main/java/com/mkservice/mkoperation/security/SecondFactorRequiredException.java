package com.mkservice.mkoperation.security;

final class SecondFactorRequiredException extends org.springframework.security.core.AuthenticationException {
    SecondFactorRequiredException(){super("Confirme seu acesso.");}
}
