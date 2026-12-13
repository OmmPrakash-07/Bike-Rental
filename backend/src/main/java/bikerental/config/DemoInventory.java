package bikerental.config;

import bikerental.controller.RecoveredPhotoController;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("render")
public class DemoInventory implements ApplicationRunner {
    private final JdbcTemplate db;
    public DemoInventory(JdbcTemplate db) { this.db = db; }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var ids = db.query("SELECT bike_id,photo FROM railway_photo_archive ORDER BY bike_id",
            (rs,n) -> {
                if (RecoveredPhotoController.imageType(rs.getBytes(2)) == null)
                    throw new IllegalStateException("Unsupported photo for bike " + rs.getLong(1));
                return rs.getLong(1);
            });
        if (ids.size()!=20) throw new IllegalStateException("Expected 20 photos");
        if (db.queryForObject("SELECT COUNT(*) FROM bike WHERE image_url LIKE 'https://bike-rental-phi.vercel.app/demo/ride-%.svg'", Integer.class)==0) return;
        String[] names = {"Demo - Royal Enfield Classic 350", "Demo - KTM Duke 200", "Demo - Bajaj Pulsar 150", "Demo - Yamaha MT-15", "Demo - TVS Apache RTR 160", "Demo - Honda Activa 6G", "Demo - TVS Jupiter", "Demo - Suzuki Access 125", "Demo - Ather 450X", "Demo - TVS iQube"};
        for(int i=0;i<names.length;i++){
            int deleted=db.update("""
                DELETE FROM bike WHERE id=? AND name=? AND image_url=? AND available=0
                AND NOT EXISTS (SELECT 1 FROM booking WHERE bike_id=?)
                AND NOT EXISTS (SELECT 1 FROM railway_photo_archive WHERE bike_id=?)
                """,i+1,names[i],"https://bike-rental-phi.vercel.app/demo/ride-"+(i+1)+".svg",i+1,i+1);
            if(deleted!=1) throw new IllegalStateException("Demo changed or referenced: "+(i+1));
        }
        for(long id:ids){
            if(db.update("UPDATE bike SET image_url=? WHERE id=? AND image_url IS NULL","/api/bikes/"+id+"/photo",id)!=1)
                throw new IllegalStateException("Image already changed: "+id);
        }
        System.out.println("Updated 20 photo links and removed 10 demo records");
    }
}
