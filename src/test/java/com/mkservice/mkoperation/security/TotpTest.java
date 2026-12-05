package com.mkservice.mkoperation.security;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TotpTest {
    @Test void matchesRfc6238Sha1Vectors(){byte[] key="12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        long[] times={59,1111111109,1111111111,1234567890,2000000000,20000000000L};String[] expected={"94287082","07081804","14050471","89005924","69279037","65353130"};
        for(int i=0;i<times.length;i++)assertEquals(expected[i],Totp.code(key,times[i]/30,8));
    }
    @Test void rejectsReplayWrongCodesAndOutOfWindow(){byte[] key="12345678901234567890".getBytes(StandardCharsets.US_ASCII);String code=Totp.code(key,12345,6);
        assertEquals(12345,Totp.verify(key,code,12345*30,-1));assertEquals(-1,Totp.verify(key,code,12345*30,12345));assertEquals(-1,Totp.verify(key,code,12350*30,-1));assertEquals(-1,Totp.verify(key,"not-a-code",12345*30,-1));
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",Totp.base32(key));
    }
}
