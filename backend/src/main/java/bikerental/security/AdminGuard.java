package bikerental.security;

import bikerental.admin.AdminLedger;
import jakarta.persistence.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminGuard {
    @PersistenceContext private EntityManager em;
    @org.springframework.beans.factory.annotation.Autowired private LoginHistory history;
    private final AdminLedger ledger;
    private final SecureRandom random=new SecureRandom();
    private final String password;
    private final SecretKeySpec encryptionKey;
    private final bikerental.controller.AuthLimits limits=new bikerental.controller.AuthLimits();

    public AdminGuard(AdminLedger ledger,@Value("${app.admin.password:}") String password,SecretKey key)
            throws GeneralSecurityException {
        this.ledger=ledger;
        this.password=password;
        var mac=Mac.getInstance("HmacSHA256");
        mac.init(key);
        encryptionKey=new SecretKeySpec(mac.doFinal(bytes("BikeRental/admin-totp/v1")),"AES");
    }

    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static boolean same(String a,String b) {
        return a!=null && b!=null && MessageDigest.isEqual(bytes(a),bytes(b));
    }
    private AdminState locked() {
        // TiDB rejects Hibernate's FOR UPDATE OF <alias>. Retain the row lock.
        var rows=em.createNativeQuery("SELECT * FROM rental_admin_security WHERE id = ?1 FOR UPDATE",AdminState.class)
            .setParameter(1,1L).getResultList();
        AdminState s=rows.isEmpty()?null:(AdminState)rows.get(0);
        if(s==null) { s=new AdminState(); em.persist(s); }
        return s;
    }
    public boolean valid(Object version) {
        var s=em.find(AdminState.class,1L);
        return version instanceof Number n && s!=null && n.longValue()==s.generation;
    }
    private byte[] randomBytes(int size) { byte[] b=new byte[size];random.nextBytes(b);return b; }
    private byte[] crypt(byte[] data,byte[] nonce,int mode) {
        try {
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,encryptionKey,new GCMParameterSpec(128,nonce));
            return cipher.doFinal(data);
        } catch(GeneralSecurityException e) { throw new IllegalStateException("Authenticator key unavailable",e); }
    }
    private static String digest(String code) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes(code))); }
        catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private static String base32(byte[] seed) {
        StringBuilder out=new StringBuilder();
        int bits=0,buffer=0;
        for(byte b:seed) {
            buffer=(buffer<<8)|(b&255);
            bits+=8;
            while(bits>=5) {
                bits-=5;
                out.append("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".charAt((buffer>>>bits)&31));
            }
        }
        return out.toString();
    }
    public static String otp(byte[] seed,long step) {
        try {
            var mac=Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(seed,"HmacSHA1"));
            byte[] hash=mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int number=ByteBuffer.wrap(hash,hash[19]&15,4).getInt()&0x7fffffff;
            return String.format(Locale.ROOT,"%06d",number%1000000);
        } catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private boolean accept(AdminState s,String code) {
        if(code==null || !code.matches("[0-9]{6}")) return false;
        byte[] data=Base64.getDecoder().decode(s.sealedSeed);
        byte[] seed=crypt(Arrays.copyOfRange(data,12,data.length),Arrays.copyOf(data,12),Cipher.DECRYPT_MODE);
        long step=Instant.now().getEpochSecond()/30;
        for(long i=step-1;i<=step+1;i++) {
            if(i>s.lastStep && same(otp(seed,i),code)) {s.lastStep=i;return true;}
        }
        return false;
    }
    @Transactional
    public Map<String,Object> status() {
        var s=locked();
        return Map.of("enabled",s.enabled,"failures",s.failures);
    }
    @Transactional
    public Map<String,String> setup(String supplied) {
        limits.check("setup","admin",5);
        var s=locked();
        if(s.enabled || password.isBlank() || !same(password,supplied))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        byte[] seed=randomBytes(20), nonce=randomBytes(12);
        byte[] encrypted=crypt(seed,nonce,Cipher.ENCRYPT_MODE);
        s.sealedSeed=Base64.getEncoder().encodeToString(ByteBuffer.allocate(12+encrypted.length).put(nonce).put(encrypted).array());
        String recovery=HexFormat.of().formatHex(randomBytes(16));
        s.recoveryDigest=digest(recovery);
        s.setupUntil=Instant.now().plusSeconds(600);
        s.lastStep=-1;
        return Map.of("secret",base32(seed),"recovery",recovery);
    }
    @Transactional
    public void confirm(String code) {
        limits.check("confirm","admin",5);
        var s=locked();
        if(s.enabled || s.setupUntil==null || !s.setupUntil.isAfter(Instant.now()) || !accept(s,code))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        s.enabled=true;s.setupUntil=null;s.generation++;
        ledger.audit("Authenticator enabled","admin");
    }
    @Transactional
    public long login(boolean passwordOk,String code) {
        var s=locked();
        boolean ok=passwordOk;
        if(ok && s.enabled) {
            if(code!=null && code.length()==32 && same(s.recoveryDigest,digest(code))) {
                s.enabled=false;s.recoveryDigest=null;s.sealedSeed=null;s.generation++;
                ledger.audit("ALERT · Recovery code used. Set up authenticator again.","admin");
            } else ok=accept(s,code);
        }
        history.record("admin",ok);
        if(!ok) {
            var now=Instant.now();
            if(s.lastFailure==null || s.lastFailure.isBefore(now.minusSeconds(600)))s.failures=0;
            s.lastFailure=now;
            s.failures++;
            ledger.audit(s.failures==3?"ALERT · Repeated failed admin logins":"Admin login failed","admin");
            return -1;
        }
        ledger.audit("Admin signed in","admin");
        return s.generation;
    }
    @Transactional
    public void revoke() { locked().generation++; }
}
