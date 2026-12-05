import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Java 17 standalone tool. Password is read from stdin, never an argument or environment variable. */
class PortableBackup {
    static final byte[] MAGIC="UFCBK001".getBytes(StandardCharsets.US_ASCII);
    static final int ITERATIONS=600000;
    static void transfer(Path input,Path output,char[] password,boolean encrypt)throws Exception{
        if(password.length<16)throw new IllegalArgumentException("Use uma senha de exportação com pelo menos 16 caracteres.");
        if(Files.exists(output))throw new IOException("O arquivo de destino já existe.");
        Path temporary=output.resolveSibling(output.getFileName()+".partial-"+UUID.randomUUID());
        byte[] material=null;PBEKeySpec spec=null;
        try(var in=new DataInputStream(Files.newInputStream(input));var out=new DataOutputStream(Files.newOutputStream(temporary,StandardOpenOption.CREATE_NEW))){
            byte[] salt=new byte[16],prefix=new byte[8];byte[] header;long total;
            if(encrypt){var random=new SecureRandom();random.nextBytes(salt);random.nextBytes(prefix);total=Files.size(input);header=ByteBuffer.allocate(44).put(MAGIC).putInt(ITERATIONS).put(salt).put(prefix).putLong(total).array();out.write(header);}
            else{header=in.readNBytes(44);if(header.length!=44||!Arrays.equals(Arrays.copyOf(header,8),MAGIC)||ByteBuffer.wrap(header,8,4).getInt()!=ITERATIONS)throw new IOException("Formato de backup inválido.");System.arraycopy(header,12,salt,0,16);System.arraycopy(header,28,prefix,0,8);total=ByteBuffer.wrap(header,36,8).getLong();}
            if(total<0||total>1099511627776L)throw new IOException("Tamanho de backup inválido.");
            spec=new PBEKeySpec(password,salt,ITERATIONS,256);material=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            long done=0;int index=0;
            do{
                int expected=(int)Math.min(1048576,total-done);byte[] nonce=ByteBuffer.allocate(12).put(prefix).putInt(index).array();
                var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(material,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(ByteBuffer.allocate(52).put(header).putLong(index).array());
                int length=encrypt?expected:in.readInt();if(length!=(encrypt?expected:expected+16))throw new IOException("Bloco inválido.");
                byte[] chunk=in.readNBytes(length);if(chunk.length!=length)throw new EOFException();
                byte[] result=cipher.doFinal(chunk);if(encrypt)out.writeInt(result.length);out.write(result);Arrays.fill(chunk,(byte)0);Arrays.fill(result,(byte)0);done+=expected;index++;
            }while(done<total);
            if(in.read()!=-1)throw new IOException("Conteúdo extra no backup.");out.flush();
        }catch(Exception failure){Files.deleteIfExists(temporary);throw failure;}
        finally{if(material!=null)Arrays.fill(material,(byte)0);if(spec!=null)spec.clearPassword();}
        try{Files.move(temporary,output);}finally{Files.deleteIfExists(temporary);}
    }
    static void selfTest()throws Exception{
        Path folder=Files.createTempDirectory("unifef-portable-test-");var random=new SecureRandom();byte[] original=new byte[2200000];random.nextBytes(original);char[] password=UUID.randomUUID().toString().toCharArray();
        try{Path input=folder.resolve("input"),sealed=folder.resolve("sealed"),restored=folder.resolve("restored");Files.write(input,original);transfer(input,sealed,password,true);transfer(sealed,restored,password,false);if(!Arrays.equals(original,Files.readAllBytes(restored)))throw new AssertionError();
            for(int mode=0;mode<5;mode++){byte[] damaged=Files.readAllBytes(sealed);char[] trial=password;
                if(mode==0)damaged[damaged.length/2]^=1;if(mode==1)damaged=Arrays.copyOf(damaged,damaged.length-12);if(mode==2)trial=UUID.randomUUID().toString().toCharArray();
                if(mode==3){int block=4+1048576+16;byte[] first=Arrays.copyOfRange(damaged,44,44+block);System.arraycopy(damaged,44+block,damaged,44,block);System.arraycopy(first,0,damaged,44+block,block);}
                if(mode==4)damaged[43]^=1;
                Path bad=folder.resolve("bad"+mode),output=folder.resolve("output"+mode);Files.write(bad,damaged);boolean rejected=false;try{transfer(bad,output,trial,false);}catch(Exception expected){rejected=true;}if(!rejected||Files.exists(output))throw new AssertionError("Arquivo inválido aceito.");
            }
            System.out.println("6 verificações aprovadas: restauração, corrupção, truncamento, senha incorreta, ordem dos blocos e cabeçalho.");
        }finally{Arrays.fill(password,'\0');try(var files=Files.list(folder)){for(Path path:files.toList())Files.delete(path);}Files.delete(folder);}
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1&&args[0].equals("--self-test")){selfTest();return;}
        if(args.length!=3||!Set.of("encrypt","decrypt").contains(args[0]))throw new IllegalArgumentException("Use encrypt|decrypt origem destino.");
        char[] password;
        if(System.console()!=null)password=System.console().readPassword("Senha da exportação: ");
        else{String input=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8)).readLine();if(input==null)throw new IOException("Senha não informada.");password=input.toCharArray();}
        try{transfer(Path.of(args[1]),Path.of(args[2]),password,args[0].equals("encrypt"));System.out.println("Operação concluída.");}
        catch(Exception failure){throw new IOException("Não foi possível concluir. Confira senha, integridade e destino; nenhum arquivo existente foi substituído.");}
        finally{Arrays.fill(password,'\0');}
    }
}
