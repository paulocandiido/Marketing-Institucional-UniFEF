package com.mkservice.mkoperation.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238, SHA-1, 30 seconds; caller persists the last accepted counter. */
public final class Totp {
    private Totp() { }
    public static String code(byte[] secret,long counter,int digits){
        try{var mac=Mac.getInstance("HmacSHA1");mac.init(new SecretKeySpec(secret,"HmacSHA1"));
            byte[] digest=mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());int offset=digest[digest.length-1]&15;
            int number=ByteBuffer.wrap(digest,offset,4).getInt()&0x7fffffff;
            int modulus=digits==8?100000000:1000000;return String.format(java.util.Locale.ROOT,"%0"+digits+"d",number%modulus);
        }catch(Exception e){throw new IllegalStateException("Não foi possível validar o segundo fator.");}
    }
    public static long verify(byte[] secret,String supplied,long seconds,long last){
        if(supplied==null||!supplied.matches("[0-9]{6}"))return -1;
        for(long step=seconds/30-1;step<=seconds/30+1;step++)if(step>last&&MessageDigest.isEqual(code(secret,step,6).getBytes(StandardCharsets.US_ASCII),supplied.getBytes(StandardCharsets.US_ASCII)))return step;
        return -1;
    }
    public static String base32(byte[] bytes){String alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";var out=new StringBuilder();int buffer=0,bits=0;for(byte b:bytes){buffer=(buffer<<8)|(b&255);bits+=8;while(bits>=5){bits-=5;out.append(alphabet.charAt((buffer>>bits)&31));}}if(bits>0)out.append(alphabet.charAt((buffer<<(5-bits))&31));return out.toString();}
}
