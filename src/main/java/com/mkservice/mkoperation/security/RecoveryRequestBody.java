package com.mkservice.mkoperation.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;

/** Bounds activation/recovery JSON, including requests without Content-Length. */
final class RecoveryRequestBody extends HttpServletRequestWrapper {
    private final ServletInputStream input;
    RecoveryRequestBody(HttpServletRequest request)throws IOException{this(request,4096);}
    RecoveryRequestBody(HttpServletRequest request,int maximum)throws IOException{
        super(request);var original=request.getInputStream();
        input=new ServletInputStream(){int count;
            @Override public int read()throws IOException{int value=original.read();if(value!=-1&&++count>maximum)throw new RequestBodyTooLargeException();return value;}
            @Override public int read(byte[] bytes,int offset,int length)throws IOException{if(length==0)return 0;int read=original.read(bytes,offset,Math.min(length,Math.max(1,maximum+1-count)));if(read>0&&(count+=read)>maximum)throw new RequestBodyTooLargeException();return read;}
            @Override public boolean isFinished(){return original.isFinished();}@Override public boolean isReady(){return original.isReady();}
            @Override public void setReadListener(ReadListener listener){original.setReadListener(listener);}@Override public void close()throws IOException{original.close();}
        };
    }
    @Override public ServletInputStream getInputStream(){return input;}
    @Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));}
}
