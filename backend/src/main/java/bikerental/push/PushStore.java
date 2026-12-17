package bikerental.push;

import jakarta.persistence.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PushStore {
    @PersistenceContext EntityManager db;
    private final SecretKeySpec key;
    public PushStore(SecretKey master) throws GeneralSecurityException {
        var mac=Mac.getInstance("HmacSHA256");
        mac.init(master);
        key=new SecretKeySpec(mac.doFinal("BikeRental/push/v1".getBytes(StandardCharsets.UTF_8)),"AES");
    }
    static String url(byte[] value){return Base64.getUrlEncoder().withoutPadding().encodeToString(value);}
    static String hash(String s){
        try{return url(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    private byte[] crypt(int mode,byte[] value,byte[] nonce) throws GeneralSecurityException {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,key,new GCMParameterSpec(128,nonce));
        return c.doFinal(value);
    }
    @Transactional
    public PushKeys identity() throws GeneralSecurityException {
        var keys=db.find(PushKeys.class,1L);
        if(keys!=null)return keys;
        var generator=KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        var pair=generator.generateKeyPair();
        var pub=pair.getPublic().getEncoded();
        keys=new PushKeys();
        keys.publicValue=url(Arrays.copyOfRange(pub,pub.length-65,pub.length));
        byte[] nonce=new byte[12];new SecureRandom().nextBytes(nonce);
        keys.protectedValue=url(nonce)+"."+url(crypt(Cipher.ENCRYPT_MODE,pair.getPrivate().getEncoded(),nonce));
        db.persist(keys);
        return keys;
    }
    PrivateKey privateKey(PushKeys keys) throws GeneralSecurityException {
        var decoder=Base64.getUrlDecoder();
        var parts=keys.protectedValue.split("[.]");
        byte[] data=crypt(Cipher.DECRYPT_MODE,decoder.decode(parts[1]),decoder.decode(parts[0]));
        return KeyFactory.getInstance("EC").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(data));
    }
    public String snapshot(long owner) {
        var rows=db.createQuery("select b.id,b.status from Booking b where b.userId=:owner order by b.id",Object[].class)
            .setParameter("owner",owner).getResultList();
        var result=new StringBuilder();
        for(var row:rows) result.append(row[0]).append('/').append(row[1]).append(',');
        return hash(result.toString());
    }
    private PushDevice lockDevice(String fingerprint) {
        var rows=db.createNativeQuery("SELECT * FROM rental_push_devices WHERE fingerprint = ?1 FOR UPDATE",PushDevice.class)
                .setParameter(1,fingerprint).getResultList();
        return rows.isEmpty()?null:(PushDevice)rows.get(0);
    }
    @Transactional
    public boolean change(long owner,long version,String endpoint,String operation){
        String id=hash(endpoint);
        var device=lockDevice(id);
        if(device!=null && device.owner!=owner) {
            if(operation.equals("enable"))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
            return false;
        }
        if(operation.equals("disable")){
            if(device!=null)db.remove(device);
            return false;
        }
        if(operation.equals("check"))return device!=null && version==device.sessionVersion;
        if(device==null){
            long count=db.createQuery("select count(d) from PushDevice d where d.owner=:owner",Long.class).setParameter("owner",owner).getSingleResult();
            if(count>=5)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
            device=new PushDevice();
            device.fingerprint=id;device.owner=owner;device.endpoint=endpoint;
        }
        device.snapshot=snapshot(owner);device.sessionVersion=version;
        if(device.revision==null)db.persist(device);
        return true;
    }
    public List<PushDevice> devices(){return db.createQuery("from PushDevice",PushDevice.class).getResultList();}
    @Transactional
    public void acknowledge(PushDevice d,String snapshot){
        var current=lockDevice(d.fingerprint);
        if(current==null || current.owner!=d.owner || !Objects.equals(current.revision,d.revision))return;
        if(snapshot==null)db.remove(current);
        else current.snapshot=snapshot;
    }
}
