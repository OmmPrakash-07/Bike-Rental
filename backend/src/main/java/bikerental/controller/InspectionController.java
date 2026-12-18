package bikerental.controller;

import bikerental.model.Booking;
import bikerental.model.TripInspection;
import jakarta.persistence.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/bookings/manage/{id}/inspection/{stage}")
public class InspectionController {
    @PersistenceContext private EntityManager db;
    public record Report(boolean keysChecked,boolean fuelChecked,boolean conditionChecked,String notes,byte[] photo) {}

    private TripInspection find(Long id,String stage) {
        if(!"pickup".equals(stage) && !"return".equals(stage)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return db.createQuery("select i from TripInspection i where i.booking.id=:id and i.stage=:stage",TripInspection.class)
            .setParameter("id",id).setParameter("stage",stage).getResultStream().findFirst().orElse(null);
    }

    @GetMapping
    @Transactional(readOnly=true)
    public ResponseEntity<Report> read(@PathVariable Long id,@PathVariable String stage) {
        var i=find(id,stage);
        return ResponseEntity.status(i==null?204:200).cacheControl(CacheControl.noStore())
            .body(i==null?null:new Report(i.keysChecked,i.fuelChecked,i.conditionChecked,i.notes,i.photo));
    }

    @PutMapping
    @Transactional
    public ResponseEntity<Void> record(@PathVariable Long id,@PathVariable String stage,@RequestBody Report report) {
        Booking b=db.find(Booking.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(b==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(find(id,stage)!=null || !"APPROVED".equals(b.getStatus()) || b.getReturnedAt()!=null ||
           ("pickup".equals(stage) != (b.getPickedUpAt()==null))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(!report.keysChecked() || !report.fuelChecked() || !report.conditionChecked() ||
           (report.notes()!=null && report.notes().length()>240)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var i=new TripInspection();
        i.booking=b;
        i.stage=stage;
        i.keysChecked=i.fuelChecked=i.conditionChecked=true;
        i.notes=report.notes();
        i.photo=cleanPhoto(report.photo());
        db.persist(i);
        return ResponseEntity.noContent().build();
    }

    private byte[] cleanPhoto(byte[] raw) {
        if(raw==null) return null;
        if(raw.length>750000 || raw.length<4 || raw[0]!=(byte)255 || raw[1]!=(byte)216)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var reader=javax.imageio.ImageIO.getImageReadersByFormatName("JPEG").next();
        try(var in=new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(raw))){
            reader.setInput(in,true,true);
            if(reader.getWidth(0)>1600 || reader.getHeight(0)>1600) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            var out=new java.io.ByteArrayOutputStream();
            if(!javax.imageio.ImageIO.write(reader.read(0),"jpeg",out)) throw new java.io.IOException();
            return out.toByteArray();
        }catch(java.io.IOException | IllegalArgumentException ex){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }finally{reader.dispose();}
    }
}
