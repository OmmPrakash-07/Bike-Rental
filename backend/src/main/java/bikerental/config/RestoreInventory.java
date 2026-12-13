package bikerental.config;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import java.time.Duration;
import javax.crypto.*;
import javax.crypto.spec.*;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.stereotype.Component;
import static java.nio.charset.StandardCharsets.UTF_8;

@Component
public class RestoreInventory implements ApplicationRunner {
 private final DataSource ds;
 private final String key=System.getenv("TRANSFER_KEY");
 private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
 public RestoreInventory(DataSource ds){this.ds=ds;}
 byte[] hash(String label)throws Exception{return MessageDigest.getInstance("SHA-256").digest((label+key).getBytes(UTF_8));}
 byte[] get(String path)throws Exception{
    var req=HttpRequest.newBuilder(URI.create("https://bike-rental-production-6e17.up.railway.app"+path))
        .timeout(Duration.ofSeconds(60)).header("Authorization","Bearer "+HexFormat.of().formatHex(hash("access"))).GET().build();
    var response=client.send(req,HttpResponse.BodyHandlers.ofByteArray());
    if(response.statusCode()!=200)throw new IOException("Source status "+response.statusCode());
    byte[] b=response.body();
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(hash("data"),"AES"),new GCMParameterSpec(128,b,0,12));
    c.updateAAD(path.getBytes(UTF_8));
    return c.doFinal(b,12,b.length-12);
 }
 List<Map<String,String>> rows(String table)throws Exception{
    var in=new DataInputStream(new ByteArrayInputStream(get("/"+table)));
    String[] cols=in.readUTF().split(",");
    var list=new ArrayList<Map<String,String>>();
    while(in.readBoolean()){
      var row=new LinkedHashMap<String,String>();
      for(String col:cols){
        if(!col.matches("[a-z_0-9]+"))throw new IOException();
        row.put(col,in.readBoolean()?in.readUTF():null);
      }
      list.add(row);
    }
    System.out.println("Restore source "+table+" "+list.size());return list;
 }
 static long insert(Connection db,String table,Map<String,String> row)throws SQLException{
    var keys=String.join("`,`",row.keySet());
    var params=String.join(",",Collections.nCopies(row.size(),"?"));
    try(var ps=db.prepareStatement("INSERT INTO `"+table+"` (`"+keys+"`) VALUES ("+params+")", Statement.RETURN_GENERATED_KEYS)){
       int i=0;
       for(var e:row.entrySet()){
         String val=e.getValue();
         if(val==null)ps.setNull(++i,Types.NULL);
         else if(Set.of("available","email_verified","active").contains(e.getKey()))ps.setBoolean(++i,"1".equals(val)||"true".equalsIgnoreCase(val));
         else ps.setString(++i,val);
       }
       if(ps.executeUpdate()!=1)throw new SQLException();
       if(row.containsKey("id"))return Long.parseLong(row.get("id"));
       try(var rs=ps.getGeneratedKeys()){rs.next();return rs.getLong(1);}
    }
 }
 static long count(Connection db,String sql)throws SQLException{
   try(var s=db.createStatement();var r=s.executeQuery(sql)){r.next();return r.getLong(1);}
 }
 public void run(ApplicationArguments args){
    if(key==null||key.length()<60||!"render".equals(System.getenv("SPRING_PROFILES_ACTIVE")))return;
    String phase="download";
    try{
      var customers=rows("users");var bikes=rows("bike");var bookings=rows("booking");
      if(customers.size()!=4||bikes.size()!=20||bookings.size()!=13)throw new IOException();
      phase="preflight";
      try(var db=ds.getConnection()){
        
        System.out.println("Restore destination users="+count(db,"SELECT COUNT(*) FROM users")+" bookings="+count(db,"SELECT COUNT(*) FROM booking")+" bikes="+count(db,"SELECT COUNT(*) FROM bike"));
      }
      Map<String,byte[]> photos=new HashMap<>();
      for(var row:bikes){
        String id=row.get("id");
        phase="encrypted photo "+id;
        if(!("/photo/"+id).equals(row.get("image_url")))throw new IOException();
        photos.put(id,get("/photo/"+id));
        row.put("image_url",null);
      }
      phase="private staging";
      try(var db=ds.getConnection();var st=db.createStatement()){
        st.execute("CREATE TABLE IF NOT EXISTS railway_photo_archive (railway_id BIGINT PRIMARY KEY, bike_id BIGINT UNIQUE NOT NULL, photo MEDIUMBLOB NOT NULL, original_available BOOLEAN NOT NULL)");
      }
      phase="transaction";
      try(var db=ds.getConnection()){
          try(var st=db.createStatement()){
            st.execute("CREATE TABLE IF NOT EXISTS railway_legacy_links (booking_id BIGINT PRIMARY KEY, source_user_id BIGINT, source_bike_id BIGINT)");
          }
        db.setAutoCommit(false);
        try{
          if(count(db,"SELECT COUNT(*) FROM railway_photo_archive")!=0)throw new SQLException();
          boolean preserveBookings=count(db,"SELECT COUNT(*) FROM booking")==0;
          boolean preserveUsers=count(db,"SELECT COUNT(*) FROM users")==0;
          Map<String,String> users=new HashMap<>(),rides=new HashMap<>();
          phase="users";
          for(var row:customers){
            String old=row.get("id");if(!preserveUsers)row.remove("id");
            users.put(old,Long.toString(insert(db,"users",row)));
          }
          phase="bikes";
          for(var row:bikes){
            String old=row.remove("id");
            String available=row.put("available","0");
            long newId=insert(db,"bike",row);
            rides.put(old,Long.toString(newId));
            try(var st=db.prepareStatement("INSERT INTO railway_photo_archive(railway_id,bike_id,photo,original_available) VALUES (?,?,?,?)")){
              st.setLong(1,Long.parseLong(old));st.setLong(2,newId);st.setBytes(3,photos.get(old));
              st.setBoolean(4,"1".equals(available)||"true".equalsIgnoreCase(available));
              st.executeUpdate();
            }
          }
          phase="bookings";
          int missing=0, missingUsers=0;

          for(var row:bookings){
            if(!preserveBookings)row.remove("id");
            String u=row.get("user_id"),b=row.get("bike_id");
            if(u!=null){if(!users.containsKey(u))missingUsers++;row.put("user_id",users.get(u));}
            if(b!=null){if(!rides.containsKey(b))missing++;row.put("bike_id",rides.get(b));}
            long newBooking=insert(db,"booking",row);
            try(var st=db.prepareStatement("INSERT INTO railway_legacy_links (booking_id,source_user_id,source_bike_id) VALUES (?,?,?)")){
              st.setLong(1,newBooking);st.setString(2,u);st.setString(3,b);st.executeUpdate();
            }
          }
          phase="validate";
          if(count(db,"SELECT COUNT(*) FROM railway_photo_archive")!=20)throw new SQLException();
          db.commit();
          System.out.println("Restore committed users=4 bikes=20 bookings=13 historic missing bikes="+missing+" missing users="+missingUsers);
        }catch(Exception err){db.rollback();throw err;}
      }
    }catch(Exception e){
      System.err.println("Restore failed in "+phase+" "+e.getClass().getSimpleName()+(e instanceof SQLException s?" code="+s.getErrorCode()+" state="+s.getSQLState():""));
    }
 }
}
