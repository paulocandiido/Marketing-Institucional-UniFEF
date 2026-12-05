import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

/** Allows only the explicitly approved upload ceilings; migrations and all other settings stay identical. */
public class ValidateApplicationUpdate {
    private static final Map<String,String[]> LIMITS=Map.of(
        "spring.servlet.multipart.max-file-size",new String[]{"50MB","1000000000B"},
        "spring.servlet.multipart.max-request-size",new String[]{"85MB","1005000000B"});
    public static void main(String[] args)throws Exception{
        if(args.length!=2)throw new IllegalArgumentException("Two application archives are required.");
        Map<String,byte[]> old=protectedEntries(Path.of(args[0]),true),next=protectedEntries(Path.of(args[1]),false);
        if(!old.keySet().equals(next.keySet())||old.isEmpty())throw new IllegalStateException("Protected resource list changed.");
        for(String name:old.keySet())if(!Arrays.equals(old.get(name),next.get(name)))throw new IllegalStateException("Migration or unrelated setting changed.");
        System.out.println("UNIFEF_UPDATE_POLICY_OK");
    }
    private static Map<String,byte[]> protectedEntries(Path path,boolean previous)throws Exception{
        Map<String,byte[]> result=new HashMap<>();
        try(ZipFile zip=new ZipFile(path.toFile())){
            var entries=zip.entries();
            while(entries.hasMoreElements()){
                var entry=entries.nextElement();String name=entry.getName();
                if(!name.startsWith("BOOT-INF/classes/db/migration/")
                        &&!(name.startsWith("BOOT-INF/classes/application")&&name.endsWith(".properties")))continue;
                byte[] data;try(var stream=zip.getInputStream(entry)){data=stream.readNBytes(1_048_577);}
                if(data.length>1_048_576)throw new IllegalStateException("Protected resource too large.");
                if(name.equals("BOOT-INF/classes/application.properties"))data=uploadLimits(data,previous);
                if(result.put(name,data)!=null)throw new IllegalStateException("Duplicate protected resource.");
            }
        }
        if(!result.containsKey("BOOT-INF/classes/application.properties"))throw new IllegalStateException("Application settings missing.");
        return result;
    }
    private static byte[] uploadLimits(byte[] data,boolean previous){
        String[] lines=new String(data,StandardCharsets.UTF_8).split("\n",-1);
        for(var setting:LIMITS.entrySet()){
            int count=0;String key=setting.getKey()+"=",old=key+setting.getValue()[0],next=key+setting.getValue()[1];
            for(int i=0;i<lines.length;i++){
                String suffix=lines[i].endsWith("\r")?"\r":"";
                String line=suffix.isEmpty()?lines[i]:lines[i].substring(0,lines[i].length()-1);
                if(line.equals(next)||(previous&&line.equals(old))){count++;lines[i]=next+suffix;}
            }
            if(count!=1)throw new IllegalStateException("Upload ceiling missing, duplicated or outside the approved values.");
        }
        return String.join("\n",lines).getBytes(StandardCharsets.UTF_8);
    }
}
