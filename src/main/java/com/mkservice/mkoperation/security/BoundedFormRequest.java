package com.mkservice.mkoperation.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The container's getParameter parser cannot bypass an unknown-length form limit. */
final class BoundedFormRequest extends HttpServletRequestWrapper {
    private final byte[] body;
    private final Map<String,String[]> parameters;
    BoundedFormRequest(HttpServletRequest request,int maximum)throws IOException{
        super(request);body=request.getInputStream().readNBytes(maximum+1);
        if(body.length>maximum)throw new RequestBodyTooLargeException();
        var parsed=new LinkedHashMap<String,String[]>();
        String query=request.getQueryString();
        if(query!=null&&query.length()>4096)throw new RequestBodyTooLargeException();
        // Duplicate keys are refused rather than resolved differently by the limiter/authenticator.
        parse(parsed,query);parse(parsed,new String(body,StandardCharsets.UTF_8));parameters=Collections.unmodifiableMap(parsed);
    }
    private static void parse(Map<String,String[]> result,String encoded)throws IOException{
        if(encoded==null||encoded.isEmpty())return;
        for(String pair:encoded.split("&",-1)){
            String[] parts=pair.split("=",2);
            try{
                String key=URLDecoder.decode(parts[0],StandardCharsets.UTF_8);
                String value=parts.length==1?"":URLDecoder.decode(parts[1],StandardCharsets.UTF_8);
                if(result.size()>=20||result.putIfAbsent(key,new String[]{value})!=null)throw new IOException("Formulário inválido.");
            }catch(IllegalArgumentException invalid){throw new IOException("Formulário inválido.");}
        }
    }
    @Override public String getParameter(String key){String[] values=parameters.get(key);return values==null?null:values[0];}
    @Override public String[] getParameterValues(String key){String[] values=parameters.get(key);return values==null?null:values.clone();}
    @Override public Enumeration<String> getParameterNames(){return Collections.enumeration(parameters.keySet());}
    @Override public Map<String,String[]> getParameterMap(){var copy=new LinkedHashMap<String,String[]>();parameters.forEach((k,v)->copy.put(k,v.clone()));return Collections.unmodifiableMap(copy);}
    @Override public ServletInputStream getInputStream(){var bytes=new ByteArrayInputStream(body);return new ServletInputStream(){
        @Override public int read(){return bytes.read();}@Override public int read(byte[] data,int offset,int length){return bytes.read(data,offset,length);}
        @Override public boolean isFinished(){return bytes.available()==0;}@Override public boolean isReady(){return true;}
        @Override public void setReadListener(ReadListener listener){throw new UnsupportedOperationException("Synchronous form input");}
    };}
    @Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8));}
}
