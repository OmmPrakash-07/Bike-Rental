import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import com.sun.net.httpserver.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Snapshot {
 static String env(String key){return Objects.requireNonNull(System.getenv(key));}
 static byte[] hash(String label)throws Exception{return MessageDigest.getInstance("SHA-256").digest((label+env("TRANSFER_KEY")).getBytes(UTF_8));}
 static final Map<String,byte[]> files=new HashMap<>();
 static void encrypt(String path,byte[] bytes)throws Exception{
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
   c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(hash("data"),"AES"));
   c.updateAAD(path.getBytes(UTF_8));
   var b=new ByteArrayOutputStream(); b.write(c.getIV()); b.write(c.doFinal(bytes)); files.put(path,b.toByteArray());
 }
 public static void main(String[] args)throws Exception{
   if(env("TRANSFER_KEY").length()<60)throw new Exception("Disabled");
   var dir=Path.of("/data/uploads").toRealPath();
   int photos=0;
   try(var db=DriverManager.getConnection("jdbc:mysql://"+env("MYSQLHOST")+":"+env("MYSQLPORT")+"/"+env("MYSQLDATABASE")+"?allowPublicKeyRetrieval=true&serverTimezone=UTC",env("MYSQLUSER"),env("MYSQLPASSWORD"))){
    db.setReadOnly(true);db.setAutoCommit(false);
    for(String table:List.of("users","bike","booking")){
     var buf=new ByteArrayOutputStream();var out=new DataOutputStream(buf);
     try(var st=db.createStatement();var rs=st.executeQuery("SELECT * FROM `"+table+"` ORDER BY id")){
       var md=rs.getMetaData();int n=0;
       List<String> cols=new ArrayList<>();
       for(int j=1;j<=md.getColumnCount();j++){
         String col=md.getColumnName(j);
         if(!col.startsWith("email_otp"))cols.add(col);
       }
       out.writeUTF(String.join(",",cols));
       while(rs.next()){
        n++;out.writeBoolean(true);
        for(String col:cols){
         Object val=rs.getObject(col);
         String str=val instanceof Boolean flag?(flag?"1":"0"):rs.getString(col);
         if(col.equals("image_url")&&str!=null&&!str.isBlank()&&!str.startsWith("https://")){
           String key="/photo/"+rs.getLong("id");
           Path file=dir.resolve(Path.of(str).getFileName()).normalize();
           if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&file.getParent().equals(dir)&&Files.size(file)<=5242880){
             encrypt(key,Files.readAllBytes(file));photos++;str=key;
           }else{System.out.println("Missing image bike id "+rs.getLong("id"));str=null;}
         }
         out.writeBoolean(str!=null);if(str!=null)out.writeUTF(str);
        }
       }
       out.writeBoolean(false);encrypt("/"+table,buf.toByteArray());
       System.out.println("Snapshot "+table+" rows="+n+" columns="+cols);
     }
    }
    db.rollback();
   }
   System.out.println("Snapshot matched photos="+photos);
   byte[] auth=("Bearer "+HexFormat.of().formatHex(hash("access"))).getBytes(UTF_8);
   var server=HttpServer.create(new InetSocketAddress(8080),0);
   long expiry=System.currentTimeMillis()+1800000;
   server.createContext("/",e->{
     try(e){
       String header=e.getRequestHeaders().getFirst("Authorization");
       byte[] payload=files.get(e.getRequestURI().getPath());
       if(System.currentTimeMillis()>expiry||header==null||!MessageDigest.isEqual(auth,header.getBytes(UTF_8))||payload==null||!e.getRequestMethod().equals("GET")){e.sendResponseHeaders(404,-1);return;}
       e.getResponseHeaders().set("Cache-Control","no-store");
       e.sendResponseHeaders(200,payload.length);e.getResponseBody().write(payload);
     }
   });server.start();
 }
}