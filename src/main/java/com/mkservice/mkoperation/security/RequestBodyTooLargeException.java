package com.mkservice.mkoperation.security;

/** Contains no supplied value or request body. */
public final class RequestBodyTooLargeException extends java.io.IOException {
    public RequestBodyTooLargeException(){super("Solicitação excede o limite permitido.");}
    public static boolean causedBy(Throwable failure){
        for(int depth=0;failure!=null&&depth<20;depth++,failure=failure.getCause())
            if(failure instanceof RequestBodyTooLargeException)return true;
        return false;
    }
}
